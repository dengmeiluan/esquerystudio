import { stripJsonComments, repairJson } from './jsonc';

/* P2-7：待提交批量变更 → bulk NDJSON（Beekeeper「Copy To SQL」的 ES 对位）。
 编辑链的 pending 更改一键导出为 bulk API 请求体——审计/复现/在别处重放三合一。
 格式：动作行 + 文档行成对，符合 ES _bulk 规范（ndjson，末尾换行）。
 ⚠ 文档行只含变更字段（部分更新语义，与 api.updatePartial 同口径），不是全量 _source。 */

interface BulkChange { id: string; fields: Record<string, any> }

export function buildBulkNdjson(index: string, changes: BulkChange[]): string {
  if (!changes.length) return '';
  const lines: string[] = [];
  for (const c of changes) {
    lines.push(JSON.stringify({ update: { _index: index, _id: c.id } }));
    lines.push(JSON.stringify({ doc: c.fields }));
  }
  return lines.join('\n') + '\n';
}

/* NDJSON 配对即时校验抽为纯函数（427 内联 computed 不可单测）——
 bulk 执行最高频失败源（配对错/非法 JSON 行）执行前拦截。
 动作行（index/create/update/delete 开头的单行 JSON）与文档行配对：
 index/create/update 需要一行文档，delete 自带不需要；非动作行均视为文档行。 */

type NdjsonLint = { level: 'ok' | 'warn'; msg: string } | null;

const BULK_OPS = ['index', 'create', 'update', 'delete'];

export function ndjsonLint(text: string, mode: 'bulk' | 'msearch' | 'msearch-template' = 'bulk'): NdjsonLint {
  const lines = String(text || '').split('\n').map(l => l.trim()).filter(Boolean);
  if (!lines.length) return null;
  if (mode !== 'bulk') {
    let badJson = 0;
    for (const l of lines) {
      try { JSON.parse(l); } catch { badJson++; }
    }
    if (badJson) return { level: 'warn', msg: `${badJson} 行不是合法 JSON（头行/查询体行都必须是单行 JSON）` };
    if (lines.length % 2 !== 0) {
      const heads = Math.ceil(lines.length / 2);
      const bodies = Math.floor(lines.length / 2);
      return {
        level: 'warn',
        msg: `头行 ${heads} 行、查询体行 ${bodies} 行——数量不匹配（缺少${lines.length % 2 === 1 ? '查询体行' : '头行'}），执行会失败`,
      };
    }
    return { level: 'ok', msg: `配对正常：头行 ${lines.length / 2} · 查询体行 ${lines.length / 2}` };
  }
  let actions = 0, docs = 0, deletes = 0, badJson = 0;
  let expectDoc = false;
  for (const l of lines) {
    let obj: any = null;
    try { obj = JSON.parse(l); } catch { badJson++; expectDoc = false; continue; }
    if (expectDoc) { docs++; expectDoc = false; continue; }
    actions++;
    const op = obj && typeof obj === 'object' ? BULK_OPS.find(k => k in obj) : undefined;
    if (op === 'delete') deletes++;
    else expectDoc = true; /* 未知动作键也按动作行处理并期待文档行——避免整行被误计成文档 */
  }
  const needDoc = actions - deletes;
  if (badJson) return { level: 'warn', msg: `${badJson} 行不是合法 JSON（动作/文档行都必须是单行 JSON）` };
  if (needDoc !== docs) return { level: 'warn', msg: `动作 ${actions} 行（其中 delete ${deletes} 行）需要 ${needDoc} 行文档，当前文档行 ${docs} 行——数量不匹配，执行会部分失败` };
  return { level: 'ok', msg: `配对正常：动作 ${actions} 行（delete ${deletes}）· 文档 ${docs} 行` };
}

/** 扫描 JSON 对象流（支持多行美化 JSON 粘贴进 Bulk 编辑器），返回每个顶层对象的原始片段。 */
function extractTopLevelObjects(src: string): string[] | null {
  const out: string[] = [];
  let i = 0;
  const n = src.length;
  while (i < n) {
    while (i < n && /[\s,]/.test(src[i]!)) i++;
    if (i >= n) break;
    if (src[i] !== '{') return null;
    const start = i;
    let depth = 0;
    let inStr = false;
    let esc = false;
    for (; i < n; i++) {
      const ch = src[i]!;
      if (inStr) {
        if (esc) { esc = false; continue; }
        if (ch === '\\') { esc = true; continue; }
        if (ch === '"') inStr = false;
        continue;
      }
      if (ch === '"') { inStr = true; continue; }
      if (ch === '{') depth++;
      else if (ch === '}') {
        depth--;
        if (depth === 0) {
          i++;
          break;
        }
      }
    }
    if (depth !== 0) return null;
    out.push(src.slice(start, i));
  }
  return out.length ? out : null;
}

export interface BulkRepairResult {
  text: string;
  fixes: string[];
  opCount: number;
  valid: boolean;
}

