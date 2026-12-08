/**
 * 一千三百五十五批：DSL 工作台「默认可视表格特别窄，下面还有那么多空间」。
 *
 * 用户的同一条抱怨在 DSL 工作台是**另一个根因**（SQL 页那次是 max-height 只封顶不收底，
 * 见 1354）。真机取证（DSL 工作台，加一条条件 → 执行，1 行结果，mock 后端）：
 *
 *   `.dg` 高 383px，内部只有三块：dg-bar 41 + dg-wrap-shell 72 + dg-status 31 = 144px，
 *   **剩下 239px 全空着**。表体 383px 被压进 72px 的滚动区，一屏只看得到 2 行。
 *   修复后同一次执行：`.dg-wrap` 72 → 304px（4.2 倍），三块合计吃满 `.dg`。
 *
 * 根因是 `.dg-wrap-shell` 写 `flex: 0 1 auto`：列向 flex 容器里它只按内容高站住、
 * 永不伸展。改成 `flex: 1 1 auto` + `min-height: 0`（min-height 是 flex 子项允许
 * 收缩到内容以下的必要条件）。
 *
 * 本 spec 锁：
 *  ① shell 必须可伸展（flex-grow 非 0）且带 min-height:0；
 *  ② 负控：改回 `0 1 auto` → ① 必须红；
 *  ③ 表体 `.dg-wrap` 自身仍是滚动区（伸展不能把滚动条弄丢）。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const RT = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');

function ruleBody(src: string, sel: string): string {
  const escaped = sel.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  const m = src.match(new RegExp(`(?:^|\\n)${escaped}\\s*\\{([^}]*)\\}`, 's'));
  expect(m, `必须有 ${sel} 规则`).toBeTruthy();
  return m![1];
}

const SHELL_SEL = '.dg.dg-doc > .dg-wrap-shell,\n.dg.dg-fill > .dg-wrap-shell';
const WRAP_FLEX_SEL = '.dg.dg-doc > .dg-wrap-shell > .dg-wrap,\n.dg.dg-fill > .dg-wrap-shell > .dg-wrap';

describe('1355 DSL 结果表吃满结果区', () => {
  it('① .dg-wrap-shell 撑满结果区（flex-grow:1 + min-height:0 + 列向 flex 容器）', () => {
    const body = ruleBody(RT, SHELL_SEL);
    /* 统一单引擎重构：doc / fill 共用一条 .dg-wrap-shell 弹性撑满规则，
       高度由宿主结果区（如 .dq-result min-height:505px）分配，flex-grow:1 吃满且 min-height:0 可收缩 */
    expect(body, '必须撑满结果区（flex-grow:1）').toMatch(/flex:\s*1 1 auto;/);
    expect(body, 'flex 子项必须可收缩（min-height: 0）').toMatch(/min-height:\s*0;/);
    expect(body, 'shell 本身是列向 flex 容器').toMatch(/display:\s*flex;/);
    expect(body, 'shell 纵向排列').toMatch(/flex-direction:\s*column;/);
  });

  it('③ .dg-wrap 仍是滚动区且吃满 shell（伸展不许丢滚动条）', () => {
    const wrapBase = ruleBody(RT, '.dg-wrap');
    expect(wrapBase, '表体滚动区保留 overflow: auto').toContain('overflow: auto;');
    const wrapFlex = ruleBody(RT, WRAP_FLEX_SEL);
    expect(wrapFlex, 'wrap 要吃满 shell').toMatch(/flex:\s*1 1 auto;/);
    expect(wrapFlex, 'wrap 必须可收缩以触发内部滚动').toMatch(/min-height:\s*0;/);
  });

  it('② 负控：flex-grow 归零 → ① 的伸展判据必须红', () => {
    const stripped = RT.replace(
      '.dg.dg-doc > .dg-wrap-shell,\n.dg.dg-fill > .dg-wrap-shell {\n  flex: 1 1 auto;',
      '.dg.dg-doc > .dg-wrap-shell,\n.dg.dg-fill > .dg-wrap-shell {\n  flex: 0 1 auto;',
    );
    expect(stripped, '负控必须真的改掉规则').not.toBe(RT);
    const body = ruleBody(stripped, SHELL_SEL);
    expect(body, '不许贴合内容').not.toMatch(/flex:\s*1 1 auto;/);
  });
});
