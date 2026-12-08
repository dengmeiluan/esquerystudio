/**
 * 1185：表格状态栏交互段/操作标签在窄宽度不得逐字折行。
 *
 * 实测现场（1024 宽索引工作区）：状态栏是 flex，操作段/按钮文字在中文环境下
 * 若未设 nowrap + 禁止收缩，会被相邻提示文本挤成两行导致状态栏高度跳变。
 * 交互段/操作按钮是可操作项、提示文本是可省略说明，让位优先级应反过来。
 * （原状态栏 .rt-transpose 转置勾选已收编进 TableBarViewMenu；统一单引擎下
 *  状态栏操作簇由 .dg-stat-seg / .dg-stat-x / .dg-kbd-hint 承载，提示文本由 .dg-stat-hint 承载。）
 *
 * 锁：① 状态栏交互段 nowrap 且操作钮不参与收缩（flex: none）；
 *     ② 提示文本是可让位方（min-width: 0 + 溢出省略号）；
 *     ③ 负控：从交互段删掉 nowrap → 源码锁转红。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const src = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');

describe('1185 状态栏标签不折行', () => {
  it('.dg-stat-seg 交互段 nowrap 且操作钮 .dg-stat-x 不收缩', () => {
    const seg = src.match(/\.dg-stat-seg\s*\{[^}]*\}/);
    expect(seg, '.dg-stat-seg 规则必须存在').toBeTruthy();
    expect(seg![0]).toContain('white-space: nowrap');

    const btn = src.match(/^\.dg-stat-x\s*\{[^}]*\}/m);
    expect(btn, '.dg-stat-x 规则必须存在').toBeTruthy();
    expect(btn![0]).toContain('flex: none');

    const kbd = src.match(/^\.dg-kbd-hint\s*\{[^}]*\}/m);
    expect(kbd, '.dg-kbd-hint 规则必须存在').toBeTruthy();
    expect(kbd![0]).toContain('flex-shrink: 0');
  });

  it('提示文本是可让位方（min-width: 0 + 收缩 + 省略号）', () => {
    const hint = src.match(/^\.dg-stat-hint\s*\{[^}]*\}/m);
    expect(hint, '.dg-stat-hint 规则必须存在').toBeTruthy();
    expect(hint![0]).toContain('min-width: 0');
    expect(hint![0]).toContain('overflow: hidden');
    expect(hint![0]).toContain('text-overflow: ellipsis');
    expect(hint![0]).toContain('white-space: nowrap');
  });

  it('负控：删掉 .dg-stat-seg 的 nowrap → 判据转红，且不许出现 white-space: normal', () => {
    const seg = src.match(/\.dg-stat-seg\s*\{[^}]*\}/)![0];
    expect(seg).not.toMatch(/white-space:\s*normal/);
    const broken = seg.replace(/white-space:\s*nowrap;?/, '');
    expect(broken).not.toBe(seg);
    expect(broken).not.toContain('white-space: nowrap');
  });
});
