/**
 * 三百零二批：Lucene 通道翻页与全站统一——自制「上页/下页」按钮退役换共享 Pagination
 * （页码跳页+页大小下拉），页大小迁移共享键 es_pager_size（回落旧 lucene.size）。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const v = readFileSync(join(__dirname, '../views/LuceneQueryView.vue'), 'utf-8');

describe('Lucene 共享分页（302 批）', () => {
  it('DataGrid 统一内建分页接线+旧按钮退役（四视图统一工具行翻页）', () => {
    expect(v).toMatch(/:page="page" :page-size="size" :pager-disabled="busy" @update:page="goPage" @update:page-size="setSize" :pager-in-head="true"/);
    expect(v).not.toMatch(/> 上页</);
    expect(v).not.toMatch(/> 下页</);
    expect(v).not.toMatch(/function prev\(\)/);
    expect(v).not.toMatch(/function next\(\)/);
  });
  it('页大小共享键迁移+goPage 真分页', () => {
    expect(v).toMatch(/es_pager_size/);
    expect(v).toMatch(/from\.value = \(p - 1\) \* size\.value/);
    expect(v).toMatch(/const totalPages = computed\(\(\) => Math\.max\(1, Math\.ceil\(total\.value \/ Math\.max\(1, size\.value\)\)\)\)/);
  });
});
