/**
 * 二百九十五批：表格基础样式守卫——行高三档 padding/斑马纹/冻结 sticky 口径两表一致锁定。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const read = (p: string) => readFileSync(join(__dirname, p), 'utf-8');
const rt = read('../components/DataGrid.vue');
const qrt = read('../components/DataGrid.vue');

describe('表格基础样式守卫（295 批）', () => {
  it('宽松档 12px（--sp-3）与紧凑档 2px（--sp-0）单引擎统一基线不漂移', () => {
    expect(rt).toMatch(/\.dg-tbl\.cozy th,\s*\.dg-tbl\.cozy td\s*\{\s*padding-top:\s*var\(--sp-3\);\s*padding-bottom:\s*var\(--sp-3\);\s*\}/);
    expect(qrt).toMatch(/\.dg-tbl\.dense th,\s*\.dg-tbl\.dense td\s*\{\s*padding-top:\s*var\(--sp-0\);\s*padding-bottom:\s*var\(--sp-0\);\s*\}/);
  });
  it('斑马纹+紧凑关条纹单引擎统一固化（264 批收敛）', () => {
    expect(rt).toMatch(/\.dg-tbl\.zebra tbody tr:nth-child\(even\)\s*\{\s*background:\s*linear-gradient\(var\(--tbl-zebra\), var\(--tbl-zebra\)\), var\(--bg1\);\s*\}/);
    expect(rt).toMatch(/\.dg-tbl\.dense tbody tr:nth-child\(even\)\s*\{\s*background:\s*var\(--bg1\);\s*\}/);
    expect(qrt).toMatch(/\.dg-compact \.dg-tbl\.dense tbody tr:nth-child\(even\)\s*\{\s*background:\s*transparent;\s*\}/);
  });
  it('sticky 标识列 min-width 铁律不回潮（150 批）——勾选列 46px / 序号列 52px + 冻结态同锁', () => {
    expect(qrt).toMatch(/\.dg-tbl th\.dg-chk,\s*\.dg-tbl td\.dg-chk\s*\{\s*box-sizing:\s*border-box;\s*position:\s*sticky;\s*left:\s*0;\s*width:\s*46px;\s*min-width:\s*46px;/);
    expect(qrt).toMatch(/\.dg-tbl th\.dg-idx,\s*\.dg-tbl td\.dg-idx\s*\{\s*box-sizing:\s*border-box;\s*position:\s*sticky;\s*left:\s*0;\s*width:\s*52px;\s*min-width:\s*52px;/);
    expect(rt).toContain('.dg-tbl tbody tr.sel td.dg-col-frozen');
  });
});
