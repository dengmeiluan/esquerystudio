/**
 * 1189：窄列表头悬停时 ⇅ 提示不得压在列名文字上。
 *
 * 单引擎重构后，doc / matrix 统一采用 .dg-tbl th.has-tools 单一表头几何方案：
 *  ① th.has-tools 强制 min-width: 96px，防止自动列宽被压扁到无法共存图标的 60px 区间；
 *  ② .dg-tbl th.has-tools .dg-th-name 固定预留 padding-right: 35px 完整沟槽（≥ ⇅ right:25px + 10px），
 *     且 .dg-th-name 受 display:block / max-width:100% / overflow:hidden / text-overflow:ellipsis 约束，
 *     列名文字永远进不去 ⇅ 与漏斗图标区；
 *  ③ 排序指示 .dg-sort-i 静息 opacity:0，悬停/聚焦 .55，已排序态（th.on）恒定 opacity:1 常驻可见；
 *  ④ 保留 aria-sort 与列头 tooltip 两条非遮挡排序表达。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const dg = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');

describe('1189 窄列表头不遮列名', () => {
  const thTools = dg.match(/\.dg-tbl th\.has-tools\s*\{[^}]*\}/)?.[0] ?? '';
  const nameGutter = dg.match(/\.dg-tbl th\.has-tools \.dg-th-name\s*\{[^}]*\}/)?.[0] ?? '';

  it('带工具列头 min-width ≥ 96px，且固定预留 ≥35px 图标沟槽防遮挡', () => {
    expect(thTools, '.dg-tbl th.has-tools 规则必须存在').toBeTruthy();
    const minW = Number((thTools.match(/min-width:\s*(\d+)px/) ?? [])[1] ?? 0);
    expect(minW, '列头最小宽必须 ≥ 96px').toBeGreaterThanOrEqual(96);

    expect(nameGutter, '.dg-tbl th.has-tools .dg-th-name 规则必须存在').toBeTruthy();
    const pad = Number((nameGutter.match(/padding-right:\s*(\d+)px/) ?? [])[1] ?? 0);
    const sortRight = Number((dg.match(/\.dg-sort-i\s*\{[^}]*right:\s*(\d+)px/) ?? [])[1] ?? 0);
    expect(pad, `列名右内衬 ${pad}px 必须 ≥ ⇅ 全占位 ${sortRight + 10}px`).toBeGreaterThanOrEqual(sortRight + 10);
  });

  it('列名盒子受 max-width: 100% + ellipsis 截断约束，不越界覆盖图标', () => {
    const nameBlk = dg.match(/\.dg-th-name\s*\{[^}]*\}/)?.[0] ?? '';
    expect(nameBlk).toContain('display: block');
    expect(nameBlk).toContain('max-width: 100%');
    expect(nameBlk).toContain('overflow: hidden');
    expect(nameBlk).toContain('text-overflow: ellipsis');
    expect(nameBlk).toContain('white-space: nowrap');
  });

  it('⇅ 静息零噪音、悬停/聚焦浮出，已排序箭头（th.on）恒常驻显形', () => {
    expect(dg).toMatch(/\.dg-sort-i\s*\{[^}]*opacity:\s*0;/);
    expect(dg).toMatch(/\.dg-tbl th:hover \.dg-sort-i,\s*\.dg-tbl th:focus-visible \.dg-sort-i\s*\{\s*opacity:\s*\.55;\s*\}/);
    expect(dg).toMatch(/\.dg-tbl th\.on \.dg-sort-i\s*\{\s*opacity:\s*1;\s*\}/);
    expect(dg).toContain(':aria-sort="ariaSortOf(c)"');
    expect(dg).toContain('v-tip="colToolsOn ? thTitle(c) : undefined"');
  });

  it('负控：把 min-width 或 padding-right 删掉 → 判据必须转红', () => {
    const brokenMin = thTools.replace(/min-width:\s*\d+px;?/, '');
    expect(brokenMin).not.toBe(thTools);
    expect(Number((brokenMin.match(/min-width:\s*(\d+)px/) ?? [])[1] ?? 0)).toBeLessThan(96);

    const brokenPad = nameGutter.replace(/padding-right:\s*\d+px;?/, 'padding-right: 14px;');
    expect(brokenPad).not.toBe(nameGutter);
    expect(Number((brokenPad.match(/padding-right:\s*(\d+)px/) ?? [])[1] ?? 0)).toBeLessThan(35);
  });
});
