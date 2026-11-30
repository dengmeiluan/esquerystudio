/**
 * 云监控 KPI 条与走势图卡的排版门禁（1.0.103，像素级回归）。
 *
 * 生产上真实出现过的两个缺陷：
 * ① 「分片数 1136」被折成 `113` / `6`、「CPU 0.7%」折成 `0.` / `7%` —— 数值是整体，列窄时必须
 *    省略号截断而不是任意断行；KPI 副标签还会外露 `Count` 这种无信息量单位。
 * ② Y 轴整数化把 0.75 / 0.5 / 0.25 一起印成 `1 / 1 / 0`，刻度重复且读不出量级。
 *
 * 这里既锁源码口径（CSS/工具函数的既定写法），也做行为断言（fmtUnit 的精度）。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fmtUnit, fmtTick } from '../utils/monitorSeries';

const ROOT = join(__dirname, '..', '..');
const panel = readFileSync(join(ROOT, 'src', 'components', 'CloudMonitorPanel.vue'), 'utf8');

describe('云监控排版：数字不折行、残行不留、刻度可读', () => {
  it('KPI 数值是整体：nowrap + 省略号，而不是任意断行', () => {
    const rule = panel.match(/\.cm-kpi-v \{[^}]*\}/);
    expect(rule, 'KPI 数值样式必须存在').toBeTruthy();
    expect(rule![0]).toContain('white-space: nowrap');
    expect(rule![0]).toContain('text-overflow: ellipsis');
    expect(rule![0]).toContain('tabular-nums');
  });

  it('KPI 条按整行分栏：14 卡不进 8 列（会留 6 卡残行），也不碎成一卡一行', () => {
    const grid = panel.match(/\.cm-kpis \{[^}]*\}/);
    expect(grid, 'KPI 栅格必须显式定列数').toBeTruthy();
    expect(grid![0]).toMatch(/repeat\(7, minmax\(0, 1fr\)\)/);
    /* 逐档降列，窄屏不靠 auto-fit 碰运气 */
    expect(panel).toMatch(/@media \(max-width: 660px\)\s*\{ \.cm-kpis \{ grid-template-columns: repeat\(2,/);
    expect(panel).toMatch(/@media \(max-width: 420px\)\s*\{ \.cm-kpis \{ grid-template-columns: 1fr;/);
  });

    it('图卡标题同样不外露 Count/个/次 这类默认单位', () => {
    const storeFile = readFileSync(join(ROOT, 'src', 'stores', 'cloudMonitor.ts'), 'utf8');
    const fn = storeFile.match(/function displayUnit\([\s\S]*?\n\}/);
    expect(fn, 'displayUnit 必须存在').toBeTruthy();
    expect(fn![0]).toContain("'count'");
    expect(fn![0]).toContain("'个'");
    /* 有量纲的单位必须保留 */
    expect(fn![0]).not.toContain("'%'");
  });

  it('图表栅格固定 4/3/2/1 列：默认 12 张图正好 3×4，不再出现 1920 下 5+5+2 的残缺末行', () => {
    expect(panel).toMatch(/\.cm-chart-grid \{ display: grid; grid-template-columns: repeat\(4, minmax\(0, 1fr\)\)/);
    expect(panel).toMatch(/@media \(max-width: 1280px\) \{ \.cm-chart-grid \{ grid-template-columns: repeat\(3,/);
    expect(panel).toMatch(/@media \(max-width: 960px\)\s*\{ \.cm-chart-grid \{ grid-template-columns: repeat\(2,/);
    expect(panel).toMatch(/@media \(max-width: 620px\)\s*\{ \.cm-chart-grid \{ grid-template-columns: 1fr;/);
    /* 反控：不能再回到 auto-fit（列数会随宽度漂移，末行张数不可控） */
    expect(panel).not.toContain('repeat(auto-fit, minmax(300px, 1fr))');
  });

  it('分组选择器必须整体内联：标签与下拉同一行，不单独悬挂到下一行', () => {
    const rule = panel.match(/\.cm-group-pick \{[^}]*\}/);
    expect(rule, '分组选择器必须有显式布局').toBeTruthy();
    expect(rule![0]).toContain('inline-flex');
    expect(rule![0]).toContain('white-space: nowrap');
    expect(rule![0]).toContain('flex: 0 0 auto');
    /* 「分组」标签不能再靠 margin 撑开（那是块级流的表现） */
    expect(panel).toContain('.cm-group-pick .cm-filter-label { margin-left: 0; }');
    expect(panel).toMatch(/\.cm-group-sel \{[^}]*flex: 0 0 auto/);
  });

  it('KPI 副标签不外露无信息量单位', () => {
    expect(panel).toContain('KPI_QUIET_UNITS');
    expect(panel).toMatch(/sub: mapped \? '' : kpiSub\(unit\)/);
  });

  it('走势图卡等高（不再 274/257/239 混排）', () => {
    const rule = panel.match(/\.cm-chart \{[^}]*\}/);
    expect(rule).toBeTruthy();
    expect(rule![0]).toContain('height: 100%');
    expect(rule![0]).toContain('flex-direction: column');
  });

  it('网格刻度保留小数：yMax=1 时 0.75/0.5/0.25 不塌成 1/1/0', () => {
    /* 刻度走 fmtTick；fmtUnit 的「无单位整数」仍是实时大屏卡片契约，不动它。 */
    expect(fmtTick(0.75, 'Count')).toBe('0.75');
    expect(fmtTick(0.5, 'Count')).toBe('0.5');
    expect(fmtTick(0.25, 'Count')).toBe('0.25');
    expect(fmtTick(0, 'Count')).toBe('0');
    expect(fmtTick(1290, 'Count')).toBe('1290');
    /* 有单位的既有口径原样继承 */
    expect(fmtTick(43.04, '%')).toBe('43.0%');
    expect(fmtTick(5.239, 'doc/s')).toBe('5.24');
    expect(fmtUnit(7.6)).toBe('8');
  });

  it('走势图刻度改用 fmtTick，卡头读数仍走宿主 fmt', () => {
    const chart = readFileSync(join(ROOT, 'src', 'components', 'HistoryChart.vue'), 'utf8');
    expect(chart).toContain('fmtTickV(yMaxV)');
    expect(chart).toMatch(/fmtTickV\(v\)/);
    expect(chart).toMatch(/function fmtTickV\(v: number\): string \{\s*return fmtTick\(v, props\.unit\);/);
  });
});