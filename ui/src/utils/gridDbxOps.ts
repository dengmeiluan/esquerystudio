/**
 * DBX 级表格纯函数内核（单源，供 DataGrid 消费，零 UI 耦合、100% 可单测）：
 * 1. 表头列内快筛表达式求值（支持 > / >= / < / <= / a..b / != / = / ~regex / null / !null / 子串包含）
 * 2. 双行并排 Diff 对比与 Markdown 导出
 * 3. 值检视器智能解码（JSON / ISO & Epoch 时间戳 / 数值 / 文本统计）
 * 4. DBX 智能复制格式（SQL IN (...) 列表 / ES _bulk NDJSON）
 */

export function matchInlineFilterExpr(cellValue: unknown, rawExpr: string): boolean {
  const expr = String(rawExpr ?? '').trim();
  if (!expr) return true;
  const low = expr.toLowerCase();
  const isNull = cellValue === null || cellValue === undefined || cellValue === '';

  if (low === 'null' || low === '∅' || low === 'empty') return isNull;
  if (low === '!null' || low === '!empty' || low === 'notnull') return !isNull;

  const text = isNull
    ? ''
    : typeof cellValue === 'object'
      ? JSON.stringify(cellValue)
      : String(cellValue);

  /* 数值范围 a..b */
  const rangeM = expr.match(/^(-?\d+(?:\.\d+)?)\s*\.\.\s*(-?\d+(?:\.\d+)?)$/);
  if (rangeM) {
    const n = Number(cellValue);
    if (!Number.isFinite(n) || isNull) return false;
    const lo = Number(rangeM[1]);
    const hi = Number(rangeM[2]);
    return n >= Math.min(lo, hi) && n <= Math.max(lo, hi);
  }

  /* 数值比较 >= / <= / > / < */
  const cmpM = expr.match(/^(>=|<=|>|<)\s*(-?\d+(?:\.\d+)?)$/);
  if (cmpM) {
    const n = Number(cellValue);
    if (!Number.isFinite(n) || isNull) return false;
    const target = Number(cmpM[2]);
    switch (cmpM[1]) {
      case '>=': return n >= target;
      case '<=': return n <= target;
      case '>': return n > target;
      case '<': return n < target;
    }
  }

  /* 正则 ~pattern */
  if (expr.startsWith('~') && expr.length > 1) {
    try {
      const re = new RegExp(expr.slice(1), 'i');
      return re.test(text);
    } catch {
      return text.toLowerCase().includes(expr.slice(1).toLowerCase());
    }
  }

  /* 排除 !=val */
  if (expr.startsWith('!=') && expr.length > 2) {
    const needle = expr.slice(2).trim().toLowerCase();
    return !text.toLowerCase().includes(needle);
  }

  /* 精确匹配 =val */
  if (expr.startsWith('=') && expr.length > 1) {
    const needle = expr.slice(1).trim().toLowerCase();
    return text.toLowerCase() === needle;
  }

  return text.toLowerCase().includes(low);
}

export type GridDiffStatus = 'changed' | 'onlyA' | 'onlyB' | 'same';

export interface GridRowDiffItem {
  col: string;
  valA: string;
  valB: string;
  status: GridDiffStatus;
}

export interface GridRowDiffResult {
  items: GridRowDiffItem[];
  changedCount: number;
  onlyACount: number;
  onlyBCount: number;
  sameCount: number;
}

function stableCellStr(v: unknown): string {
  if (v === null || v === undefined) return '';
  if (typeof v === 'object') {
    try { return JSON.stringify(v); } catch { return String(v); }
  }
  return String(v);
}

export function diffGridRows(
  rowA: Record<string, unknown>,
  rowB: Record<string, unknown>,
  cols: readonly string[],
): GridRowDiffResult {
  const keys = [...new Set([...cols, ...Object.keys(rowA || {}), ...Object.keys(rowB || {})])];
  const items: GridRowDiffItem[] = [];
  let changedCount = 0;
  let onlyACount = 0;
  let onlyBCount = 0;
  let sameCount = 0;

  for (const col of keys) {
    const hasA = rowA?.[col] !== undefined && rowA?.[col] !== null;
    const hasB = rowB?.[col] !== undefined && rowB?.[col] !== null;
    const valA = stableCellStr(rowA?.[col]);
    const valB = stableCellStr(rowB?.[col]);
    let status: GridDiffStatus;
    if (!hasA && !hasB) {
      status = 'same';
      sameCount++;
    } else if (hasA && !hasB) {
      status = 'onlyA';
      onlyACount++;
    } else if (!hasA && hasB) {
      status = 'onlyB';
      onlyBCount++;
    } else if (valA === valB) {
      status = 'same';
      sameCount++;
    } else {
      status = 'changed';
      changedCount++;
    }
    items.push({ col, valA: hasA ? valA : '∅', valB: hasB ? valB : '∅', status });
  }
  return { items, changedCount, onlyACount, onlyBCount, sameCount };
}

