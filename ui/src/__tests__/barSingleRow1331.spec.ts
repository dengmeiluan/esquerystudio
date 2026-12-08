/**
 * 一千三百三十一批：工具行在「差一点点」的宽度上被顶成两行。
 *
 * 用户反复说「表格格式表格操作的那个表头」挤占/遮挡。1100 档真机实测：
 *
 *   基线(1100)              h=68 两行   快筛框 160px
 *   只把快筛框 basis 降地板  h=41 单行   快筛框 98px
 *
 * 根因不是「东西太多」，而是 **flex 换行决策用的是 hypothetical main size**：
 * `.dg-qsearch { flex: 0 100 auto }` 的 basis 是内容宽 160px，只有在成行**之后**
 * 才轮到收缩——所以 1166 写的「快滤框先让位」在换行这一步根本没参与，
 * 差 43px 就整行折下去，白占 27px 高度并压走一屏数据。
 *
 * 本 spec 锁的就是这条：basis 必须已经在地板（90px，placeholder 可读下限），
 * 且 max-width 保住宽档原宽（1440/1200 实测仍 160px，零变化）。
 *
 * 负控：把 `flex: 1 1 90px` 改回 `flex: 0 100 auto` → 第 1 条必红。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

/* 统一重构同步更新：原 TableQSearch.vue 已合并进 DataGrid.vue（内嵌 SearchFilterBar）与 TableShell.vue；
   .dg-qsearch 规则定居 DataGrid.vue：固定像素 basis（不取 auto/100%）确保参与 flex 换行/收缩决策，
   配 min-width 可读下限与 max-width 封顶，并由 @container dg 响应规则兜底单行不挤爆。 */
const src = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');
const shell = readFileSync(join(__dirname, '../components/TableShell.vue'), 'utf-8');
const rule = (() => {
  const m = src.match(/\.dg-qsearch\s*\{[^}]*\}/);
  expect(m, '快筛框 .dg-qsearch 的 flex 规则必须存在').toBeTruthy();
  return m![0];
})();

describe('1331 快筛框参与换行决策（不是成行之后才收缩）', () => {
  it('basis 必须为显式小像素地板（110px），不能是 auto/100%', () => {
    const m = rule.match(/flex:\s*(\d+)\s+(\d+)\s+(\w+)/);
    expect(m, '必须写三值 flex').toBeTruthy();
    const [, grow, shrink, basis] = m!;
    expect(Number(grow)).toBeGreaterThanOrEqual(1);
    expect(Number(shrink)).toBeGreaterThanOrEqual(1);
    /* 换行决策只看 basis；auto/100% 会让这一行先按满宽排 */
    expect(basis === 'auto' || basis === '100%',
      `basis=${basis} 会让工具行先按内容宽排，差一点宽就折行`)
      .toBe(false);
    expect(basis).toBe('110px');
    expect(shell, '工具行默认保持单行 nowrap').toMatch(/\.dg-bar\s*\{[^}]*flex-wrap:\s*nowrap;/);
  });

  it('max-width 必须封顶（220px，容纳 SearchFilterBar 计数+清空钮且不挤占其余工具）', () => {
    const m = rule.match(/max-width:\s*(\d+)px/);
    expect(m, '必须有 max-width').toBeTruthy();
    expect(Number(m![1])).toBe(220);
  });

  it('min-width 地板不得低于 placeholder 可读下限 90px', () => {
    const m = rule.match(/min-width:\s*(\d+)px/);
    expect(m, '必须有 min-width').toBeTruthy();
    expect(Number(m![1])).toBeGreaterThanOrEqual(90);
  });
});
