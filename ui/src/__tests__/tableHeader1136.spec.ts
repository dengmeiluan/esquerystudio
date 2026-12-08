import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const qrt = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');
const sql = readFileSync(join(__dirname, '../views/SqlConsoleView.vue'), 'utf-8');

/* 1136：表格首行去拥挤（dbx/DBeaver 式数据网格语言）——
 * 单行列头；排序/筛选图标悬停或生效时才出现且不再占列宽；类型收进 title/列详情；
 * 无 cursor 时不挂禁用翻页钮。 */
describe('1136 表格首行减法', () => {
  it('列头单行：类型块不再占首行/第二行宽度，完整类型进 title', () => {
    expect(qrt).toMatch(/\.dg-th-sub,\s*\.dg-th-type\s*\{\s*display:\s*none;\s*\}/);
    expect(qrt).toContain('const type = effType(c);');
    expect(qrt).toContain("const head = type ? type + ' · ' + colLabel(c) : colLabel(c);");
    expect(qrt).toContain('return [tip, head, base].filter(Boolean).join(\'\\n\');');
  });

  it('排序/筛选图标脱离文档流，悬停/聚焦/生效才可见——不挤列宽、不常驻噪音', () => {
    expect(qrt).toMatch(/\.dg-sort-i\s*\{\s*position:\s*absolute;\s*right:\s*25px;/);
    expect(qrt).toMatch(/\.dg-funnel\s*\{\s*position:\s*absolute;\s*right:\s*6px;/);
    expect(qrt).toMatch(/\.dg-tbl th:hover \.dg-funnel,\s*\.dg-tbl th:focus-within \.dg-funnel,\s*\.dg-funnel:focus-visible\s*\{\s*opacity:\s*\.8;\s*\}/);
    expect(qrt).toMatch(/\.dg-tbl th\.on \.dg-sort-i\s*\{\s*opacity:\s*1;\s*\}/);
    /* 1332：列名盒子上限从固定 220px 改为 100%（= th 内容盒）。
       原锁守的是「列名是 inline-block 且限宽 220」，但真机证明这条恰恰是缺陷来源：
       列被拖窄后盒子仍按内容宽排版、越出 th 压住 ⇅/漏斗。现在守的是更强的意图——
       **列名盒子不得超出单元格**。限宽仍需要（长字段名别把列撑爆），但上限必须跟列宽联动。 */
    expect(qrt).toMatch(/\.dg-th-name\s*\{\s*display:\s*block;\s*max-width:\s*100%;/);
    /* 1373/单引擎重构：有工具列（th.has-tools）的 .dg-th-name 固定保留 padding-right: 35px，
       判据校验解析出的内衬值 ≥ ⇅ 锚点占位（right: 25px）。 */
    const qrtPad = qrt.match(/\.dg-tbl th\.has-tools \.dg-th-name\s*\{[^}]*padding-right:\s*(\d+)px[^;]*;/);
    expect(qrtPad, 'QRT 列名必须有右内衬（像素值）').toBeTruthy();
    const gutter = Number(qrtPad![1]);
    const sortRight = Number((qrt.match(/\.dg-sort-i\s*\{[^}]*right:\s*(\d+)px/) ?? [])[1] ?? 0);
    expect(gutter, `内衬 ${gutter}px 必须 ≥ ⇅ 锚点 ${sortRight}px`).toBeGreaterThanOrEqual(sortRight);
  });

  it('列宽可拖：无 storageKey 走内存态；首拖固化宽度并按内容宽展开', () => {
    expect(qrt).toContain('@mousedown="beginColResize($event, c)"');
    expect(qrt).toContain('function beginColResize(e: MouseEvent, col: string) {');
    expect(qrt).toContain("width: 'max-content'");
    /* 1141/单引擎重构：th :style 收口到 thStyleOf(c)，内部按 barOn 走 frozenStyle / colStyle */
    expect(qrt).toContain(':style="thStyleOf(c)"');
    expect(qrt).toContain('const base = barOn.value ? frozenStyle(col) : colStyle(col);');
  });

  it('结果优先布局：编辑器让高给网格；单栏时模板侧栏排到结果之后', () => {
    expect(sql).toContain('.sq-grid { grid-template-rows: minmax(150px, 34vh); }');
    expect(sql).toContain('.sq-grid > .sq-samples { order: 3; }');
    expect(sql).toContain('sq-icon-btn');
  });

  it('无 cursor 不渲染两个禁用翻页钮（少两个占位元素）', () => {
    expect(sql).toContain('<template v-if="cursor">');
    expect(sql).toContain(':disabled="busy"');
    expect(sql).not.toContain(':disabled="!cursor || busy"');
  });
});
