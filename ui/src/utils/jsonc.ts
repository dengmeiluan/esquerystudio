/**
 * JSONC 注释剥离：支持 // 单行与 /\* *\/ 多行，字符串内的 // 与 /* 不受影响。
 * Kibana Console 同款体验——调试时注释掉某个 filter 子句。
 */
import { ROOT_KEYS, QUERY_SNIPPETS, AGG_SNIPPETS, ANALYSIS_PARAM_ZH } from './dslCompletionContext';
import type { EsClusterCaps } from './version';

/* 件①：字符串感知注释扫描抽出为导出单源（stripJsonComments 的扫描内核平移，
 消费方=monacoJsonQuickFix json provider 自扫注释出「删除注释」quickfix——MonacoEditor
 setDiagnosticsOptions({ allowComments, comments:'ignore' }) 下 JSON worker 永不产注释
 marker，的 comments quickfix 无 lint 源是死代码，自扫复活面）。
 返回字符串（"…"，含 \\ 转义）之外的全部注释区间（offset，end 不含界外字符）：
 // 行注释止于换行前（不含 \n）；块注释区间含 /* 与 *\/ 定界符；未闭合钳制到文末。 */
export function findCommentRanges(src: string): { start: number; end: number }[] {
  const ranges: { start: number; end: number }[] = [];
  let i = 0;
  const n = src.length;
  let inStr = false;
  while (i < n) {
    const c = src[i];
    if (inStr) {
      if (c === '\\') { i += 2; continue; }
      if (c === '"') inStr = false;
      i++;
      continue;
    }
    if (c === '"') { inStr = true; i++; continue; }
    if (c === '/' && i + 1 < n && src[i + 1] === '/') {
      const start = i;
      while (i < n && src[i] !== '\n') i++;
      ranges.push({ start, end: i });
      continue;
    }
    /* `#` 行注释：Kibana Console 的第二种单行注释语法（官方键位/语法表列明）。
       此前只认 `//`，用户照 Kibana 写 `# 说明` 会被原样发给 ES 报语法错。 */
    if (c === '#') {
      const start = i;
      while (i < n && src[i] !== '\n') i++;
      ranges.push({ start, end: i });
      continue;
    }
    if (c === '/' && i + 1 < n && src[i + 1] === '*') {
      const start = i;
      i += 2;
      while (i + 1 < n && !(src[i] === '*' && src[i + 1] === '/')) i++;
      i += 2;
      ranges.push({ start, end: Math.min(i, n) });
      continue;
    }
    i++;
  }
  return ranges;
}

export function stripJsonComments(src: string): string {
  /* 件①：改消费 findCommentRanges 单源（区间拼装与旧逐字符拼非注释字符
 逐字等价，devtoolsJsonc311 行为锁保形） */
  const ranges = findCommentRanges(src);
  if (!ranges.length) return src;
  let out = '';
  let i = 0;
  for (const r of ranges) { out += src.slice(i, r.start); i = r.end; }
  out += src.slice(i);
  return out;
}

/** 安全 JSON.parse：返回 null 而非抛异常 */
export function tryParse(text: string): any {
  try { return JSON.parse(text); } catch { return null; }
}

/** 美化 JSON（失败回退原文） */
export function prettyJson(v: any): string {
  try { return typeof v === 'string' ? JSON.stringify(JSON.parse(v), null, 2) : JSON.stringify(v, null, 2); }
  catch { return String(v ?? ''); }
}

/** JSON 语法高亮 HTML（转义安全） */
export function highlightJson(text: string): string {
  const esc = (s: string) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
  return esc(text).replace(
    /("(\\u[a-fA-F0-9]{4}|\\[^u]|[^\\"])*"(\s*:)?|\b(true|false)\b|\bnull\b|-?\d+(\.\d+)?([eE][+-]?\d+)?)/g,
    (m) => {
      let cls = 'j-num';
      if (m.startsWith('"')) cls = m.endsWith(':') ? 'j-key' : 'j-str';
      else if (m === 'true' || m === 'false') cls = 'j-bool';
      else if (m === 'null') cls = 'j-null';
      return `<span class="${cls}">${m}</span>`;
    }
  );
}

/* DSL 语义键表（highlightDslJson 的 j-clause 着色域）——键源收口 dslCompletionContext
 既有导出只读 import（单源不重复造表）：ROOT_KEYS 根层键（query/sort/aggs/_source/highlight/
 from/size/track_total_hits）、QUERY_SNIPPETS 查询子句类型（match/term/terms/range/exists/
 wildcard/bool…）、AGG_SNIPPETS 聚合类型（含 aggs 嵌套入口）、ANALYSIS_PARAM_ZH 分析参数键；
 另补 bool 容器内部键 must/should/must_not/filter（bool 骨架 snippet 中的容器键，该文件
 无独立导出——filter 与 ANALYSIS_PARAM_ZH 交集自然去重）。 */
