import { describe, it, expect, beforeEach } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import {
  matchInlineFilterExpr,
  diffGridRows,
  formatRowDiffMarkdown,
  formatSqlInList,
  formatDocsBulkNdjson,
  inspectGridCell,
} from '../utils/gridDbxOps';
import {
  loadDslWorksheets,
  saveDslWorksheets,
  createNextWorksheet,
  formatWorksheetBadge,
  MAX_DSL_WORKSHEETS,
} from '../utils/dslWorksheets';
import {
  extractDocQuickFacets,
  analyzeShardSkew,
  matchIndexDrawerFacet,
  countIndexDrawerFacets,
} from '../utils/indexHubInsights';

const read = (rel: string) => readFileSync(join(__dirname, '..', rel), 'utf-8');

describe('Wave 5 — DBX 表格内核纯函数 (gridDbxOps)', () => {
  it('matchInlineFilterExpr 支持空值、比较、区间、不等、精确、正则与子串', () => {
    expect(matchInlineFilterExpr(null, 'null')).toBe(true);
    expect(matchInlineFilterExpr('', '∅')).toBe(true);
    expect(matchInlineFilterExpr('abc', 'null')).toBe(false);
    expect(matchInlineFilterExpr('abc', '!null')).toBe(true);
    expect(matchInlineFilterExpr(null, '!empty')).toBe(false);

    expect(matchInlineFilterExpr(42, '>=40')).toBe(true);
    expect(matchInlineFilterExpr(39, '>=40')).toBe(false);
    expect(matchInlineFilterExpr(10, '<=10')).toBe(true);
    expect(matchInlineFilterExpr(15, '>10')).toBe(true);
    expect(matchInlineFilterExpr(8, '<10')).toBe(true);
    expect(matchInlineFilterExpr(25, '10..30')).toBe(true);
    expect(matchInlineFilterExpr(35, '10..30')).toBe(false);

    expect(matchInlineFilterExpr('ACTIVE', '=active')).toBe(true);
    expect(matchInlineFilterExpr('ACTIVE_2', '=active')).toBe(false);
    expect(matchInlineFilterExpr('CLOSED', '!=active')).toBe(true);
    expect(matchInlineFilterExpr('ACTIVE', '!=active')).toBe(false);

    expect(matchInlineFilterExpr('ord-2026-009', '~^ord-\\d{4}-\\d+$')).toBe(true);
    expect(matchInlineFilterExpr('bad-id', '~^ord-\\d{4}-\\d+$')).toBe(false);
    expect(matchInlineFilterExpr('Elasticsearch 8.15', '8.15')).toBe(true);
  });

  it('diffGridRows & formatRowDiffMarkdown 精确识别变更/仅左/仅右/相同并导出 Markdown', () => {
    const a = { _id: 'd1', status: 'ACTIVE', amount: 100, extraA: 'only-left' };
    const b = { _id: 'd2', status: 'CLOSED', amount: 100, extraB: 'only-right' };
    const res = diffGridRows(a, b, ['status', 'amount', 'extraA', 'extraB']);
    expect(res.changedCount).toBe(2); /* _id + status */
    expect(res.onlyACount).toBe(1);
    expect(res.onlyBCount).toBe(1);
    expect(res.sameCount).toBe(1);
    expect(res.items.find(i => i.col === 'status')?.status).toBe('changed');
    expect(res.items.find(i => i.col === 'amount')?.status).toBe('same');
    expect(res.items.find(i => i.col === 'extraA')?.status).toBe('onlyA');
    expect(res.items.find(i => i.col === 'extraB')?.status).toBe('onlyB');

    const diffOnly = res.items.filter(i => i.status !== 'same');
    const md = formatRowDiffMarkdown('d1', 'd2', diffOnly);
    expect(md).toContain('| 字段 | d1 | d2 | 状态 |');
    expect(md).toContain('`status`');
    expect(md).not.toContain('`amount`');
  });

  it('formatSqlInList & formatDocsBulkNdjson 生成合法 SQL IN 与 ES _bulk NDJSON', () => {
    expect(formatSqlInList([10, 20, 10, null])).toBe('(10, 20)');
    expect(formatSqlInList(["O'Neil", 'Bob', 'Bob'])).toBe("('O''Neil', 'Bob')");
    expect(formatSqlInList([])).toBe('');

    const ndjson = formatDocsBulkNdjson('orders_v1', [
      { _id: '1', _source: { total: 99 } },
      { _id: '2', _index: 'orders_v2', _source: { total: 120 } },
    ]);
    const lines = ndjson.trim().split('\n');
    expect(lines.length).toBe(4);
    expect(JSON.parse(lines[0])).toEqual({ index: { _index: 'orders_v1', _id: '1' } });
    expect(JSON.parse(lines[1])).toEqual({ total: 99 });
    expect(JSON.parse(lines[2])).toEqual({ index: { _index: 'orders_v2', _id: '2' } });
  });

  it('inspectGridCell 智能解码 JSON、ISO/Epoch 时间戳、数值、布尔与空值', () => {
    const j = inspectGridCell({ a: 1, b: [2] }, 'object');
    expect(j.kind).toBe('json');
    expect(j.isJson).toBe(true);
    expect(j.formatted).toContain('"a": 1');

    const iso = inspectGridCell('2026-08-19T08:00:00Z', 'date');
    expect(iso.kind).toBe('date');
    expect(iso.decodedDate?.utc).toContain('2026-08-19T08:00:00');

    const epoch = inspectGridCell(1755590400000, 'date');
    expect(epoch.kind).toBe('date');
    expect(epoch.decodedDate?.epochMs).toBe(1755590400000);

    expect(inspectGridCell(12345.6, 'double').kind).toBe('number');
    expect(inspectGridCell(true, 'boolean').kind).toBe('boolean');
    expect(inspectGridCell(null).kind).toBe('null');
  });
});

