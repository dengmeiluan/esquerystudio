/*
 * ES|QL (Elasticsearch 8.11+) 单源智能辅助引擎：
 * - 管道命令 / 聚合与标量函数词表（支持预测补全 + 中文语义提示）
 * - 多行管道智能格式化（formatEsql）
 * - 语法与 ES 版本无感体检（lintEsql）
 * - 场景模板生成器（esqlTemplatesFor）
 */
import type { EsClusterCaps } from './version';
import type { FieldItem } from '../composables/useIndexFields';
import { searchFields } from './fieldSearch';

export interface EsqlCommandDef {
  cmd: string;
  snippet: string;
  detail: string;
  source?: boolean;
}

export const ESQL_COMMANDS: readonly EsqlCommandDef[] = [
  { cmd: 'FROM', snippet: 'FROM "${1:index}"', detail: '数据源命令：读取索引或数据流', source: true },
  { cmd: 'ROW', snippet: 'ROW ${1:x} = ${2:1}', detail: '数据源命令：构造单行测试数据', source: true },
  { cmd: 'SHOW INFO', snippet: 'SHOW INFO', detail: '数据源命令：查看集群版本与节点信息', source: true },
  { cmd: 'WHERE', snippet: 'WHERE ${1:field} == "${2:value}"', detail: '条件过滤（支持 ==, !=, >, <, LIKE, RLIKE, IS NOT NULL）' },
  { cmd: 'STATS', snippet: 'STATS cnt = COUNT(*) BY ${1:field}', detail: '分组聚合统计（COUNT / AVG / SUM / MAX / PERCENTILE）' },
  { cmd: 'EVAL', snippet: 'EVAL ${1:new_col} = ${2:expr}', detail: '新增或覆盖派生计算列' },
  { cmd: 'SORT', snippet: 'SORT ${1:field} DESC', detail: '按字段升降序排列（支持 NULLS FIRST / LAST）' },
  { cmd: 'LIMIT', snippet: 'LIMIT ${1:50}', detail: '限制返回行数' },
  { cmd: 'KEEP', snippet: 'KEEP ${1:field1}, ${2:field2}', detail: '仅保留指定列（支持通配符）' },
  { cmd: 'DROP', snippet: 'DROP ${1:field}', detail: '移除不需要的列' },
  { cmd: 'RENAME', snippet: 'RENAME ${1:old_name} AS ${2:new_name}', detail: '列重命名' },
  { cmd: 'DISSECT', snippet: 'DISSECT ${1:message} "%{key} %{val}"', detail: '轻量模式解析结构化字段' },
  { cmd: 'GROK', snippet: 'GROK ${1:message} "%{COMBINEDAPACHELOG}"', detail: '正则 Grok 模式提取字段' },
  { cmd: 'ENRICH', snippet: 'ENRICH ${1:policy_name} ON ${2:field}', detail: '基于 Enrich Policy 关联维表数据' },
  { cmd: 'MV_EXPAND', snippet: 'MV_EXPAND ${1:multivalue_field}', detail: '将多值数组字段展开为多行' },
  { cmd: 'METADATA', snippet: 'FROM "${1:index}" METADATA _id, _index', detail: '读取 _id / _index / _version 元数据列', source: true },
];

