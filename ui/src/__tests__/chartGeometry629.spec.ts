/**
 * 六百二十九批：图体质感几何升级（622 稿 P1 首刀；对标 626 批实测——
 * 阿里云图体「Y 轴带刻度 + 横网格线」，我方 64px 走势既无刻度也无网格，618 稿 §0 病灶 #2）。
 *
 * 判据：
 *   1) **几何单源**：主卡 / 对比卡 / 迷你三档高度各自只有一个真源（JS 常量），
 *      CSS 字面必须与常量同值（本 spec 反锁「漂移」）；旧 64/96/20 字面**零残留**；
 *   2) **参考网格**：仅百分比语义卡（Heap/CPU/磁盘）画 25/50/75 网格线；
 *      绝对值卡（QPS/写入）**不画等分网格**（622 §2.3 诚实原则）；
 *   3) **底基线**：五张线卡（含绝对值卡）皆有——y=H 即 0 值线；
 *   4) **展开钮入头行**：不再作标题行的兄弟块孤浮（622 §6.1 / 618 §0 病灶 #3）；
 *      但 `.ld-chart .ld-expand` 后代选择器契约必须保持（liveExpand611 锁）。
 * 负锁一律剥注释后断言（unifyWave561 口径）。
 *
 * 六百三十八批 P1a-2 同步更新：五线卡合并进 `components/LiveChartCard.vue`——
 *   主卡 CSS/模板/悬浮锁改读 CARD；对比卡（.ld-ncmp）仍读 VIEW。
 * 七百八十一批 K3 同步更新：节点卡迷你 spark（.ld-spark）退役——迷你高度 CSS 同值锁
 *   与迷你 viewBox 绑定锁随件删除（SPARK_H 常量留 utils 史志；旧 20 字面负锁保留防回潮）。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const read = (p: string) => readFileSync(join(__dirname, '..', p), 'utf-8');
const codeOf = (p: string) => read(p).replace(/\/\*[\s\S]*?\*\//g, ' ').replace(/<!--[\s\S]*?-->/g, ' ');
const VIEW = codeOf('views/LiveDashboardView.vue');
const UTIL = codeOf('utils/sparkChart.ts'); /* 六百三十八批 P1a-1：几何常量/点位函数单源下沉至此 */
const HC = codeOf('components/HistoryChart.vue'); /* 统一重构：LiveChartCard 已彻底合并进 HistoryChart 单源 */

