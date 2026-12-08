import type { SearchHit } from '../types';
import { parseBytes } from './format';

export interface DocQuickFacet {
  field: string;
  value: string;
  count: number;
  luceneExpr: string;
}

export interface ShardSkewSummary {
  totalCount: number;
  primaryCount: number;
  replicaCount: number;
  unhealthyCount: number;
  maxPrimaryBytes: number;
  avgPrimaryBytes: number;
  skewRatio: number;
  skewed: boolean;
  hottestNode: string;
}

export type IndexDrawerFacet = 'all' | 'biz' | 'sys' | 'aliased' | 'empty';

export interface IndexDrawerFacetCounts {
  all: number;
  biz: number;
  sys: number;
  aliased: number;
  empty: number;
}

const FACET_SKIP_FIELDS = new Set(['_id', '_index', '_score', 'id', 'uuid', 'trace_id', 'traceId', 'timestamp', '@timestamp']);
const FACET_GOOD_TYPES = new Set(['keyword', 'constant_keyword', 'boolean', 'short', 'byte']);

function formatLuceneQuickExpr(field: string, value: string): string {
  return `${field}:"${value.replace(/\\/g, '\\\\').replace(/"/g, '\\"')}"`;
}

/**
 * 扫描当前文档命中集中的低基数离散字段（keyword/boolean 或短字符串），
 * 自动提取高频值作为一键 Lucene 下钻/排除分面芯片。
 */
export function extractDocQuickFacets(
  hits: SearchHit[],
  fieldTypes: Record<string, string> = {},
  maxChips = 8,
): DocQuickFacet[] {
  if (!Array.isArray(hits) || hits.length < 2 || maxChips <= 0) return [];
  const fieldCounts = new Map<string, Map<string, number>>();
  const fieldOrder: string[] = [];

  for (const h of hits) {
    const src = h?._source;
    if (!src || typeof src !== 'object') continue;
    for (const [k, raw] of Object.entries(src)) {
      if (!k || FACET_SKIP_FIELDS.has(k)) continue;
      if (raw == null || typeof raw === 'object') continue;
      const esType = fieldTypes[k] || '';
      if (esType && !FACET_GOOD_TYPES.has(esType)) continue;
      if (!esType && typeof raw === 'number') continue;
      const str = String(raw).trim();
      if (!str || str.length > 36 || /[\r\n]/.test(str)) continue;
      if (/^\d{4}-\d{2}-\d{2}/.test(str)) continue;
      let valMap = fieldCounts.get(k);
      if (!valMap) {
        valMap = new Map<string, number>();
        fieldCounts.set(k, valMap);
        fieldOrder.push(k);
      }
      valMap.set(str, (valMap.get(str) || 0) + 1);
    }
  }

  /* 筛选具备业务分面区分度的字段：至少 2 个不同值、唯一率不过高（过滤唯一 ID/标题） */
  const candidates: { field: string; entries: [string, number][]; priority: number }[] = [];
  for (const field of fieldOrder) {
    const valMap = fieldCounts.get(field)!;
    const distinct = valMap.size;
    if (distinct < 2 || distinct > 12) continue;
    const entries = [...valMap.entries()].sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0]));
    const topCount = entries[0]?.[1] || 0;
    if (topCount < 2 && hits.length >= 4) continue;
    const totalObs = entries.reduce((sum, [, c]) => sum + c, 0);
    if (distinct >= Math.max(4, totalObs)) continue;
    const esType = fieldTypes[field] || '';
    const priority = (esType === 'keyword' || esType === 'boolean' ? 10 : 0) + topCount;
    candidates.push({ field, entries, priority });
  }

  candidates.sort((a, b) => b.priority - a.priority || a.field.localeCompare(b.field));
  const pickedFields = candidates.slice(0, 3);
  const perFieldCap = pickedFields.length >= 3 ? 3 : 4;
  const out: DocQuickFacet[] = [];

  for (const c of pickedFields) {
    for (const [value, count] of c.entries.slice(0, perFieldCap)) {
      if (out.length >= maxChips) break;
      out.push({
        field: c.field,
        value,
        count,
        luceneExpr: formatLuceneQuickExpr(c.field, value),
      });
    }
    if (out.length >= maxChips) break;
  }

  return out;
}

