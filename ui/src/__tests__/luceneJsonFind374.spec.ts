/**
 * 三百七十四批：Lucene JSON 视图内查找——台账波次 E「304 Lucene JSON 视图查找」
 * 是路线图上最后一个未打勾项。表格视图查找走 QRT/HitNav；JSON 视图（逐 hit
 * JsonTree 嵌套展开）此前无任何查找手段，大结果集只能肉眼扫。
 * 实现：jsonKw 过滤式查找（_id 与 JSON.stringify(_source) 双匹配、大小写不敏感）
 * + 「命中/总数」计数 + 清除钮；kw 空回全量。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const v = readFileSync(join(__dirname, '../views/LuceneQueryView.vue'), 'utf-8');

describe('Lucene JSON 视图内查找（374 批，304 遗留收尾）', () => {
  it('jsonKw 过滤态 + _id/_source 双匹配（大小写不敏感）', () => {
    expect(v).toMatch(/const jsonKw = ref\(''\);/);
    expect(v).toMatch(/const kw = jsonKw\.value\.trim\(\)\.toLowerCase\(\);/);
    expect(v).toMatch(/String\(h\._id \?\? ''\)\.toLowerCase\(\)\.includes\(kw\)/);
    expect(v).toMatch(/JSON\.stringify\(h\._source \?\? \{\}\)\.toLowerCase\(\)\.includes\(kw\)/);
    expect(v).toMatch(/if \(!kw\) return hits\.value;/);
  });

  it('查找条 UI：SearchFilterBar 单源 + 命中计数 + 一键清空；JSON/Tree/卡片统一消费 jsonHits', () => {
    expect(v).toContain('v-if="viewMode !== \'table\' && hits.length"');
    expect(v).toContain('v-model="jsonKw"');
    expect(v).toContain('class="lc-json-find-bar"');
    expect(v).toContain(':matched="jsonHits.length"');
    expect(v).toContain(':total="hits.length"');
    expect(v).toContain(':hits="jsonHits"');
  });

  it('查找条仅非表格档渲染（表格视图查找归 DataGrid :searchable，不双份）', () => {
    expect(v).toContain(':searchable="viewMode === \'table\'"');
    expect(v).toContain('v-if="viewMode !== \'table\' && hits.length"');
  });
});