describe('六百二十九批①：图体几何单源（高度三档 + 旧字面零残留）', () => {
  it('三档高度常量在场（主卡 88 / 迷你 24 / 对比卡 120）', () => {
    expect(UTIL, '主卡高常量').toMatch(/export const LD_H = 88;/);
    expect(UTIL, '迷你高常量').toMatch(/^const SPARK_H = 24;/m)/* 788 刀B 锁同步更新：SPARK_H 转模块私有 */;
    expect(UTIL, '对比卡宽常量').toMatch(/export const CMP_W = 720;/);
    expect(UTIL, '对比卡高常量').toMatch(/export const CMP_H = 120;/);
    expect(UTIL, '网格档常量').toMatch(/export const PCT_GRID = \[25, 50, 75\];/);
    /* 视图与统一图卡组件均不私自重定义几何常量 */
    expect(VIEW, '视图不再本地定义 LD_H').not.toMatch(/const LD_H = /);
    expect(VIEW, '视图不再本地定义 SPARK_H').not.toMatch(/const SPARK_H = /);
    expect(VIEW, '视图不再本地定义 CMP_W').not.toMatch(/const CMP_W = /);
    expect(HC, '组件不再本地定义 LD_H').not.toMatch(/const LD_H = /);
  });

  it('CSS 高度与 JS 常量同值（漂移反锁：改一处必红）', () => {
    const jsM = UTIL.match(/export const LD_H = (\d+);/);
    expect(jsM, 'LD_H 常量在场（utils/sparkChart.ts 单源）').toBeTruthy();
    /* 统一重构：五张实时主卡经 <HistoryChart :height="88"> 传高，SVG 100% 铺满且占位 absolute inset:0 天然等高 */
    const liveHeights = [...VIEW.matchAll(/:height="(\d+)"/g)].map(m => m[1]);
    expect(liveHeights.length, '五张实时折线卡均显式传 height').toBe(5);
    for (const h of liveHeights) expect(h, '实时主卡 :height = LD_H').toBe(jsM![1]);
    expect(HC, 'SVG 铺满 .hc-plot').toMatch(/\.hc-svg \{ width: 100%; height: 100%; display: block; \}/);
    expect(HC, '占位层 absolute inset:0 与图区天然等高（采样中↔出图零跳变）').toMatch(/\.hc-wait \{[^}]*position: absolute;[^}]*inset: 0;/);
    const cmpM = VIEW.match(/\.ld-ncmp-svg \{ width: 100%; height: (\d+)px; display: block; \}/);
    const cmpJs = UTIL.match(/export const CMP_H = (\d+);/);
    expect(cmpM![1], '对比卡 CSS 高度 = CMP_H').toBe(cmpJs![1]);
  });

  it('旧几何字面零残留（300,64 / viewBox 64 / 阈值线 64-/ hvTop 分母）', () => {
    /* 主卡（合并进 HistoryChart）：旧 64 字面零残留 */
    expect(HC, '主卡点串实参').not.toContain('300, 64');
    expect(HC, '主卡 viewBox 字面').not.toContain('0 0 300 64');
    expect(HC, '阈值线 y 字面').not.toContain('64 - 64 *');
    expect(HC, 'hvTop 分母字面').not.toContain('/ 64 * 100');
    /* 对比卡/迷你卡（留视图） */
    expect(VIEW, '对比卡点串实参').not.toContain('720, 96');
    expect(VIEW, '对比卡 viewBox 字面').not.toContain('0 0 720 96');
    expect(VIEW, '迷你点串实参').not.toContain('180, 20');
    expect(VIEW, '迷你 viewBox 字面').not.toContain('0 0 180 20');
    /* 精确锁「本卡规则」而非全文：`.ld-jobs` 的 min-height:64px 与几何无关 */
    expect(HC, 'CSS 旧主卡高').not.toMatch(/\.ld-svg \{[^}]*height: 64px/);
    expect(HC, 'CSS 旧占位高').not.toMatch(/\.ld-svg-wait \{[^}]*height: 64px/);
    expect(VIEW, 'CSS 旧对比卡高').not.toMatch(/\.ld-ncmp-svg \{[^}]*height: 96px/);
    expect(VIEW, 'CSS 旧迷你高').not.toMatch(/\.ld-spark \{[^}]*height: 20px/);
  });

  it('几何从常量派生（viewBox / 点串 / 阈值线 / 命中换算同源）', () => {
    expect(HC, '统一图卡 viewBox 常量').toContain('const PLOT_W = 600;');
    expect(HC, '统一图卡 viewBox 常量').toContain('const PLOT_H = 220;');
    expect(HC, '统一图卡 viewBox 绑定').toContain('viewBox="0 0 600 220"');
    expect(VIEW, '对比卡 viewBox 绑定').toContain(":viewBox=\"'0 0 720 ' + CMP_H\"");
    expect(HC, '分段点位走 PLOT_W/PLOT_H 单源').toContain('polylineSegments(s.points, PLOT_W, PLOT_H,');
    expect(HC, '平滑路径走 PLOT_W/PLOT_H 单源').toContain('catmullRomPath(pts, PLOT_W, PLOT_H)');
    expect(HC, '阈值线 y 派生自 py()').toContain('return py(th);');
    expect(HC, '阈值标签 top 分母 PLOT_H').toContain('/ PLOT_H) * 100');
  });
});