export function formatRowDiffMarkdown(labelA: string, labelB: string, items: readonly GridRowDiffItem[]): string {
  const esc = (s: string) => s.replace(/\|/g, '\\|').replace(/[\r\n]+/g, ' ');
  const stLabel = (s: GridDiffStatus) =>
    s === 'changed' ? '变更' : s === 'onlyA' ? '仅 A' : s === 'onlyB' ? '仅 B' : '一致';
  return [
    `| 字段 | ${esc(labelA)} | ${esc(labelB)} | 状态 |`,
    '| --- | --- | --- | --- |',
    ...items.map(it => `| \`${esc(it.col)}\` | ${esc(it.valA)} | ${esc(it.valB)} | ${stLabel(it.status)} |`),
  ].join('\n');
}

export function formatSqlInList(values: readonly unknown[]): string {
  const seen = new Set<string>();
  const tokens: string[] = [];
  for (const v of values) {
    if (v === null || v === undefined || v === '') continue;
    let tok: string;
    if (typeof v === 'number' && Number.isFinite(v)) {
      tok = String(v);
    } else if (typeof v === 'boolean') {
      tok = v ? 'true' : 'false';
    } else {
      const s = typeof v === 'object' ? JSON.stringify(v) : String(v);
      tok = `'${s.replace(/'/g, "''")}'`;
    }
    if (!seen.has(tok)) {
      seen.add(tok);
      tokens.push(tok);
    }
  }
  return tokens.length ? `(${tokens.join(', ')})` : '';
}

export function formatDocsBulkNdjson(
  index: string,
  docs: ReadonlyArray<{ _id?: string; _index?: string; _source?: Record<string, unknown> }>,
): string {
  if (!docs.length) return '';
  const lines: string[] = [];
  for (const d of docs) {
    const meta: Record<string, string> = {};
    const targetIdx = d._index || index;
    if (targetIdx) meta._index = targetIdx;
    if (d._id) meta._id = d._id;
    lines.push(JSON.stringify({ index: meta }));
    lines.push(JSON.stringify(d._source ?? {}));
  }
  return lines.join('\n') + '\n';
}

export interface InspectedCellInfo {
  kind: 'null' | 'json' | 'date' | 'number' | 'boolean' | 'text';
  formatted: string;
  isJson: boolean;
  meta: string;
  decodedDate?: { local: string; utc: string; epochMs: number };
}

function tryDecodeDate(value: unknown, colType?: string): { local: string; utc: string; epochMs: number } | undefined {
  let ms: number | null = null;
  if (typeof value === 'number' && Number.isFinite(value)) {
    /* 13 位毫秒（2001..2100）或 date 类型 10 位秒 */
    if (value >= 1e12 && value <= 4.1e12) ms = value;
    else if (colType === 'date' && value >= 1e9 && value <= 4.1e9) ms = value * 1000;
  } else if (typeof value === 'string') {
    const t = value.trim();
    if (/^\d{4}-\d{2}-\d{2}(?:[T ]\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:Z|[+-]\d{2}:?\d{2})?)?$/.test(t)) {
      const p = Date.parse(t);
      if (Number.isFinite(p)) ms = p;
    }
  }
  if (ms == null) return undefined;
  const d = new Date(ms);
  const pad = (n: number) => String(n).padStart(2, '0');
  const local = `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`;
  return { local, utc: d.toISOString(), epochMs: ms };
}

export function inspectGridCell(value: unknown, colType?: string): InspectedCellInfo {
  if (value === null || value === undefined) {
    return { kind: 'null', formatted: 'null', isJson: false, meta: '空值 (null / undefined)' };
  }
  if (typeof value === 'boolean') {
    return { kind: 'boolean', formatted: String(value), isJson: false, meta: '布尔值 (boolean)' };
  }
  if (typeof value === 'object') {
    const pretty = JSON.stringify(value, null, 2);
    const meta = Array.isArray(value)
      ? `数组 · ${value.length} 项 · ${pretty.length} 字符`
      : `对象 · ${Object.keys(value as Record<string, unknown>).length} 键 · ${pretty.length} 字符`;
    return { kind: 'json', formatted: pretty, isJson: true, meta };
  }
  if (typeof value === 'number') {
    const dt = tryDecodeDate(value, colType);
    if (dt) {
      return {
        kind: 'date',
        formatted: String(value),
        isJson: false,
        meta: `时间戳 · 本地 ${dt.local} · UTC ${dt.utc}`,
        decodedDate: dt,
      };
    }
    return {
      kind: 'number',
      formatted: String(value),
      isJson: false,
      meta: `数值 · 千分位 ${value.toLocaleString('en-US')}`,
    };
  }
  const s = String(value);
  const dt = tryDecodeDate(s, colType);
  if (dt) {
    return {
      kind: 'date',
      formatted: s,
      isJson: false,
      meta: `时间 · 本地 ${dt.local} · epoch ${dt.epochMs}`,
      decodedDate: dt,
    };
  }
  const trimmed = s.trim();
  if ((trimmed.startsWith('{') && trimmed.endsWith('}')) || (trimmed.startsWith('[') && trimmed.endsWith(']'))) {
    try {
      const parsed = JSON.parse(trimmed);
      const pretty = JSON.stringify(parsed, null, 2);
      return {
        kind: 'json',
        formatted: pretty,
        isJson: true,
        meta: `JSON 字符串 · ${pretty.length} 字符`,
      };
    } catch { /* treat as plain text */ }
  }
  const lines = s.split('\n').length;
  return {
    kind: 'text',
    formatted: s,
    isJson: false,
    meta: `文本 · ${s.length} 字符${lines > 1 ? ` · ${lines} 行` : ''}`,
  };
}
