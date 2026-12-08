/**
 * 1375 视图菜单装得下（单引擎 + NPopover raw 传送浮层收口后）。
 *
 * 实测（1440×900，视图 ⋯ 展开）曾因绝对定位在工具行内部而底沿超出视口或被裁切；
 * 统一重构后 TableBarViewMenu 与导出菜单全部升级为 `<n-popover raw>` 传送至 body
 * （由弹出层引擎自动随视口上下翻转碰撞避让），且 `.dg-menu` 共享样式自带视口比例上限
 * `max-height: min(70dvh, 420px)` + 内部滚动 + 滚动链隔离。
 *
 * 锁：
 *  ① TableBarViewMenu 采用 `<n-popover ... raw>` 传送浮层（不困在滚动容器内，视口底沿自动翻转）；
 *  ② 共享壳 `.dg-menu` 使用视口相对高度上限 `min(70dvh, ...)` + `overflow-y: auto` + `overscroll-behavior: contain`；
 *  ③ DataGrid 导出菜单与视图菜单共用同一 `.dg-menu` + `<n-popover raw>` 范式；
 *  ④ 负控：把 `min(70dvh, 420px)` 换回固定 `420px` → ② 的视口相对上限判据必红。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const DG = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');
const VIEW_MENU = readFileSync(join(__dirname, '../components/TableBarViewMenu.vue'), 'utf-8');
const SHELL = readFileSync(join(__dirname, '../components/TableShell.vue'), 'utf-8');

describe('1375 视图菜单装得下', () => {
  it('① TableBarViewMenu 采用 NPopover raw 传送到 body（自动视口碰撞翻转，绝不被容器裁切）', () => {
    expect(VIEW_MENU, '必须使用 n-popover raw 传送浮层').toMatch(/<n-popover[\s\S]*?placement="bottom-end"[\s\S]*?raw[\s\S]*?:show="open"/);
    expect(VIEW_MENU, '菜单本体挂统一 .dg-menu 类').toMatch(/class="dg-menu"/);
    expect(DG, 'DataGrid 工具行直连 TableBarViewMenu').toContain('<TableBarViewMenu');
  });

  it('② 菜单自身按视口比例限高且可内部滚动（共享壳单一 .dg-menu 规则）', () => {
    const m = SHELL.match(/\.dg-menu\s*\{[^}]*\}/);
    expect(m, '共享壳必须有 .dg-menu 规则').toBeTruthy();
    const body = m![0];
    expect(body, '菜单必须可内部滚动').toContain('overflow-y: auto');
    expect(body, '菜单必须用视口相对 dvh 上限（非死像素）').toMatch(/max-height:\s*min\(70dvh/);
    expect(body, '滚动链隔离').toContain('overscroll-behavior: contain');
  });

  it('③ 导出与视图菜单共用同一套 NPopover raw + .dg-menu 规则', () => {
    expect(DG, '导出菜单同用 n-popover raw').toMatch(/<n-popover[\s\S]*?raw[\s\S]*?:show="expMenuOpen"/);
    expect(DG, '导出菜单同挂 .dg-menu').toContain('class="dg-menu" role="menu" aria-label="导出当前视图"');
  });

  it('④ 负控：把 max-height 换回固定 420px → 视口比例上限判据必须红', () => {
    const broken = SHELL.replace(/max-height:\s*min\(70dvh,\s*420px\);/, 'max-height: 420px;');
    expect(broken, '负控必须真的改掉').not.toBe(SHELL);
    const body = broken.match(/\.dg-menu\s*\{[^}]*\}/)![0];
    expect(body, '固定 420px 必须判不合格').not.toMatch(/max-height:\s*min\(70dvh/);
  });
});