describe('六百二十九批②：参考网格 + 刻度值域分层（622 §2.3/§2.4）', () => {
  it('三张百分比卡走固定 0–100% 值域，绝对值卡走自适应；网格三线由 HC_GRID 派生', () => {
    expect(HC, '网格线在场').toContain('class="hc-grid"');
    expect(HC, '网格档常量 25/50/75').toContain('const HC_GRID = [0.25, 0.5, 0.75];');
    expect(HC, '网格由 HC_GRID 驱动').toContain('v-for="gy in HC_GRID"');
    expect(HC, '网格 y 派生自 PLOT_H').toContain(':y1="(PLOT_H * (1 - gy)).toFixed(1)"');
    expect(HC, 'pct 值域固定 100，auto 自适应').toContain("props.scaleMode === 'pct' ? 100 : yMaxOf(");
    /* 视图五张实时卡：pct 三卡（Heap/CPU/磁盘）显式传 scale-mode="pct"，abs 两卡（QPS/写入）不传 */
    const pctModes = VIEW.match(/scale-mode="pct"/g) ?? [];
    expect(pctModes.length, 'pct 卡恰 3（heap/cpu/disk）').toBe(3);
  });

  it('零值基线刻度在场（y=PLOT_H 即 0 值底边）', () => {
    expect(HC, '零值刻度在场').toContain('class="hc-yzero"');
    expect(HC, 'py(0) 落 PLOT_H 底边').toContain('PLOT_H - (v / yMaxV.value) * PLOT_H');
  });

  it('网格置于面积与折线之下（声明序即绘制序；622 §2.4 分层剖面）', () => {
    const gridIdx = HC.indexOf('class="hc-grid"');
    const areaIdx = HC.indexOf('class="hc-area"');
    const lineIdx = HC.indexOf('class="hc-line"');
    expect(gridIdx, '网格在场').toBeGreaterThan(-1);
    expect(areaIdx, '面积在场').toBeGreaterThan(-1);
    expect(lineIdx, '折线在场').toBeGreaterThan(-1);
    expect(gridIdx, '网格声明序 < 面积').toBeLessThan(areaIdx);
    expect(areaIdx, '面积声明序 < 折线').toBeLessThan(lineIdx);
  });

  it('网格/折线走主题令牌 + non-scaling-stroke（拉伸下仍恒宽）', () => {
    expect(HC, '网格线色走 --line').toMatch(/\.hc-grid \{ stroke: var\(--line\); stroke-width: 1; \}/);
    expect(HC, '网格线抗拉伸').toMatch(/class="hc-grid"[^>]*vector-effect="non-scaling-stroke"/);
    expect(HC, '折线抗拉伸').toMatch(/class="hc-line"[^>]*vector-effect="non-scaling-stroke"/);
  });

  it('不动统一 panel 卡壳规则（任务卡 .ld-chart 与实时线卡 .hc.hc-card 同语言）', () => {
    expect(VIEW, '视图逐字保形（任务卡）').toContain('.ld-chart { background: var(--panel); border: 1px solid var(--border); border-radius: var(--r-m); padding: var(--sp-3); }');
    expect(HC, '组件逐字保形（实时五线卡 panel 壳）').toMatch(/\.hc\.hc-card \{[^}]*background: var\(--panel\);[^}]*border: 1px solid var\(--border\);[^}]*border-radius: var\(--r-m\);[^}]*padding: var\(--sp-3\);/);
  });
});

describe('六百二十九批③：展开钮入头行（618 §0 病灶 #3 修）', () => {
  it('展开钮内嵌卡头 .hc-hd/.hc-top 内，不作兄弟块孤浮；放大态 hc-full 在场', () => {
    const siblings = HC.match(/<\/div><button[^>]*class="hc-expand"/g) ?? [];
    expect(siblings.length, '兄弟块形态清零').toBe(0);
    expect(HC, '按钮仍在 .hc-hd 头行内').toMatch(/<div class="hc-hd">[\s\S]*?<button[^>]*class="hc-expand"/);
    const wirings = VIEW.match(/toggleExpand\('/g) ?? [];
    expect(wirings.length, '展开接线数=顶部五线卡+历史卡+对比卡+Top（914 能力统一）').toBe(8);
    expect(HC, '放大态类保留（liveExpand611/cardExpandUnified914 锚）').toContain('hc-full');
  });
});
