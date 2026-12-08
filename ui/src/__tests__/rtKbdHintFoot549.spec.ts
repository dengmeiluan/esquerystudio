/**
 * 五百四十九批：用户真机实报专修——行导航快捷键提示条挤出工具行。
 * 「点击的时候表格表头布局变形了」真凶=dg-kbd-hint（表格获焦即 inline 插入工具行，
 * 占布局把分页器/视图 seg 挤换行）。迁表底提示行（dg-stat-hint 同行，常驻不挤压工具行）；
 * v-if 形态与类名零触碰（rtRowNav 行为锁按类查询，位置迁移不破锁）。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const rt = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');

describe('dg-kbd-hint 迁表底提示行（549 批）', () => {
  it('快捷键提示不再在工具行（bar 区切片外）', () => {
    const barEnd = rt.indexOf('</TableShell>');
    expect(barEnd).toBeGreaterThan(-1);
    /* 单引擎 DataGrid：状态栏提示走 .dg-kbd-hint mono；
       悬浮 Tip 另名 .dg-kbd-float（绝对定位不占布局），不得与表底 hint 共类 */
    const hintAt = rt.indexOf('class="dg-kbd-hint mono"');
    expect(hintAt).toBeGreaterThan(-1);
    expect(hintAt, 'hint 在 TableShell bar 槽之外（表底行）').toBeGreaterThan(barEnd);
    const floatAt = rt.indexOf('class="dg-kbd-float mono"');
    expect(floatAt).toBeGreaterThan(-1);
    const floatSpan = rt.slice(floatAt, rt.indexOf('</span>', floatAt));
    expect(floatSpan, '悬浮提示只露 kbd-float 一类（不与表底 hint 共类）').not.toContain('kbd-hint');
  });
  it('显示形态零变：获焦+有数据才显示（rtRowNav 行为锁兼容）；悬浮 Tip 与表底 hint 双档并存', () => {
    expect(rt).toMatch(/<Tip\s+v-if="!compactMode && tblFocus && renderRows\.length"[\s\S]*?<span class="dg-kbd-float mono">/);
    expect(rt).toContain('↑↓ Home/End · Ctrl+F');
    expect(rt).toContain('↑↓ 行 · Ctrl+F 查找 · Esc 退出');
  });
  it('表底行 flex 收缩契约：hint 不把底行撑换行（flex-shrink:0+可截断）；绝对定位只在悬浮档', () => {
    const hintRule = rt.match(/(?:^|\n)\.dg-kbd-hint\s*\{[^}]*\}/)?.[0] ?? '';
    const floatRule = rt.match(/(?:^|\n)\.dg-kbd-float\s*\{[^}]*\}/)?.[0] ?? '';
    expect(hintRule).toMatch(/flex-shrink:\s*0/);
    expect(floatRule, '悬浮档仍绝对定位').toMatch(/position:\s*absolute/);
    expect(hintRule, '表底档不得绝对定位').not.toContain('position: absolute');
  });
});