export const ESQL_FUNCTIONS: readonly { name: string; snippet: string; detail: string }[] = [
  { name: 'COUNT', snippet: 'COUNT(*)', detail: '行数统计' },
  { name: 'COUNT_DISTINCT', snippet: 'COUNT_DISTINCT(${1:field})', detail: '近似去重计数' },
  { name: 'AVG', snippet: 'AVG(${1:field})', detail: '平均值' },
  { name: 'SUM', snippet: 'SUM(${1:field})', detail: '求和' },
  { name: 'MIN', snippet: 'MIN(${1:field})', detail: '最小值' },
  { name: 'MAX', snippet: 'MAX(${1:field})', detail: '最大值' },
  { name: 'PERCENTILE', snippet: 'PERCENTILE(${1:field}, ${2:95})', detail: '分位数（如 P95 / P99）' },
  { name: 'BUCKET', snippet: 'BUCKET(${1:@timestamp}, ${2:1 hour})', detail: '时间或数值分桶（常与 STATS BY 联用）' },
  { name: 'DATE_TRUNC', snippet: 'DATE_TRUNC(${1:1 day}, ${2:@timestamp})', detail: '时间截断对齐' },
  { name: 'NOW', snippet: 'NOW()', detail: '当前 UTC 时间' },
  { name: 'COALESCE', snippet: 'COALESCE(${1:field}, "${2:default}")', detail: '空值兜底回退' },
  { name: 'CASE', snippet: 'CASE(${1:cond}, "${2:a}", "${3:b}")', detail: '条件分支表达式' },
  { name: 'TO_STRING', snippet: 'TO_STRING(${1:field})', detail: '转换为字符串' },
  { name: 'TO_DOUBLE', snippet: 'TO_DOUBLE(${1:field})', detail: '转换为浮点数' },
  { name: 'TO_INTEGER', snippet: 'TO_INTEGER(${1:field})', detail: '转换为整型' },
  { name: 'LOWER', snippet: 'LOWER(${1:field})', detail: '转小写' },
  { name: 'UPPER', snippet: 'UPPER(${1:field})', detail: '转大写' },
  { name: 'SUBSTRING', snippet: 'SUBSTRING(${1:field}, ${2:0}, ${3:16})', detail: '截取子串' },
  { name: 'LENGTH', snippet: 'LENGTH(${1:field})', detail: '字符串长度' },
  { name: 'MV_COUNT', snippet: 'MV_COUNT(${1:field})', detail: '多值数组元素个数' },
];

export interface EsqlTemplateItem {
  label: string;
  desc: string;
  query: string;
}

/** 按当前索引与字段探测生成开箱即用的 ES|QL 管道模板。 */
export function esqlTemplatesFor(index: string, fields: readonly FieldItem[] = []): EsqlTemplateItem[] {
  const idx = index ? `"${index}"` : '"*"';
  const dateF = fields.find(f => f.type === 'date' || f.type === 'date_nanos')?.path || '@timestamp';
  const kwF = fields.find(f => f.type === 'keyword' && !f.path.startsWith('_'))?.path || 'status';
  const numF = fields.find(f => ['long', 'integer', 'double', 'float'].includes(f.type))?.path;
  return [
    {
      label: '快速采样 Top 50',
      desc: '拉取元数据列并按最新排序',
      query: `FROM ${idx} METADATA _id\n| LIMIT 50`,
    },
    {
      label: '分组统计 + 排序',
      desc: `按 ${kwF} 聚合计数 Top 20`,
      query: `FROM ${idx}\n| STATS cnt = COUNT(*)${numF ? `, avg_val = AVG(${numF})` : ''} BY ${kwF}\n| SORT cnt DESC\n| LIMIT 20`,
    },
    {
      label: '时间趋势分桶',
      desc: `按 ${dateF} 每小时统计趋势`,
      query: `FROM ${idx}\n| WHERE ${dateF} >= NOW() - 24 hours\n| STATS cnt = COUNT(*) BY bucket = BUCKET(${dateF}, 1 hour)\n| SORT bucket ASC`,
    },
    {
      label: '派生计算列 EVAL',
      desc: '在线计算派生字段并筛选保留列',
      query: `FROM ${idx}\n| EVAL tag = COALESCE(TO_STRING(${kwF}), "unknown")\n| KEEP _id, tag${numF ? `, ${numF}` : ''}\n| LIMIT 50`,
    },
    {
      label: '集群元信息',
      desc: '验证当前集群 ES|QL 引擎版本',
      query: 'SHOW INFO',
    },
  ];
}

