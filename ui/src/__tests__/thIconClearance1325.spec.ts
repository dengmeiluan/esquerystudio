/**
 * 一千三百二十五批：把「表头字段名压住排序/筛选图标」这个反复投诉固化成几何不变量。
 *
 * 统一单引擎重构后，doc / matrix 全表共享唯一 .dg-tbl th.has-tools 表头几何体系：
 *   1. `.dg-tbl th.has-tools` 强制 `min-width: 96px`，避免自动列宽被压扁到无法共存图标；
 *   2. `.dg-tbl th.has-tools .dg-th-name` 固定预留 `padding-right: 35px` 图标沟槽，
 *      且 `.dg-th-name` 使用 `display: block; max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;`；
 *   3. 几何不等式：
 *      - 漏斗占位（right + width）≤ th 右内衬 + 列名右内衬；
 *      - 排序 ⇅ 锚点（right）≤ 列名右内衬（静息与悬停同槽，零跳变不侵占文字区）；
 *      - 负控：把沟槽改小为 14px → 必红。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const src = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');

const SP: Record<string, number> = { '0': 2, '1': 4, '1h': 6, '2': 8, '2h': 10, '3': 12, '4': 16, '5': 24, '6': 32 };

function ruleOf(re: RegExp, label: string): string {
  const m = src.match(re);
  expect(m, `${label} 规则必须存在`).toBeTruthy();
  return m![0];
}

function pxOf(v: string): number {
  const parts = [...v.matchAll(/(?:(\d+)px|var\(--sp-(\w+)\))/g)]
    .map(m => (m[1] ? Number(m[1]) : SP[m[2]] ?? NaN))
    .filter(n => !Number.isNaN(n));
  return parts.length ? Math.max(...parts) : NaN;
}

describe('1325 DataGrid.vue 统一表头文字与图标不重叠（几何不变量）', () => {
  const thRule = ruleOf(/\.dg-tbl th\s*\{[^}]*\}/, '.dg-tbl th');
  const thToolsRule = ruleOf(/\.dg-tbl th\.has-tools\s*\{[^}]*\}/, '.dg-tbl th.has-tools');
  const nameRule = ruleOf(/\.dg-th-name\s*\{[^}]*\}/, '.dg-th-name');
  const nameGutterRule = ruleOf(/\.dg-tbl th\.has-tools \.dg-th-name\s*\{[^}]*\}/, '.dg-tbl th.has-tools .dg-th-name');
  const funnelRule = ruleOf(/\.dg-funnel\s*\{[^}]*\}/, '.dg-funnel');
  const sortRule = ruleOf(/\.dg-sort-i\s*\{[^}]*\}/, '.dg-sort-i');

  const thPad = pxOf((thRule.match(/padding-right:\s*([^;]+);/) || [])[1] ?? '');
  const gutter = pxOf((nameGutterRule.match(/padding-right:\s*([^;]+);/) || [])[1] ?? '');
  const funnelRight = Number((funnelRule.match(/right:\s*(\d+)px/) || [])[1]);
  const funnelWidth = Number((funnelRule.match(/width:\s*(\d+)px/) || [])[1] ?? 16);
  const sortRight = Number((sortRule.match(/right:\s*(\d+)px/) || [])[1]);

  it('漏斗占位（right + width）必须 ≤ 「th 右内衬 + 列名右内边距」', () => {
    expect(thPad, 'th padding-right 必须可解析').not.toBeNaN();
    expect(gutter, '列名沟槽必须可解析').not.toBeNaN();
    const reserve = funnelRight + funnelWidth;
    expect(gutter + thPad, `文字右界留白 ${gutter + thPad}px 必须 ≥ 漏斗占位 ${reserve}px`)
      .toBeGreaterThanOrEqual(reserve);
  });

  it('排序 ⇅ 锚点与全占位（right: 25px + 图标宽 10px）必须被列名沟槽完整让出', () => {
    expect(sortRight, '排序图标 right 必须为正数').toBeGreaterThan(0);
    expect(gutter, `列名沟槽 ${gutter}px 必须 ≥ ⇅ 全占位 ${sortRight + 10}px`)
      .toBeGreaterThanOrEqual(sortRight + 10);
  });

  it('窄列保护：th.has-tools 设 min-width ≥ 96px，且列名盒子受 max-width: 100% + ellipsis 钳制不越界', () => {
    const minW = Number((thToolsRule.match(/min-width:\s*(\d+)px/) || [])[1]);
    expect(minW, '带工具列头 min-width 必须 ≥ 96px').toBeGreaterThanOrEqual(96);
    expect(nameRule).toContain('display: block');
    expect(nameRule).toContain('max-width: 100%');
    expect(nameRule).toContain('overflow: hidden');
    expect(nameRule).toContain('text-overflow: ellipsis');
    expect(nameRule).toContain('white-space: nowrap');
  });

  it('静息零噪音 + 悬停不收缩（同槽不跳变）：sort/funnel 静息 opacity:0，悬停/聚焦/生效显形', () => {
    expect(sortRule).toMatch(/opacity:\s*0;/);
    expect(funnelRule).toMatch(/opacity:\s*0;/);
    expect(src).toMatch(/\.dg-tbl th:hover \.dg-sort-i,\s*\.dg-tbl th:focus-visible \.dg-sort-i\s*\{\s*opacity:\s*\.55;\s*\}/);
    expect(src).toMatch(/\.dg-tbl th\.on \.dg-sort-i\s*\{\s*opacity:\s*1;\s*\}/);
    expect(src).toMatch(/\.dg-tbl th:hover \.dg-funnel,\s*\.dg-tbl th:focus-within \.dg-funnel,\s*\.dg-funnel:focus-visible\s*\{\s*opacity:\s*\.8;\s*\}/);
  });

  it('负控：若把沟槽改回历史 14px，则小于 ⇅ 占位 35px 与漏斗槽 22px', () => {
    expect(14).toBeLessThan(sortRight + 10);
    expect(14).toBeLessThan(funnelRight + funnelWidth);
  });
});