describe('Wave 5 — 查询工作台多草稿页签 (dslWorksheets)', () => {
  beforeEach(() => localStorage.clear());

  it('默认兜底、持久化、最多 8 页签、唯一命名与克隆命名', () => {
    const init = loadDslWorksheets('prod-a', '{"query":{"match_all":{}}}');
    expect(init.length).toBe(1);
    expect(init[0].title).toBe('查询 1');

    const next = createNextWorksheet(init, '{"size":10}');
    expect(next.title).toBe('查询 2');

    const cloned = createNextWorksheet([...init, next], '{"size":10}', '查询 2');
    expect(cloned.title).toBe('查询 2 副本');
    const cloned2 = createNextWorksheet([...init, next, cloned], '{"size":10}', '查询 2 副本');
    expect(cloned2.title).toBe('查询 2 副本2');

    const many = Array.from({ length: 12 }, (_, i) => ({
      id: `ws-${i}`, title: `查询 ${i + 1}`, dsl: '{}', lastTotal: i * 100, lastTook: 5,
    }));
    saveDslWorksheets('prod-a', many);
    const reloaded = loadDslWorksheets('prod-a', '{}');
    expect(reloaded.length).toBe(MAX_DSL_WORKSHEETS);
    expect(formatWorksheetBadge({ lastTotal: 15200, lastTook: 14 })).toBe('15.2k · 14ms');
    expect(formatWorksheetBadge({ lastTotal: 42, lastTook: 3 })).toBe('42 · 3ms');
    expect(formatWorksheetBadge({ lastTotal: null, lastTook: null })).toBe('');
  });
});

