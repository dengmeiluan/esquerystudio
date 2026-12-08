/*
 * Lucene query_string 智能体检与一键修复引擎（纯函数单源）。
 *
 * 针对 Elasticsearch query_string 高频踩坑点：
 * - 中文全角冒号/引号（： / “ / ”）导致字段匹配静默失效
 * - 小写布尔词 and / or / not（ES query_string 仅认大写 AND / OR / NOT，小写会被当作普通检索词）
 * - 未闭合双引号或括号导致 400 parsing_exception
 * - 前置通配符（*foo / ?foo / field:*foo）引发全词项扫描性能抖动
 */

export interface LuceneFinding {
  id: string;
  severity: 'err' | 'warn';
  message: string;
  suggestion: string;
  fixable: boolean;
}

/** 扫描 Lucene query_string 常见语法错误与性能隐患（零阻塞）。 */
export function analyzeLuceneQuery(raw: string): LuceneFinding[] {
  const q = String(raw ?? '').trim();
  if (!q || q === '*') return [];
  const findings: LuceneFinding[] = [];

  if (/[：“”‘’（）]/.test(q)) {
    findings.push({
      id: 'fullwidth-punct',
      severity: 'warn',
      message: '包含中文全角符号（：/“”/（））',
      suggestion: 'ES query_string 仅识别英文半角 : " ()，点击一键修复自动转换',
      fixable: true,
    });
  }

  /* 引号配对与括号配对检查（跳过转义字符） */
  let inQuote = false;
  let parenDepth = 0;
  let extraCloseParen = false;
  let outsideBuf = '';
  for (let i = 0; i < q.length; i += 1) {
    const ch = q[i]!;
    if (ch === '\\' && i + 1 < q.length) {
      i += 1;
      continue;
    }
    if (ch === '"') {
      inQuote = !inQuote;
      outsideBuf += ' ';
      continue;
    }
    if (inQuote) continue;
    outsideBuf += ch;
    if (ch === '(') parenDepth += 1;
    else if (ch === ')') {
      if (parenDepth > 0) parenDepth -= 1;
      else extraCloseParen = true;
    }
  }

  if (inQuote) {
    findings.push({
      id: 'unclosed-quote',
      severity: 'err',
      message: '双引号未闭合',
      suggestion: '未配对的 " 会直接触发 400 parsing_exception，可点击一键补全尾部引号',
      fixable: true,
    });
  }

  if (parenDepth > 0 || extraCloseParen) {
    findings.push({
      id: 'unbalanced-paren',
      severity: 'err',
      message: parenDepth > 0 ? `缺少 ${parenDepth} 个右括号 )` : '存在多余的右括号 )',
      suggestion: '括号不平衡会导致 query_string 解析失败，请配对补全或移除多余括号',
      fixable: parenDepth > 0 && !extraCloseParen,
    });
  }

  if (/(?:^|\s)(?:and|or|not)(?=\s|$)/.test(outsideBuf)) {
    findings.push({
      id: 'lowercase-bool',
      severity: 'warn',
      message: '布尔运算符使用了小写 and / or / not',
      suggestion: 'ES query_string 仅识别大写 AND / OR / NOT，小写会被当作普通关键词检索',
      fixable: true,
    });
  }

  if (/(?:^|[\s(:])[*?][^\s)*?]+/.test(outsideBuf)) {
    findings.push({
      id: 'leading-wildcard',
      severity: 'warn',
      message: '检测到前置通配符（*xxx / ?xxx）',
      suggestion: '前置通配符会扫描倒排字典全部词项；大索引建议改用前缀匹配或 ngram/wildcard 字段',
      fixable: false,
    });
  }

  return findings;
}

/** 一键安全修复：全角标点转半角 + 引号外独立 and/or/not 大写化 + 补齐末尾未闭合引号与右括号。 */
export function repairLuceneQuery(raw: string): { text: string; fixes: string[] } {
  let text = String(raw ?? '');
  const fixes: string[] = [];

  if (/[：“”‘’（）]/.test(text)) {
    text = text
      .replace(/：/g, ':')
      .replace(/[“”]/g, '"')
      .replace(/[‘’]/g, "'")
      .replace(/（/g, '(')
      .replace(/）/g, ')');
    fixes.push('中文全角符号转为英文半角');
  }

  /* 仅在双引号外部将独立小写 and / or / not 转为大写 */
  let out = '';
  let inQuote = false;
  let seg = '';
  let boolFixed = false;
  const flushSeg = () => {
    if (!seg) return;
    const replaced = seg.replace(/(^|\s)(and|or|not)(?=\s|$)/g, (_, pre: string, op: string) => {
      boolFixed = true;
      return pre + op.toUpperCase();
    });
    out += replaced;
    seg = '';
  };

  let parenDepth = 0;
  for (let i = 0; i < text.length; i += 1) {
    const ch = text[i]!;
    if (ch === '\\' && i + 1 < text.length) {
      if (inQuote) out += ch + text[i + 1]!;
      else seg += ch + text[i + 1]!;
      i += 1;
      continue;
    }
    if (ch === '"') {
      if (!inQuote) {
        flushSeg();
        inQuote = true;
        out += ch;
      } else {
        inQuote = false;
        out += ch;
      }
      continue;
    }
    if (inQuote) {
      out += ch;
    } else {
      if (ch === '(') parenDepth += 1;
      else if (ch === ')' && parenDepth > 0) parenDepth -= 1;
      seg += ch;
    }
  }
  flushSeg();
  text = out;
  if (boolFixed) fixes.push('布尔运算符已规范为大写 AND / OR / NOT');

  if (inQuote) {
    text += '"';
    fixes.push('已补全末尾缺失的双引号 "');
  }
  if (parenDepth > 0) {
    text += ')'.repeat(parenDepth);
    fixes.push(`已补全 ${parenDepth} 个缺失的右括号 )`);
  }

  return { text, fixes };
}
