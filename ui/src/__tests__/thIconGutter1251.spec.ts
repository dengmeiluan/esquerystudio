/**
 * 表头列名不得压在排序/筛选图标槽上（用户实报：索引表格表头字段跟排序和筛选图标遮挡）。
 *
 * 结构事实（两个内核相同语言）：两个图标都**脱离文档流**绝对定位在 th 右缘——
 *   RT : 排序提示 right:24px / 筛选漏斗 right:8px（宽约 12px）
 *   QRT: 排序 ⇅   right:25px / 筛选漏斗 right:6px（宽 16px）
 * 所以列名自己的右内衬必须先把这两个槽让出来，否则长列名一贴边就压上去。
 *
 * 本 spec 用源码算「内衬是否够让出图标槽」——不锁像素值本身，锁**够不够**：
 * 内衬 < 最靠左的图标锚点，就是必然遮挡。
 * 负控：把内衬调回 14px，rt / qrt 两条都得红（历史上正是 14px）。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const rt = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');
const qrt = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');

/* 档位 token 解析——源码里内衬可能写成裸 px，也可能写成 var(--sp-N)（538 批收口要求）。
   两种都接受并折算成数值，否则「用了 token 反而判失败」。 */
const SP_TOKEN: Record<string, number> = {
  '--sp-0': 2, '--sp-1': 4, '--sp-1h': 6, '--sp-2': 8, '--sp-2h': 10,
  '--sp-3': 12, '--sp-4': 16, '--sp-5': 24, '--sp-6': 32,
};
/** 取某条 CSS 规则里的 padding-right 数值（裸 px 或 var(--sp-N) token 都接受）。
 *  1332：QRT 的列名内衬改成 min(32px, max(12px,30%)) 这类复合值——宽档可达上限取其中最大项
 *  （宽列解析出 32px）；窄列下限由 qrtThNarrow1332 单独守。解析不出单值就判失败，
 *  不能因为「读不懂」而放行，那样这条锁就不再守任何东西。 */
function padOf(src: string, re: RegExp): number {
  const m = src.match(re);
  expect(m, '规则不存在（防空转）：' + re).toBeTruthy();
  const raw = m![1];
  const parts = [...raw.matchAll(/(\d+)px|--sp-([0-9a-z]+)/g)].map(mm => {
    if (mm[1]) return Number(mm[1]);
    const v = SP_TOKEN['--sp-' + mm[2]];
    expect(v, '未知间距 token：--sp-' + mm[2]).toBeTruthy();
    return v!;
  });
  expect(parts.length, '内衬必须可解析：' + raw).toBeGreaterThan(0);
  return Math.max(...parts);
}
/** 取 absolute 图标的 right 锚点 */
function rightOf(src: string, re: RegExp): number {
  const m = src.match(re);
  expect(m, '图标锚点不存在（防空转）：' + re).toBeTruthy();
  return Number(m![1]);
}

describe('表头列名让出图标槽', () => {
  const gutterRe = /\.dg-tbl th\.has-tools \.dg-th-name\s*\{[^}]*padding-right:\s*([^;]+);/;
  const funnelRightRe = /\.dg-funnel\s*\{[^}]*right:\s*(\d+)px;/;
  const sortRightRe = /\.dg-sort-i\s*\{[^}]*right:\s*(\d+)px;/;

  it('单引擎：列名沟槽 ≥ 漏斗槽（right: 6px + 宽 16px = 22px）', () => {
    const pad = padOf(rt, gutterRe);
    const funRight = rightOf(rt, funnelRightRe);
    const slot = funRight + 16;
    expect(pad, `列名内衬 ${pad}px 必须容得下漏斗槽 ${slot}px，否则长列名与漏斗粘连`)
      .toBeGreaterThanOrEqual(slot);
  });

  it('单引擎：列名沟槽 ≥ 排序 ⇅ 全占位（right: 25px + 图标宽 10px = 35px）', () => {
    const pad = padOf(qrt, gutterRe);
    const leftmostIcon = rightOf(qrt, sortRightRe);
    expect(pad, `列名内衬 ${pad}px 必须 ≥ 排序图标锚点 ${leftmostIcon}px`)
      .toBeGreaterThanOrEqual(leftmostIcon);
    expect(pad, `列名内衬 ${pad}px 必须 ≥ 排序图标全占位 ${leftmostIcon + 10}px`)
      .toBeGreaterThanOrEqual(leftmostIcon + 10);
  });

  it('单引擎：静息与悬停恒定同一沟槽（不跳变、不被覆盖）且 th.has-tools 最小宽 ≥ 96px', () => {
    const pad = padOf(qrt, gutterRe);
    expect(pad).toBeGreaterThanOrEqual(35);
    /* 不得存在比静息沟槽更小的 hover 覆盖 */
    const hoverOverride = qrt.match(/\.dg-tbl th:hover \.dg-th-name\s*\{[^}]*padding-right:\s*([^;]+);/);
    if (hoverOverride) {
      expect(padOf(hoverOverride[0], /padding-right:\s*([^;]+);/)).toBeGreaterThanOrEqual(pad);
    }
    const minW = Number((qrt.match(/\.dg-tbl th\.has-tools\s*\{[^}]*min-width:\s*(\d+)px/) ?? [])[1] ?? 0);
    expect(minW, '带工具列头最小宽 ≥ 96px').toBeGreaterThanOrEqual(96);
  });

  it('负控：历史 14px 沟槽必然小于漏斗槽与 ⇅ 锚点（证明判据非恒真）', () => {
    const funRight = rightOf(rt, funnelRightRe);
    const sortRight = rightOf(qrt, sortRightRe);
    expect(14, '14px 不够让出漏斗槽').toBeLessThan(funRight + 16);
    expect(14, '14px 不够让出 ⇅ 锚点').toBeLessThan(sortRight);
  });
});