/** ES|QL 管道多行格式化：字符串感知拆分 `|` 阶段，每段换行对齐，清理多余空白。 */
export function formatEsql(query: string): string {
  const src = String(query || '').trim();
  if (!src) return '';
  const parts: string[] = [];
  let cur = '';
  let inDouble = false;
  let inBacktick = false;
  for (let i = 0; i < src.length; i++) {
    const ch = src[i]!;
    if (inDouble) {
      cur += ch;
      if (ch === '\\' && i + 1 < src.length) cur += src[++i];
      else if (ch === '"') inDouble = false;
      continue;
    }
    if (inBacktick) {
      cur += ch;
      if (ch === '`') inBacktick = false;
      continue;
    }
    if (ch === '"') { inDouble = true; cur += ch; continue; }
    if (ch === '`') { inBacktick = true; cur += ch; continue; }
    if (ch === '|') {
      const t = cur.replace(/\s+/g, ' ').trim();
      if (t) parts.push(t);
      cur = '';
      continue;
    }
    cur += ch;
  }
  const tail = cur.replace(/\s+/g, ' ').trim();
  if (tail) parts.push(tail);
  if (!parts.length) return '';
  return parts.map((p, i) => (i === 0 ? p : `| ${p}`)).join('\n');
}

export interface EsqlLintIssue {
  severity: 'error' | 'warning';
  message: string;
}

/** ES|QL 语法与集群 ES 版本体检。 */
export function lintEsql(query: string, caps?: EsClusterCaps | null): EsqlLintIssue[] {
  const issues: EsqlLintIssue[] = [];
  const src = String(query || '').trim();
  if (!src) return issues;

  if (caps?.known && !caps.esql) {
    issues.push({
      severity: 'warning',
      message: `当前集群为 ES ${caps.version}，原生 ES|QL 需要 8.11+（建议切换为 ES-SQL 方言执行）`,
    });
  }
  if (!/^(FROM|ROW|SHOW\s+INFO|TS)\b/i.test(src)) {
    issues.push({
      severity: 'error',
      message: 'ES|QL 查询必须以源命令开头（如 FROM "index"、ROW 或 SHOW INFO）',
    });
  }
  if (/\|\s*$/.test(src)) {
    issues.push({
      severity: 'error',
      message: '管道符 | 后缺少后续处理命令（如 WHERE / STATS / LIMIT）',
    });
  }
  let inDouble = false;
  for (let i = 0; i < src.length; i++) {
    const ch = src[i]!;
    if (ch === '\\' && inDouble) { i++; continue; }
    if (ch === '"') inDouble = !inDouble;
  }
  if (inDouble) {
    issues.push({ severity: 'error', message: '存在未闭合的双引号字符串' });
  }
  if (/^FROM\b/i.test(src) && !/\b(LIMIT|STATS)\b/i.test(src)) {
    issues.push({
      severity: 'warning',
      message: '未声明 LIMIT 或 STATS，大索引可能返回默认上限行，建议追加 | LIMIT 100',
    });
  }
  return issues;
}

type MonacoApi = typeof import('monaco-editor/esm/vs/editor/editor.api');

export interface EsqlCompletionCtx {
  isEsql(): boolean;
  indices(): Array<{ index?: string }>;
  curFields(): FieldItem[];
}

