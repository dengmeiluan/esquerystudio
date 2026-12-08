/**
 * 一千三百六十五批：DSL/索引工作台结果表的三个实测缺陷（1440 宽真机取证）。
 *
 * ① 操作列无宽度约束 → 吃走 500px，里面按钮只占 120px，380px 空转；
 *    数据列 title/status 被压到 287px。这正是用户说的「表格被挤窄」。
 *    修法：`.dg-act{width:1px}`（table-layout:auto 下按 max-content 分配），
 *    实测 → 操作列 110px，数据列 482px。
 *
 * ② 悬浮复制钮 `left:calc(100% + 3px)` 绝对定位到单元格**之外**（实测 1408 vs 格右 1405），
 *    常驻 33px 隐藏横向溢出，且与「更多 ⋯」钮重叠（1372–1402 vs 1365–1395）；
 *    它和菜单里的「复制行 JSON」是同一动作，违反「同一动作不重复」。→ RT 退役该钮。
 *
 * ③ 状态栏是 `margin-top:8px` 的**独立圆角卡**，与表体之间一道缝、下面再一截空白，
 *    用户圈着这一整行问「怎么变成双重表格」。→ 并成表卡页脚（margin-top:-1px 压掉双线，
 *    只留底部圆角），并把 `.dg-wrap-shell` 回到 `flex:1 1 auto` 吃掉 .rt 的剩余高度
 *    （此前 383px 容器里只有 240px 被子元素占用，96px 完全空着）。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const RT = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');

function ruleBody(sel: string): string {
  const esc = sel.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  const m = RT.match(new RegExp(`(?:^|\\n)${esc}\\s*\\{[^}]*\\}`));
  expect(m, `必须有独立规则 ${sel}`).toBeTruthy();
  return m![0];
}

describe('1365 结果表：操作列不吃白食 / 状态栏是页脚 / 表区撑满', () => {
  it('① 操作列按内容宽分配（width:1px），多余宽度回流给数据列', () => {
    const body = ruleBody('.dg-act');
    expect(body, '操作列必须锁 max-content 分配').toContain('width: 1px');
    expect(body, '不许再把 nowrap 丢掉（横排是 1250 行高的前提）').toContain('white-space: nowrap');
  });

  it('① 负控：去掉 width:1px → 判据必须红', () => {
    const actRule = ruleBody('.dg-act');
    const broken = actRule.replace(/\s*width:\s*1px;/, '');
    expect(broken, '负控必须真的改掉规则').not.toBe(actRule);
    expect(broken, '无宽度约束必须判不合格').not.toContain('width: 1px');
  });

  it('② RT（doc 档）不再有行内悬浮复制钮（与菜单项重复，且不进 .dg-act）', () => {
    expect(RT, '模板里悬浮复制钮必须显式 !docMode 门控').toMatch(
      /v-if="!compactMode && !docMode && ci === row\.length - 1 && !lastColHasCellSlot"[\s\S]{0,160}class="dg-row-copy"/,
    );
    const actTd = RT.match(/<td v-if="docMode" class="dg-act">[\s\S]*?<\/td>/)?.[0] ?? '';
    expect(actTd.length, '必须找到 doc 档操作列').toBeGreaterThan(0);
    expect(actTd, 'doc 档操作列内不许再有 dg-row-copy').not.toContain('dg-row-copy');
    /* 入口不能一起消失：菜单里必须仍在 */
    expect(RT, '复制行 JSON 必须在行菜单里').toContain("{ key: 'act-copy', label: '复制行 JSON'");
  });

  it('③ 状态栏是表卡页脚：与表体共边（border-top:0 消双线）+ 无外边距间隙 + 只留底部圆角', () => {
    const body = ruleBody('.dg-status');
    expect(body, '必须消掉与表体之间的双线').toContain('border-top: 0');
    expect(body, '不许再有独立卡的 margin-top 间隙').not.toMatch(/margin-top:\s*(?!0\b)/);
    expect(body, '必须是卡尾圆角（不是四角独立的卡）').toContain('border-radius: 0 0 var(--r-m) var(--r-m)');
  });

  it('③ 负控：状态栏回退成独立卡（margin-top 档位间距 + 四角圆角）→ 判据必须红', () => {
    const statusRule = ruleBody('.dg-status');
    const broken = statusRule
      .replace(/border-top:\s*0;/, 'margin-top: var(--sp-2);')
      .replace(/border-radius:\s*0 0 var\(--r-m\) var\(--r-m\);/, 'border-radius: var(--r-m);');
    expect(broken, '负控必须真的改掉规则').not.toBe(statusRule);
    expect(broken, '独立卡形态必须判不合格').not.toContain('border-top: 0');
    expect(broken, '独立卡形态含非零 margin-top').toMatch(/margin-top:\s*var\(--sp-2\)/);
  });

  it('③ 有页脚时表体自身不再做圆底（圆角交给页脚那张卡）', () => {
    expect(RT, '表体按 showStatusBar || pagerBottomOn 挂 has-foot').toContain("'has-foot': showStatusBar || pagerBottomOn");
    const footRule = ruleBody('.dg-wrap.has-foot');
    expect(footRule, 'table 壳有页脚时不许抢左下圆角').toContain('border-bottom-left-radius: 0');
    expect(footRule, 'table 壳有页脚时不许抢右下圆角').toContain('border-bottom-right-radius: 0');
  });

  it('③ 表区撑满结果区（doc / fill 档不再留无子元素占用的空洞）', () => {
    const shellFlex = RT.match(/\.dg\.dg-doc > \.dg-wrap-shell,\s*\.dg\.dg-fill > \.dg-wrap-shell\s*\{[^}]*\}/)?.[0] ?? '';
    expect(shellFlex, 'doc/fill 档 .dg-wrap-shell 必须 flex: 1 1 auto').toMatch(/flex:\s*1 1 auto/);
  });

  it('③ 撑满不等于撑破：表区仍是可收缩的滚动容器（页面不高时由 .dg-wrap 内滚，不把页脚推出视口）', () => {
    const shellFlex = RT.match(/\.dg\.dg-doc > \.dg-wrap-shell,\s*\.dg\.dg-fill > \.dg-wrap-shell\s*\{[^}]*\}/)?.[0] ?? '';
    /* flex-shrink 必须为 1（`1 0 auto` 会在矮视口把状态栏顶出屏幕） */
    expect(shellFlex, 'shell 必须可收缩').toMatch(/flex:\s*1 1 auto/);
    expect(shellFlex, 'shell 必须 min-height: 0 才允许收缩').toContain('min-height: 0');
    const wrap = ruleBody('.dg-wrap');
    expect(wrap, '表体必须是滚动区，溢出在表内消化').toContain('overflow: auto');
    const wrapFlex = RT.match(/\.dg\.dg-doc > \.dg-wrap-shell > \.dg-wrap,\s*\.dg\.dg-fill > \.dg-wrap-shell > \.dg-wrap\s*\{[^}]*\}/)?.[0] ?? '';
    expect(wrapFlex, '表体必须可收缩到内容以下').toContain('min-height: 0');
    /* 负控：把 shell 改成不可收缩 → 判据必须红 */
    const broken = shellFlex.replace('flex: 1 1 auto;', 'flex: 1 0 auto;');
    expect(broken, '负控必须真的改掉规则').not.toBe(shellFlex);
    expect(broken).not.toMatch(/flex:\s*1 1 auto/);
  });
});