const DSL_SEMANTIC_KEYS: ReadonlySet<string> = new Set([
  ...ROOT_KEYS,
  ...Object.keys(QUERY_SNIPPETS),
  ...Object.keys(AGG_SNIPPETS),
  ...Object.keys(ANALYSIS_PARAM_ZH),
  'must', 'should', 'must_not', 'filter',
]);

/** DSL 语义高亮（复用既有语法遍正则（highlightJson）后做第二遍键位查表——
 * 键名命中 DSL 语义表的 j-key 升级 j-clause（语义色与普通键区分），词表外键维持 j-key。
 * span 只换类名不改文本，textContent 与 highlightJson 输出逐字一致（errPre/bt-dsl/raw 面
 * 既有 textContent 消费零扰动）；转义安全性与 highlightJson 同内核。 */
export function highlightDslJson(text: string): string {
  return highlightJson(text).replace(
    /<span class="j-key">("(?:[^"\\]|\\.)*")(:?)<\/span>/g,
    (m, lit: string, colon: string) => {
      let key: string | null = null;
      try { key = JSON.parse(lit); } catch { /* 残缺转义序列：维持 j-key */ }
      return key !== null && DSL_SEMANTIC_KEYS.has(key)
        ? `<span class="j-clause">${lit}${colon}</span>`
        : m;
    },
  );
}

export interface JsonRepairResult {
  ok: boolean;
  fixed: string;
  changes: string[];
  error?: string;
}

/** 解析 JSON.parse 报错消息中的行列位置（兼容 V8 position N 与 line L column C）。 */
export function jsonErrorPosition(src: string, errMessage: string): { line: number; col: number } | null {
  const msg = String(errMessage || '');
  const lc = /line\s+(\d+)\s+column\s+(\d+)/i.exec(msg);
  if (lc) return { line: Number(lc[1]), col: Number(lc[2]) };
  const posM = /position\s+(\d+)/i.exec(msg);
  if (!posM) return null;
  const pos = Math.min(src.length, Math.max(0, Number(posM[1])));
  let line = 1;
  let col = 1;
  for (let i = 0; i < pos; i++) {
    if (src[i] === '\n') { line++; col = 1; } else col++;
  }
  return { line, col };
}

/**
 * 智能 JSON/JSONC 一键纠错（面向 ES Console / Kibana 常见粘贴错误）：
 * 1) 剥离 // / # / /* *\/ 注释；
 * 2) 归化中文弯引号 “” ‘’；
 * 3) 单引号字符串/键转标准双引号（状态机保护双引号内部单引号）；
 * 4) 未加引号对象键名自动补双引号；
 * 5) 去除 } / ] 前尾逗号；
 * 6) 补齐文末缺失的闭合 } / ]；
 * 7) 2 空格标准格式化输出。
 */