/** 在当前 sql 语言上按需追加 ES|QL 预测补全（仅当 isEsql() 为真时生效，零干扰 ES-SQL）。 */
export function registerEsqlCompletion(monaco: MonacoApi, getCtx: () => EsqlCompletionCtx): { dispose: () => void } {
  const sub = monaco.languages.registerCompletionItemProvider('sql', {
    triggerCharacters: ['|', ' ', '.', '"'],
    provideCompletionItems(model, position) {
      const ctx = getCtx();
      if (!ctx.isEsql()) return { suggestions: [] };
      const linePrefix = model.getValueInRange({
        startLineNumber: position.lineNumber,
        startColumn: 1,
        endLineNumber: position.lineNumber,
        endColumn: position.column,
      });
      const word = model.getWordUntilPosition(position);
      const range = {
        startLineNumber: position.lineNumber,
        endLineNumber: position.lineNumber,
        startColumn: word.startColumn,
        endColumn: word.endColumn,
      };

      /* 1) 管道符 | 之后 → 补全 ES|QL 管道命令 */
      if (/\|\s*[A-Za-z_]*$/.test(linePrefix)) {
        return {
          suggestions: ESQL_COMMANDS.filter(c => !c.source).map((c, idx) => ({
            label: c.cmd,
            kind: monaco.languages.CompletionItemKind.Keyword,
            detail: `ES|QL · ${c.detail}`,
            insertText: c.snippet,
            insertTextRules: monaco.languages.CompletionItemInsertTextRule.InsertAsSnippet,
            sortText: '!' + String(idx).padStart(2, '0'),
            range,
          })),
        };
      }

      /* 2) FROM 之后 → 补全当前集群真实索引名 */
      const fromM = /\bFROM\s+"?([\w.*-]*)$/i.exec(linePrefix);
      if (fromM) {
        const needle = (fromM[1] || '').toLowerCase();
        const allNames = ctx.indices().map(i => String(i.index || '')).filter(Boolean);
        const names = allNames
          .filter(n => !needle || n.toLowerCase().includes(needle))
          .sort((a, b) => {
            const ap = needle && a.toLowerCase().startsWith(needle) ? 0 : 1;
            const bp = needle && b.toLowerCase().startsWith(needle) ? 0 : 1;
            return ap - bp || a.localeCompare(b);
          })
          .slice(0, 40);
        return {
          suggestions: names.map((name, idx) => ({
            label: name,
            kind: monaco.languages.CompletionItemKind.Module,
            detail: 'ES|QL 索引 / 数据流',
            insertText: linePrefix.trimEnd().endsWith('"') ? name : `"${name}"`,
            sortText: '!' + String(idx).padStart(2, '0'),
            range,
          })),
        };
      }

      /* 3) 行首空位 → 源命令 */
      if (/^\s*[A-Za-z_]*$/.test(linePrefix) && position.lineNumber === 1) {
        return {
          suggestions: ESQL_COMMANDS.filter(c => c.source).map((c, idx) => ({
            label: c.cmd,
            kind: monaco.languages.CompletionItemKind.Keyword,
            detail: `ES|QL · ${c.detail}`,
            insertText: c.snippet,
            insertTextRules: monaco.languages.CompletionItemInsertTextRule.InsertAsSnippet,
            sortText: '!' + String(idx).padStart(2, '0'),
            range,
          })),
        };
      }

      /* 4) 子句内部 → 字段 + ES|QL 聚合/标量函数 */
      const fields = searchFields({ fields: ctx.curFields(), query: word.word || '', cap: 40 }).flat;
      const fieldItems = fields.map((f, idx) => ({
        label: f.path,
        kind: monaco.languages.CompletionItemKind.Field,
        detail: `字段 · ${f.type}`,
        insertText: f.path,
        sortText: '!0' + String(idx).padStart(2, '0'),
        range,
      }));
      const fnItems = ESQL_FUNCTIONS.map((fn, idx) => ({
        label: fn.name,
        kind: monaco.languages.CompletionItemKind.Function,
        detail: `ES|QL 函数 · ${fn.detail}`,
        insertText: fn.snippet,
        insertTextRules: monaco.languages.CompletionItemInsertTextRule.InsertAsSnippet,
        sortText: '!1' + String(idx).padStart(2, '0'),
        range,
      }));
      return { suggestions: [...fieldItems, ...fnItems] };
    },
  });
  return { dispose: () => sub.dispose() };
}