/** 分析索引分片的角色分布、异常分片数与主分片存储倾斜度（最大/均值 >= 2.0 触发预警）。 */
export function analyzeShardSkew(shardRows: any[]): ShardSkewSummary {
  const rows = Array.isArray(shardRows) ? shardRows : [];
  let primaryCount = 0;
  let replicaCount = 0;
  let unhealthyCount = 0;
  let totalPrimaryBytes = 0;
  let maxPrimaryBytes = 0;
  let hottestNode = '';

  for (const s of rows) {
    if (!s || typeof s !== 'object') continue;
    const isPrimary = s.prirep === 'p';
    if (isPrimary) primaryCount += 1;
    else replicaCount += 1;
    if (s.state !== 'STARTED') unhealthyCount += 1;

    if (isPrimary) {
      const b = typeof s.storeBytes === 'number' && Number.isFinite(s.storeBytes)
        ? s.storeBytes
        : (parseBytes(s.store) ?? 0);
      totalPrimaryBytes += Math.max(0, b);
      if (b > maxPrimaryBytes) {
        maxPrimaryBytes = b;
        hottestNode = String(s.node || '');
      }
    }
  }

  const avgPrimaryBytes = primaryCount > 0 ? totalPrimaryBytes / primaryCount : 0;
  const skewRatio = primaryCount >= 2 && avgPrimaryBytes > 0
    ? Number((maxPrimaryBytes / avgPrimaryBytes).toFixed(2))
    : 1;
  const skewed = primaryCount >= 2 && maxPrimaryBytes > 0 && skewRatio >= 2.0;

  return {
    totalCount: rows.length,
    primaryCount,
    replicaCount,
    unhealthyCount,
    maxPrimaryBytes,
    avgPrimaryBytes,
    skewRatio,
    skewed,
    hottestNode,
  };
}

/** 索引抽屉高频维度快筛谓词（业务 / 系统点号前缀 / 已挂别名 / 空文档索引）。 */
export function matchIndexDrawerFacet(
  idx: { index?: string; ['docs.count']?: string | number | null },
  hasAliases: boolean,
  facet: IndexDrawerFacet,
): boolean {
  if (facet === 'all') return true;
  const name = String(idx?.index || '');
  if (facet === 'sys') return name.startsWith('.');
  if (facet === 'biz') return !name.startsWith('.');
  if (facet === 'aliased') return hasAliases;
  if (facet === 'empty') {
    const raw = idx?.['docs.count'];
    const n = typeof raw === 'number' ? raw : Number(String(raw ?? '').replace(/,/g, ''));
    return !Number.isFinite(n) || n <= 0;
  }
  return true;
}

/** 统计索引抽屉五个分面维度的实时数量。 */
export function countIndexDrawerFacets(
  indices: Array<{ index?: string; ['docs.count']?: string | number | null }>,
  aliasMap: Map<string, string[]>,
): IndexDrawerFacetCounts {
  const counts: IndexDrawerFacetCounts = { all: 0, biz: 0, sys: 0, aliased: 0, empty: 0 };
  for (const idx of indices || []) {
    counts.all += 1;
    const name = String(idx?.index || '');
    const hasAliases = (aliasMap.get(name)?.length || 0) > 0;
    if (matchIndexDrawerFacet(idx, hasAliases, 'sys')) counts.sys += 1;
    else counts.biz += 1;
    if (hasAliases) counts.aliased += 1;
    if (matchIndexDrawerFacet(idx, hasAliases, 'empty')) counts.empty += 1;
  }
  return counts;
}