export function repairJson(src: string): JsonRepairResult {
  const raw = String(src ?? '');
  if (!raw.trim()) return { ok: false, fixed: raw, changes: [], error: '内容为空' };
  const changes: string[] = [];
  let s = raw;

  const noComments = stripJsonComments(s);
  if (noComments !== s) {
    s = noComments;
    changes.push('移除注释');
  }

  /* 归化中文全角弯引号与全角冒号/逗号（仅在字符串外部替换结构标点，弯引号全局归化） */
  const normQuotes = s.replace(/[“”]/g, '"').replace(/[‘’]/g, "'");
  if (normQuotes !== s) {
    s = normQuotes;
    changes.push('修正中文弯引号');
  }

  /* 字符级状态机：单引号字面量 → 标准双引号；保护双引号字符串内部原样不动 */
  let out = '';
  let inDouble = false;
  let convertedSingle = false;
  for (let i = 0; i < s.length; i++) {
    const ch = s[i]!;
    if (inDouble) {
      out += ch;
      if (ch === '\\' && i + 1 < s.length) {
        out += s[++i];
      } else if (ch === '"') {
        inDouble = false;
      }
      continue;
    }
    if (ch === '"') {
      inDouble = true;
      out += ch;
      continue;
    }
    if (ch === "'") {
      convertedSingle = true;
      out += '"';
      i++;
      while (i < s.length) {
        const sc = s[i]!;
        if (sc === '\\' && i + 1 < s.length) {
          const nxt = s[++i]!;
          out += nxt === "'" ? "'" : '\\' + nxt;
        } else if (sc === '"') {
          out += '\\"';
        } else if (sc === "'") {
          break;
        } else {
          out += sc;
        }
        i++;
      }
      out += '"';
      continue;
    }
    out += ch;
  }
  if (convertedSingle) {
    s = out;
    changes.push('单引号转双引号');
  }

  /* 未加引号键名补双引号（仅匹配 { 或 , 之后的 bare identifier:，字符串内安全跳过） */
  let quotedBare = false;
  {
    let res = '';
    let inStr = false;
    let i = 0;
    while (i < s.length) {
      const ch = s[i]!;
      if (inStr) {
        res += ch;
        if (ch === '\\' && i + 1 < s.length) res += s[++i];
        else if (ch === '"') inStr = false;
        i++;
        continue;
      }
      if (ch === '"') { inStr = true; res += ch; i++; continue; }
      if (ch === '{' || ch === ',') {
        res += ch;
        i++;
        const wsStart = i;
        while (i < s.length && /\s/.test(s[i]!)) i++;
        const idStart = i;
        if (i < s.length && /[A-Za-z_$]/.test(s[i]!)) {
          while (i < s.length && /[A-Za-z0-9_$.-]/.test(s[i]!)) i++;
          const idEnd = i;
          let j = i;
          while (j < s.length && /\s/.test(s[j]!)) j++;
          if (s[j] === ':') {
            res += s.slice(wsStart, idStart) + '"' + s.slice(idStart, idEnd) + '"' + s.slice(idEnd, j + 1);
            i = j + 1;
            quotedBare = true;
            continue;
          }
          res += s.slice(wsStart, idEnd);
          continue;
        }
        res += s.slice(wsStart, i);
        continue;
      }
      res += ch;
      i++;
    }
    if (quotedBare) {
      s = res;
      changes.push('补全键名双引号');
    }
  }

  /* 补齐文末缺失的闭合括号（先补闭合再清尾逗号，截断在逗号后的对象也能一次修好） */
  {
    const stack: string[] = [];
    let inStr = false;
    for (let i = 0; i < s.length; i++) {
      const ch = s[i]!;
      if (inStr) {
        if (ch === '\\') i++;
        else if (ch === '"') inStr = false;
        continue;
      }
      if (ch === '"') { inStr = true; continue; }
      if (ch === '{') stack.push('}');
      else if (ch === '[') stack.push(']');
      else if ((ch === '}' || ch === ']') && stack.length && stack[stack.length - 1] === ch) {
        stack.pop();
      }
    }
    if (stack.length > 0 && stack.length <= 6) {
      s = s.trimEnd() + stack.reverse().join('');
      changes.push('补齐闭合括号');
    }
  }

  /* 去除 } 或 ] 前的尾逗号（字符串感知） */
  let strippedTrailing = false;
  {
    let res = '';
    let inStr = false;
    for (let i = 0; i < s.length; i++) {
      const ch = s[i]!;
      if (inStr) {
        res += ch;
        if (ch === '\\' && i + 1 < s.length) res += s[++i];
        else if (ch === '"') inStr = false;
        continue;
      }
      if (ch === '"') { inStr = true; res += ch; continue; }
      if (ch === ',') {
        let j = i + 1;
        while (j < s.length && /\s/.test(s[j]!)) j++;
        if (s[j] === '}' || s[j] === ']') {
          strippedTrailing = true;
          continue;
        }
      }
      res += ch;
    }
    if (strippedTrailing) {
      s = res;
      changes.push('去除尾逗号');
    }
  }

  try {
    const parsed = JSON.parse(s);
    const fixed = JSON.stringify(parsed, null, 2);
    if (!changes.length) changes.push('标准化格式');
    return { ok: true, fixed, changes };
  } catch (e: any) {
    return { ok: false, fixed: raw, changes, error: String(e?.message || 'JSON 语法仍无法解析') };
  }
}

/** 结合当前集群 ES 版本能力矩阵，识别 JSON 请求体中的高版本特性并给出无感降级提示。 */
export function diagnoseJsonVersionHints(src: string, caps?: EsClusterCaps | null): string[] {
  if (!caps || !caps.known || !src.trim()) return [];
  const hints: string[] = [];
  if (!caps.knn && /"knn"\s*:/.test(src)) {
    hints.push(`当前集群 ES ${caps.version} 不支持顶层 knn（需 8.0+，低版本请用 script_score cosineSimilarity）`);
  }
  if (!caps.rrf && (/"retriever"\s*:/.test(src) || /"rrf"\s*:/.test(src))) {
    hints.push(`当前集群 ES ${caps.version} 不支持 RRF / retriever（需 8.8+）`);
  }
  if (!caps.runtimeFields && /"runtime_mappings"\s*:/.test(src)) {
    hints.push(`当前集群 ES ${caps.version} 不支持 runtime_mappings（需 7.11+，低版本请用 script_fields）`);
  }
  if (!caps.pit && /"pit"\s*:/.test(src)) {
    hints.push(`当前集群 ES ${caps.version} 不支持 PIT（需 7.10+，低版本请改用 Scroll）`);
  }
  if (!caps.semanticText && /"semantic"\s*:/.test(src)) {
    hints.push(`当前集群 ES ${caps.version} 不支持 semantic 查询（需 8.15+）`);
  }
  return hints;
}
