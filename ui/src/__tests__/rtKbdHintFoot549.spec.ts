/**
 * 五百四十九批：用户真机实报专修——行导航快捷键提示条挤出工具行。
 * 「点击的时候表格表头布局变形了」真凶=rt-kbd-hint（表格获焦即 inline 插入工具行，
 * 占布局把分页器/视图 seg 挤换行）。迁表底提示行（rt-stat-hint 同行，常驻不挤压工具行）；
 * v-if 形态与类名零触碰（rtRowNav 行为锁按类查询，位置迁移不破锁）。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const rt = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');

describe('rt-kbd-hint 迁表底提示行（549 批）', () => {
  it('快捷键提示不再在工具行（bar 区切片外）', () => {
    const barAt = rt.indexOf('<TableShell');
    const barEnd = rt.indexOf('</TableShell>');
    /* 600 批：单件 DataGrid，状态栏提示走 cx('qrt-kbd-hint mono')（doc 档输出 rt-kbd-hint）；
       悬浮 Tip 另名 kbd-float（绝对定位不占布局），不得与表底 hint 共类 */
    const hintAt = rt.indexOf("cx('qrt-kbd-hint mono')");
    expect(hintAt).toBeGreaterThan(-1);
    expect(hintAt, 'hint 在 TableShell bar 槽之外（表底行）').toBeGreaterThan(barEnd);
    const floatAt = rt.indexOf("cx('qrt-kbd-float mono')");
    const floatSpan = rt.slice(floatAt, rt.indexOf('</span>', floatAt));
    expect(floatSpan, '悬浮提示只露 kbd-float 一类（不与表底 hint 共类）').not.toContain('kbd-hint');
  });
  it('显示形态零变：获焦+有数据才显示（rtRowNav 行为锁兼容）；悬浮 Tip 与表底 hint 双档并存', () => {
    /* 1120 存量迁移后 v-if 挂 Tip、类名留在触发子 span（rtRowNav 按类查询的
       DOM 元素未变）；同标签正则随迁为 Tip 包裹形态 */
    expect(rt).toMatch(/<Tip v-if="tblFocus && renderRows\.length"[^>]*><span :class="cx\('qrt-kbd-float mono'\)">/);
    expect(rt).toContain('↑↓ Home/End · Ctrl+F');
    expect(rt).toContain('↑↓ 行 · Ctrl+F 查找 · Esc 退出');
  });
  it('表底行 flex 收缩契约：hint 不把底行撑换行（flex-shrink:0+可截断）；绝对定位只在悬浮档', () => {
    expect(rt.match(/\.rt-kbd-hint \{[^}]*\}/)?.[0]).toMatch(/flex-shrink: 0/);
    expect(rt.match(/\.rt-kbd-float \{/)?.[0], '悬浮档仍绝对定位').toBeTruthy();
    expect(rt.match(/\.rt-kbd-hint \{[^}]*\}/)?.[0], '表底档不得绝对定位').not.toContain('position: absolute');
  });
});
