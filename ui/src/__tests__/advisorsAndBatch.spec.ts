import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { analyzeDslPerformance, applyDslAdviceFix } from '../utils/dslAdvisor';
import { analyzeMappingHealth } from '../utils/mappingAdvisor';
import { computeEsCaps } from '../utils/version';

describe('Step 11：DSL/Mapping 智能顾问 + 拓扑快筛 + 云监控诊断桥 + 索引批量管控', () => {
  it('dslAdvisor 识别深分页/大 size/前导通配/全量脚本/未设 size:0/ES 版本兼容并支持一键优化', () => {
    const caps79 = computeEsCaps('7.9.0');
    const deepDsl = JSON.stringify({
      from: 10000,
      size: 500,
      query: { wildcard: { title: '*error*' } },
      knn: { field: 'emb', query_vector: [0.1], k: 5 },
    });
    const advices = analyzeDslPerformance(deepDsl, caps79);
    expect(advices.some(a => a.id === 'deep-window')).toBe(true);
    expect(advices.some(a => a.id === 'leading-wildcard')).toBe(true);
    expect(advices.some(a => a.id.startsWith('ver-') && /kNN/i.test(a.suggestion))).toBe(true);

    const fixedWin = applyDslAdviceFix(deepDsl, 'clamp-window')!;
    const parsedWin = JSON.parse(fixedWin);
    expect(parsedWin.from).toBe(0);
    expect(parsedWin.size).toBe(200);

    const aggDsl = JSON.stringify({ aggs: { by_st: { terms: { field: 'status' } } } });
    const aggAdvices = analyzeDslPerformance(aggDsl, computeEsCaps('8.14.0'));
    expect(aggAdvices.some(a => a.id === 'aggs-without-size-zero')).toBe(true);
    expect(JSON.parse(applyDslAdviceFix(aggDsl, 'add-size-zero')!).size).toBe(0);
  });

  it('mappingAdvisor 识别 ES6 废弃语法、多层 nested、缺 ignore_above、缺 .keyword 及向量版本/维度提醒', () => {
    const props = {
      legacy_f: { type: 'string', index: 'not_analyzed' },
      outer: { type: 'nested', properties: { inner: { type: 'nested', properties: { v: { type: 'keyword' } } } } },
      kw1: { type: 'keyword' },
      kw2: { type: 'keyword' },
      t1: { type: 'text' },
      t2: { type: 'text' },
      t3: { type: 'text' },
      emb: { type: 'dense_vector', dims: 4096 },
    };
    const res = analyzeMappingHealth(props, computeEsCaps('7.17.0'));
    expect(res.some(a => a.id === 'legacy-es6')).toBe(true);
    expect(res.some(a => a.id === 'deep-nested')).toBe(true);
    expect(res.some(a => a.id === 'kw-no-ignore')).toBe(true);
    expect(res.some(a => a.id === 'text-no-kw')).toBe(true);
    expect(res.some(a => a.id === 'vector-check')).toBe(true);
  });

  it('视图接线完整：Topology 快筛 / CloudMonitor MCP 桥与告警快筛 / IndexHub 批量管控 / MappingFieldTree 体检', () => {
    const read = (rel: string) => readFileSync(resolve(__dirname, '..', rel), 'utf8');
    expect(read('views/TopologyView.vue')).toContain('facet-bar tp-facets');
    expect(read('views/TopologyView.vue')).toContain('shardFacet');
    expect(read('components/CloudMonitorPanel.vue')).toContain('openCloudInMcp');
    expect(read('components/CloudMonitorPanel.vue')).toContain('alarmLevelFilter');
    expect(read('views/IndexHubView.vue')).toContain('ih-batch-bar');
    expect(read('views/IndexHubView.vue')).toContain('runBatchIndexOp');
    expect(read('components/MappingFieldTree.vue')).toContain('analyzeMappingHealth');
    expect(read('views/DslQueryView.vue')).toContain('analyzeDslPerformance');
  });
});
