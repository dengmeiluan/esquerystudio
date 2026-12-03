/**
 * 1375 视图菜单装得下（合并件收口后）。
 *
 * 实测（1440×900，视图 ⋯ 展开）曾出现菜单底沿超出视口；菜单壳收编
 * TableBarViewMenu（单件多态）后，实时高度由内核算、经 maxHeight prop 注入，
 * 滚动兜底与滚动链隔离住共享壳的全局样式（.rt-menu/.qrt-menu 同一条规则）。
 *
 * 锁：
 *  ① 高度按触发器到视口底实时算（不是固定值），菜单消费该值；
 *  ② 菜单自身可滚动（超长兜底，两内核同一条 CSS）；
 *  ③ 两内核同修（同一规则覆盖 .qrt-menu）；
 *  ④ 负控：换回固定 420px → ① 必须红。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const RT = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');
const SHELL = readFileSync(join(__dirname, '../components/TableShell.vue'), 'utf-8');

describe('1375 视图菜单装得下', () => {
  it('① 高度按触发器到视口底实时算（不是固定值）', () => {
    expect(RT, '必须有实时计算函数').toMatch(/function toggleViewMenu\(e: MouseEvent\)/);
    expect(RT, '必须用 innerHeight - 触发器底').toMatch(/window\.innerHeight - r\.bottom/);
    expect(RT, '菜单必须消费该值（注入共享壳 maxHeight prop）').toMatch(/:max-height="viewMenuMaxH"/);
    expect(RT, '打开按钮必须走该函数').toContain('@click.stop="toggleViewMenu($event)"');
  });

  it('② 菜单自身可滚动（超长兜底；两内核同一条共享 rule）', () => {
    const i = SHELL.indexOf('.rt-menu, .qrt-menu {');
    expect(i, '共享壳必须有 .rt-menu/.qrt-menu 规则').toBeGreaterThan(-1);
    const body = SHELL.slice(i, SHELL.indexOf('}', i));
    expect(body, '菜单必须可内部滚动').toContain('overflow-y: auto');
    expect(body, '菜单必须有高度上限').toMatch(/max-height:\s*min\(70dvh/);
    expect(body, '滚动链隔离').toContain('overscroll-behavior: contain');
  });

  it('③ 两内核同修（QRT 工具行菜单同一病，共享规则即同时覆盖）', () => {
    expect(SHELL).toContain('.rt-menu, .qrt-menu {');
    expect(SHELL).toContain('overscroll-behavior: contain');
  });

  it('④ 负控：换回固定 420px → ① 必须红', () => {
    const broken = RT.replace(
      'viewMenuMaxH.value = Math.max(160, Math.floor(window.innerHeight - r.bottom - 20));',
      'viewMenuMaxH.value = 420;',
    );
    expect(broken, '负控必须真的改掉').not.toBe(RT);
    expect(broken, '固定值必须判不合格').not.toMatch(/window\.innerHeight - r\.bottom/);
  });
});