describe('Wave 5 — 索引工作区文档分面、分片倾斜与抽屉维度 (indexHubInsights)', () => {
  it('extractDocQuickFacets 仅提取低基数离散字段并自动跳过唯一 ID/时间戳', () => {
    const hits = [
      { _id: '1', _source: { status: 'ACTIVE', region: 'cn-east', title: 'Report A 2026', created_at: '2026-08-01T00:00:00Z' } },
      { _id: '2', _source: { status: 'ACTIVE', region: 'cn-east', title: 'Report B 2026', created_at: '2026-08-02T00:00:00Z' } },
      { _id: '3', _source: { status: 'CLOSED', region: 'us-west', title: 'Report C 2026', created_at: '2026-08-03T00:00:00Z' } },
      { _id: '4', _source: { status: 'ACTIVE', region: 'us-west', title: 'Report D 2026', created_at: '2026-08-04T00:00:00Z' } },
    ] as any;
    const facets = extractDocQuickFacets(hits, { status: 'keyword', region: 'keyword', title: 'text', created_at: 'date' });
    expect(facets.some(f => f.field === 'status' && f.value === 'ACTIVE' && f.count === 3)).toBe(true);
    expect(facets.some(f => f.field === 'region' && f.value === 'cn-east')).toBe(true);
    expect(facets.some(f => f.field === 'title' || f.field === 'created_at')).toBe(false);
  });

  it('analyzeShardSkew 精准检测主分片存储倾斜 (>= 2.0x) 与异常分片', () => {
    const skewed = analyzeShardSkew([
      { shard: '0', prirep: 'p', state: 'STARTED', storeBytes: 900_000_000, node: 'es-node-1' },
      { shard: '1', prirep: 'p', state: 'STARTED', storeBytes: 100_000_000, node: 'es-node-2' },
      { shard: '2', prirep: 'p', state: 'STARTED', storeBytes: 100_000_000, node: 'es-node-3' },
      { shard: '0', prirep: 'r', state: 'UNASSIGNED', storeBytes: 0, node: '' },
    ]);
    expect(skewed.primaryCount).toBe(3);
    expect(skewed.replicaCount).toBe(1);
    expect(skewed.unhealthyCount).toBe(1);
    expect(skewed.skewed).toBe(true);
    expect(skewed.hottestNode).toBe('es-node-1');
    expect(skewed.skewRatio).toBeGreaterThanOrEqual(2.0);

    const balanced = analyzeShardSkew([
      { shard: '0', prirep: 'p', state: 'STARTED', store: '120mb', node: 'n1' },
      { shard: '1', prirep: 'p', state: 'STARTED', store: '110mb', node: 'n2' },
    ]);
    expect(balanced.skewed).toBe(false);
  });

  it('matchIndexDrawerFacet & countIndexDrawerFacets 覆盖业务/系统/别名/空索引五维度', () => {
    const indices = [
      { index: 'orders_2026', 'docs.count': '1200' },
      { index: 'empty_logs', 'docs.count': '0' },
      { index: '.kibana_8.15', 'docs.count': '54' },
    ];
    const aliasMap = new Map<string, string[]>([['orders_2026', ['orders_live']]]);
    const counts = countIndexDrawerFacets(indices, aliasMap);
    expect(counts).toEqual({ all: 3, biz: 2, sys: 1, aliased: 1, empty: 1 });
    expect(matchIndexDrawerFacet(indices[0], true, 'aliased')).toBe(true);
    expect(matchIndexDrawerFacet(indices[2], false, 'sys')).toBe(true);
    expect(matchIndexDrawerFacet(indices[1], false, 'empty')).toBe(true);
  });
});

describe('Wave 5 — 单源架构接线守门', () => {
  it('DataGrid + TableBarViewMenu 已接入 DBX 列筛行、值检视器、双行对比与 Bulk/SQL IN 复制', () => {
    const dg = read('components/DataGrid.vue');
    const vm = read('components/TableBarViewMenu.vue');
    expect(dg).toContain('matchInlineFilterExpr');
    expect(dg).toContain('dg-filter-row');
    expect(dg).toContain('dg-inspector');
    expect(dg).toContain('dg-diff-modal');
    expect(dg).toContain('dg-copy-bulk');
    expect(dg).toContain('formatSqlInList');
    expect(vm).toContain('inlineFilter');
    expect(vm).toContain('inspector');
  });

  it('QueryHubView + DslQueryView 已接入多草稿页签、一键 JSON 修复、Alt+1~6 与 MCP 互通', () => {
    const dq = read('views/DslQueryView.vue');
    const qh = read('views/QueryHubView.vue');
    expect(dq).toContain('data-test="dq-sheets"');
    expect(dq).toContain('data-test="dq-sheet-add"');
    expect(dq).toContain('data-test="dq-repair-json"');
    expect(dq).toContain('repairJson');
    expect(qh).toContain('data-test="qh-to-mcp"');
    expect(qh).toContain('onHubAltKey');
  });

  it('IndexHubView + MappingFieldTree 已接入文档分面、Lucene/JSON 修复、DSL 顾问、健康评分与分片倾斜洞察', () => {
    const ih = read('views/IndexHubView.vue');
    const mft = read('components/MappingFieldTree.vue');
    expect(ih).toContain('data-test="ih-doc-facets"');
    expect(ih).toContain('data-test="ih-lucene-fix"');
    expect(ih).toContain('data-test="ih-qry-repair"');
    expect(ih).toContain('data-test="ih-qry-advisor"');
    expect(ih).toContain('data-test="ih-shard-facets"');
    expect(ih).toContain('data-test="ih-shard-skew"');
    expect(ih).toContain('data-test="ih-drawer-facets"');
    expect(mft).toContain('data-test="mft-health"');
    expect(mft).toContain('mappingScore');
  });
});
