import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { analyzeBulkNdjson, ndjsonLint, repairBulkNdjson } from '../utils/bulkNdjson';

const read = (rel: string) => readFileSync(join(__dirname, '..', rel), 'utf-8');

describe('Wave 4：单源 NDJSON 智能修复引擎 (bulkNdjson.ts)', () => {
  it('把粘贴的多行美化 JSON + 注释 + 尾逗号自动拍平为合法单行 NDJSON 并补末尾换行', () => {
    const messy = `
      // 索引一条研报
      {
        "index": {
          "_index": "research_report",
          "_id": "1",
        }
      }
      /* 文档体 */
      {
        "title": "AI Infra",
        "score": 99.5,
      }
      { "delete": { "_index": "research_report", "_id": "2" } }
    `;
    const advice = analyzeBulkNdjson(messy, 8);
    expect(advice.fixable).toBe(true);
    expect(advice.repairSummary).toContain('移除注释或尾逗号');
    expect(advice.repairSummary).toContain('多行美化 JSON 拍平为单行 NDJSON');

    const repaired = repairBulkNdjson(messy, { stripType: true });
    expect(repaired.valid).toBe(true);
    expect(repaired.opCount).toBe(2);
    expect(repaired.text.endsWith('\n')).toBe(true);
    expect(repaired.text.trim().split('\n')).toHaveLength(3);
    expect(ndjsonLint(repaired.text)?.level).toBe('ok');
  });

  it('自动解包粘贴的 JSON 数组并支持 ES 7+/8+/9+ 移除已废弃 _type', () => {
    const arrInput = JSON.stringify([
      { index: { _index: 'logs', _type: '_doc', _id: '10' } },
      { msg: 'hello' },
    ], null, 2);

    const advice = analyzeBulkNdjson(arrInput, 8);
    expect(advice.fixable).toBe(true);
    expect(advice.warnings.some(w => w.includes('_type'))).toBe(true);

    const repaired = repairBulkNdjson(arrInput, { stripType: true });
    expect(repaired.valid).toBe(true);
    expect(repaired.text).not.toContain('"_type"');
    expect(repaired.fixes.some(f => f.includes('展开 JSON 数组'))).toBe(true);
    expect(repaired.fixes.some(f => f.includes('_type'))).toBe(true);
  });

  it('ES 6.x 保留 _type 而不误报移除告警，损坏括号安全回退原文不抛异常', () => {
    const es6 = '{"index":{"_index":"legacy","_type":"doc","_id":"1"}}\n{"a":1}\n';
    const advice6 = analyzeBulkNdjson(es6, 6);
    expect(advice6.warnings).toHaveLength(0);
    expect(advice6.fixable).toBe(false);

    const broken = '{"index": { unclosed';
    const rep = repairBulkNdjson(broken);
    expect(rep.valid).toBe(false);
    expect(rep.text).toBe(broken);
  });
});

describe('Wave 4：风暴审计 3.0 / 实时大屏 Top 映射 / 红圈与治理工作台统一闭环', () => {
  it('McpPanel 跨源审计水合按位置参数调用 opsAudit/opsAuditMine，避免对象误传 username', () => {
    const src = read('components/McpPanel.vue');
    expect(src).toContain('api.auth.opsAudit(undefined, undefined, 100, 0)');
    expect(src).toContain('api.auth.opsAuditMine(undefined, 100, 0)');
    expect(src).not.toContain('await fn({ size: 60 }');
  });

  it('SecurityView 深度链接支持 q/source/onlyFail/onlyRisk/onlySlow 多维参数同步', () => {
    const src = read('views/SecurityView.vue');
    expect(src).toContain("route?.query?.source");
    expect(src).toContain("route?.query?.onlyFail");
    expect(src).toContain("route?.query?.onlyRisk");
    expect(src).toContain("route?.query?.onlySlow");
  });

  it('LiveDashboardView topRowMetricVal 正确映射 idxRate / latencyMs / qps 避免曲线当前值归零', () => {
    const src = read('views/LiveDashboardView.vue');
    expect(src).toContain('function topRowMetricVal(t: any, metric:');
    expect(src).toContain('t?.idxRate ?? t?.idx');
    expect(src).toContain('t?.latencyMs ?? t?.lat');
  });

  it('BulkEditorView 接入一键修复 NDJSON 与 MCP 桥接；LuceneQueryView 零 @change 弃用告警', () => {
    const bulk = read('views/BulkEditorView.vue');
    expect(bulk).toContain('data-test="be-repair-btn"');
    expect(bulk).toContain('data-test="be-to-mcp"');
    expect(bulk).toContain("openInMcpWorkbench(router, 'es_documents', 'bulk'");

    const lucene = read('views/LuceneQueryView.vue');
    expect(lucene).toContain('@update:value="onSizeChange"');
    expect(lucene).not.toContain('@change="onSizeChange"');
  });

  it('红圈与治理工作台统一具备 .facet-bar 快速筛选、MCP 互通与 DataGrid #batch-actions 批量底座', () => {
    const hr = read('views/HealthReportView.vue');
    expect(hr).toContain('data-test="hr-facets"');
    expect(hr).toContain('data-test="hr-to-mcp"');

    const ar = read('views/AdhocRebuildView.vue');
    expect(ar).toContain('data-test="ar-to-mcp"');
    expect(ar).toContain("es_adhoc_rebuild");

    const st = read('views/SearchTemplatesView.vue');
    expect(st).toContain('data-test="st-facets"');
    expect(st).toContain('data-test="st-to-mcp"');

    const pl = read('views/PainlessLabView.vue');
    expect(pl).toContain('data-test="pl-facets"');
    expect(pl).toContain('data-test="pl-to-mcp"');

    const pg = read('views/PluginsView.vue');
    expect(pg).toContain('data-test="pl-mx-facets"');
    expect(pg).toContain('data-test="pl-to-mcp"');

    const slm = read('views/SlmView.vue');
    expect(slm).toContain('data-test="slm-facets"');
    expect(slm).toContain('data-test="slm-to-mcp"');

    const wt = read('views/WatcherView.vue');
    expect(wt).toContain('data-test="wt-facets"');
    expect(wt).toContain('data-test="wt-to-mcp"');

    const bw = read('views/BrowserView.vue');
    expect(bw).toContain("openInMcpWorkbench(router, 'es_search', 'search'");
    expect(bw).toContain('<template #batch-actions="{ selected, clear }">');
    expect(bw).toContain('data-test="bw-batch-copy"');
    expect(bw).toContain('data-test="bw-batch-mcp"');
    expect(bw).toContain('data-test="bw-batch-fm"');
    expect(bw).toContain('data-test="bw-batch-del"');
  });
});
