/**
 * 一千四百四十一批：RT 补触屏两击框选（与 QRT 1408 同款）。
 *
 * 缺口实证：QRT 有触屏框选（touchAnchor/pointerType 11 处），RT 0 处——
 * 用户在平板上打开查询工作台/索引工作台，根本框不出选区（拖动=滚动页面）。
 * 这是 1408 只补 QRT 一侧留下的不对称。
 *
 * 合并件收口：两套手势逻辑已下沉 composables/tableInteraction.ts 单源
 * （region/touchAnchor/手势时间戳同住一件），DataGrid 只保留模板绑定与
 * 起点类/引导文案的读取——本 spec 锚随之迁到单源，同时反锁内核不得再复制一份。
 *
 * 锁：
 *  ① 单元格 pointer 绑定在场 + 两击逻辑住单源；
 *  ② 起点格有 anchor 类与虚线样式（两内核同一条 CSS 读法）；
 *  ③ 起点待选时状态条给出可见引导（平板用户必须看得见状态）；
 *  ④ 同手势合成 mousedown 被时间窗短路（仅靠 mousedown 路径会立刻把矩形清空）；
 *  ⑤ Esc/清除同时清起点。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const RT = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');
const TI = readFileSync(join(__dirname, '../composables/tableInteraction.ts'), 'utf-8');

describe('1441 触屏两击框选（单源收口后）', () => {
  it('① pointer 事件绑在单元格上，且两击逻辑住共享内核', () => {
    expect(RT).toMatch(/@pointerdown="!compactMode && onCellPointerDown\(\$event, ri, ci\)"/);
    expect(RT).toMatch(/@pointerup="!compactMode && onCellPointerUp\(\)"/);
    expect(TI).toContain('function onCellPointerDown(e: PointerEvent, ri: number, ci: number)');
    expect(TI, '只认 touch').toContain("if (e.pointerType !== 'touch') return;");
    expect(TI, '长按阈值 500ms').toMatch(/\}, 500\);/);
    /* 单源反锁：内核不得再持有一份实现 */
    expect(RT).not.toMatch(/function onCellPointerDown\(/);
  });

  it('② 起点格有类名与虚线样式', () => {
    expect(RT).toMatch(/'dg-region-anchor': !!touchAnchor\.value && touchAnchor\.value\.ri === ri && touchAnchor\.value\.ci === ci/);
    expect(RT).toMatch(/\.dg-cell\.dg-region-anchor \{ outline: 2px dashed var\(--info-line\); outline-offset: -2px; \}/);
  });

  it('③ 起点待选时状态条有引导（平板用户必须看得见状态）', () => {
    expect(RT).toContain('已设框选起点');
    expect(RT).toMatch(/touchAnchor \? '已设框选起点/);
  });

  it('④ 同手势合成 mousedown 被时间窗短路（否则矩形立刻被清空）', () => {
    expect(TI).toMatch(/return lastPointerWasTouch && Date\.now\(\) - touchStamp < 700;/);
    /* 负控：去掉该短路 → 红 */
    expect(TI.replace(/return lastPointerWasTouch && Date\.now\(\) - touchStamp < 700;/, ''))
      .not.toMatch(/lastPointerWasTouch && Date\.now\(\)/);
  });

  it('⑤ Esc / 清除同时清起点', () => {
    expect(RT, 'Esc 分支走 region/touchAnchor 双清').toContain('if (region.value || touchAnchor.value) { clearRegion(); return; }');
    expect(TI, 'clearRegion 清起点').toMatch(/function clearRegion\(\) \{ region\.value = null; touchAnchor\.value = null; cancelTouchTimer\(\); \}/);
  });

  it('⑥ 单源防分叉：关键手势标记只在 composable 一处', () => {
    for (const marker of [
      "if (e.pointerType !== 'touch') return;",
      'touchAnchor.value = { ri, ci };',
      '}, 500);',
      'if (touchTimer) cancelTouchTimer();',
    ]) {
      expect(TI, '单源缺 ' + marker).toContain(marker);
      expect(RT, '内核不得再复制手势实现：' + marker).not.toContain(marker);
    }
  });
});