/**
 * 智能 NDJSON 一键修复（单源引擎，复用 jsonc.ts 去注释/尾逗号）：
 * 1. 自动去除 // / /* *\/ 注释与尾逗号；
 * 2. 自动解包粘贴进来的 JSON 数组 `[ { "index": ... }, { ... } ]`；
 * 3. 自动将多行美化 JSON 对象拍平为严格单行 NDJSON；
 * 4. ES 7+ 模式下可选移除已废弃的 `_type` 动作元字段；
 * 5. 自动补齐 ES `_bulk` 规范要求的末尾换行符。
 */
export function repairBulkNdjson(text: string, opts?: { stripType?: boolean }): BulkRepairResult {
  const raw = String(text || '');
  if (!raw.trim()) return { text: raw, fixes: [], opCount: 0, valid: false };
  const fixes: string[] = [];
  let cleaned = stripJsonComments(raw).trim();
  if (cleaned !== raw.trim()) {
    fixes.push('移除注释或尾逗号');
  }

  let objects: any[] | null = null;
  if (cleaned.startsWith('[') && cleaned.endsWith(']')) {
    let arr: any = null;
    try { arr = JSON.parse(cleaned); }
    catch {
      const rep = repairJson(cleaned);
      if (rep.ok) {
        try { arr = JSON.parse(rep.fixed); } catch { /* ignore */ }
        if (arr && rep.changes.length) fixes.push(...rep.changes.filter(c => c !== '标准化格式'));
      }
    }
    if (Array.isArray(arr) && arr.length && arr.every(x => x && typeof x === 'object' && !Array.isArray(x))) {
      objects = arr;
      fixes.push('展开 JSON 数组为 NDJSON');
    }
  }

  if (!objects) {
    const chunks = extractTopLevelObjects(cleaned);
    if (!chunks) return { text: raw, fixes: [], opCount: 0, valid: false };
    const parsed: any[] = [];
    let hadMultiline = false;
    const chunkFixes = new Set<string>();
    for (const chunk of chunks) {
      if (chunk.includes('\n')) hadMultiline = true;
      try {
        parsed.push(JSON.parse(chunk));
      } catch {
        const rep = repairJson(chunk);
        if (!rep.ok) return { text: raw, fixes: [], opCount: 0, valid: false };
        try {
          parsed.push(JSON.parse(rep.fixed));
          rep.changes.filter(c => c !== '标准化格式').forEach(c => chunkFixes.add(c));
        } catch {
          return { text: raw, fixes: [], opCount: 0, valid: false };
        }
      }
    }
    objects = parsed;
    for (const cf of chunkFixes) if (!fixes.includes(cf)) fixes.push(cf);
    if (hadMultiline) fixes.push('多行美化 JSON 拍平为单行 NDJSON');
  }

  let strippedTypes = 0;
  let opCount = 0;
  let expectDoc = false;
  const normalizedLines: string[] = [];
  for (const item of objects) {
    const clone = item && typeof item === 'object' ? { ...item } : item;
    if (expectDoc) {
      expectDoc = false;
      normalizedLines.push(JSON.stringify(clone));
      continue;
    }
    const opKey = clone && typeof clone === 'object' ? BULK_OPS.find(k => k in clone) : undefined;
    if (opKey) {
      opCount++;
      if (opts?.stripType && clone[opKey] && typeof clone[opKey] === 'object' && '_type' in clone[opKey]) {
        const meta = { ...clone[opKey] };
        delete meta._type;
        clone[opKey] = meta;
        strippedTypes++;
      }
      if (opKey !== 'delete') expectDoc = true;
    }
    normalizedLines.push(JSON.stringify(clone));
  }
  if (strippedTypes > 0) fixes.push(`移除 ${strippedTypes} 处已废弃的 _type`);

  const out = normalizedLines.join('\n') + '\n';
  if (!raw.endsWith('\n') && out !== raw && !fixes.length) {
    fixes.push('补齐末尾换行符');
  }
  const lint = ndjsonLint(out, 'bulk');
  return {
    text: out,
    fixes,
    opCount,
    valid: lint?.level === 'ok',
  };
}

export interface BulkNdjsonAdvice {
  fixable: boolean;
  warnings: string[];
  repairSummary: string;
}

/** 结合集群主版本（ES 6.7–9.x）分析 Bulk NDJSON 可修复项与跨版本兼容性风险。 */
export function analyzeBulkNdjson(text: string, esMajor?: number | null): BulkNdjsonAdvice {
  const raw = String(text || '');
  if (!raw.trim()) return { fixable: false, warnings: [], repairSummary: '' };
  const stripType = esMajor != null && esMajor >= 7;
  const warnings: string[] = [];
  if (stripType && /"_type"\s*:/.test(raw)) {
    warnings.push(`ES ${esMajor}.x 已移除 mapping _type，动作行中的 _type 会触发 400 拒绝`);
  }
  const rep = repairBulkNdjson(raw, { stripType });
  const changed = rep.text !== raw && rep.fixes.length > 0;
  return {
    fixable: changed,
    warnings,
    repairSummary: rep.fixes.join(' · '),
  };
}
