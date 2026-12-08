import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describeEsVersionCaps, analyzeCrossVersionMigration } from '../utils/esMigrationAdvisor';
import { analyzeLuceneQuery, repairLuceneQuery } from '../utils/luceneAdvisor';

describe('Wave 3 Step 4：跨版本迁移顾问、Lucene 智能体检修复与全站分面筛选', () => {
  it('describeEsVersionCaps 准确描述 ES 6.8 / 7.17 / 8.13 / 9.0 能力摘要', () => {
    expect(describeEsVersionCaps('')).toContain('待探测');
    const v68 = describeEsVersionCaps('6.8.23');
    expect(v68).toContain('6.x 兼容模式');
    expect(v68).toContain('_type');
    const v813 = describeEsVersionCaps('8.13.0');
    expect(v813).toContain('ES|QL');
    expect(v813).toContain('RRF');
    expect(v813).toContain('kNN');
    const v90 = describeEsVersionCaps('9.0.0');
    expect(v90).toContain('ES|QL');
  });

  it('analyzeCrossVersionMigration 准确识别 6→8 升级、8→9 现代升级与跨版本降级风险', () => {
    const up68 = analyzeCrossVersionMigration('6.8.23', '8.13.0');
    expect(up68.some(a => a.id === 'v6-to-v7-types')).toBe(true);
    expect(up68.some(a => a.id === 'v7-to-v8-breaking')).toBe(true);

    const up89 = analyzeCrossVersionMigration('8.13.0', '9.0.1');
    expect(up89.some(a => a.id === 'v8-to-v9-modern')).toBe(true);

    const down = analyzeCrossVersionMigration('8.13.0', '7.17.10');
    expect(down.some(a => a.id === 'downgrade-reindex' && a.severity === 'err')).toBe(true);

    expect(analyzeCrossVersionMigration('8.13.0', '8.13.0')).toEqual([]);
  });

  it('analyzeLuceneQuery 与 repairLuceneQuery 精准诊断并一键修复全角符号、小写布尔词、未闭合引号与括号', () => {
    const raw = 'status：“ACTIVE” and (region：北京 or title:"a and b"';
    const findings = analyzeLuceneQuery(raw);
    expect(findings.some(f => f.id === 'fullwidth-punct')).toBe(true);
    expect(findings.some(f => f.id === 'lowercase-bool')).toBe(true);
    expect(findings.some(f => f.id === 'unbalanced-paren' && f.severity === 'err')).toBe(true);

    const repaired = repairLuceneQuery(raw);
    expect(repaired.fixes.length).toBeGreaterThanOrEqual(3);
    expect(repaired.text).toBe('status:"ACTIVE" AND (region:北京 OR title:"a and b")');
    /* 引号内的 "a and b" 必须保持原样不被误改 */
    expect(repaired.text).toContain('"a and b"');
    expect(analyzeLuceneQuery(repaired.text)).toEqual([]);

    /* 前置通配符触发性能警告但不可自动改写 */
    const wild = analyzeLuceneQuery('name:*engine');
    expect(wild.some(f => f.id === 'leading-wildcard' && !f.fixable)).toBe(true);
  });

  it('视图接线校验：ClusterSwitcher / XmigrateView / LuceneQueryView / TemplatesView / IlmView 全部接入单源能力', () => {
    const read = (p: string) => readFileSync(join(__dirname, '..', p), 'utf8');
    expect(read('components/ClusterSwitcher.vue')).toContain('describeEsVersionCaps');
    expect(read('views/XmigrateView.vue')).toContain('analyzeCrossVersionMigration');
    expect(read('views/XmigrateView.vue')).toContain('openXmigrateInMcp');
    expect(read('views/LuceneQueryView.vue')).toContain('repairLuceneQuery');
    expect(read('views/LuceneQueryView.vue')).toContain('openLuceneInMcp');
    expect(read('views/TemplatesView.vue')).toContain('facet-bar tv2-facets');
    expect(read('views/IlmView.vue')).toContain('facet-bar ilm-facets');
  });
});
