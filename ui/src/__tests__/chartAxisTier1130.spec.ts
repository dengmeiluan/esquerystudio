/**
 * 云监控图卡 Y 轴档位回归闸门（2026-11-30 用户实报「坐标系跟图互相遮挡」）：
 *
 * 背景：HistoryChart 一度对**所有**高度渲染五档 Y 刻度（首/末 + 75/50/25%），
 * 而云监控页图卡只有 112px、索引级迷你图只有 72px——五档文字 12px 行高在
 * 这两个高度里必然互相相压，并盖住曲线与网格线。同批还把图例行放进 72px 图区，
 * 长序列名（instanceId=es-cn-…）整行溢出，把横轴顶掉。
 *
 * 判据（源码单源反锁，避免只靠人工看图）：
 *   1) 档位由 `plotH` 单一真源决定，≥180 五档、100–179 三档、<100 只首末；
 *   2) 中档刻度模板绑定 `hcYMidShown`（而不是五档常量 hcYMid）；
 *   3) 图例在矮图（<130）不渲染，序列名走 legendName 截断；
 *   4) 云监控页图卡确实传 112，索引级迷你图确实传 72（判据要对着真实调用点）。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { polylineSegments } from '../utils/monitorSeries';

const read = (p: string) => readFileSync(join(__dirname, '..', p), 'utf-8');
const codeOf = (p: string) => read(p)
  .replace(/\/\*[\s\S]*?\*\//g, ' ')
  .replace(/<!--[\s\S]*?-->/g, ' ');

const CHART = codeOf('components/HistoryChart.vue');
const PANEL = codeOf('components/CloudMonitorPanel.vue');

describe('云监控图卡 Y 轴档位：高度决定档数，矮图不得堆五档', () => {
  it('档数由 plotH 单一真源分三档（180 / 100 两个断点）', () => {
    expect(CHART, 'plotH 必须是唯一高度真源').toContain('const plotH = computed');
    const mid = CHART.slice(CHART.indexOf('const showMidTicks'));
    expect(mid, '≥100 才显示中档刻度').toMatch(/plotH\.value\s*>=\s*100/);
    const shown = CHART.slice(CHART.indexOf('const hcYMidShown'));
    expect(shown, '≥180 五档、否则只取 50% 一档').toMatch(/plotH\.value\s*>=\s*180/);
    expect(shown, '三档取 0.5 比例').toMatch(/yMaxV\.value\s*\*\s*0\.5/);
  });

  it('模板绑定 hcYMidShown（禁止再直接渲染五档 hcYMid）', () => {
    const tpl = CHART.slice(CHART.indexOf('<template>'), CHART.indexOf('</template>') + 11);
    expect(tpl).toContain('hcYMidShown');
    expect(tpl, '五档常量只能经 hcYMidShown 派生，模板不得直接用 hcYMid').not.toMatch(/in hcYMid"/);
  });

  it('三档时中档锚 50%，五档时锚 25/50/75%', () => {
    expect(CHART).toMatch(/hcYMidShown\.length\s*>=\s*3\s*\?\s*HC_YT_POS\[i\]\s*:\s*'50%'/);
  });

  it('矮图不渲染图例，且图例名有截断函数', () => {
    expect(CHART, '图例显示阈值必须跟 plotH；叠加图用 hide-legend 关闭组件内图例（反向命名避免 Boolean 缺省 false）').toMatch(
      /showLegend\s*=\s*computed\(\(\)\s*=>\s*!props\.hideLegend\s*&&\s*plotH\.value\s*>=\s*130\)/);
    expect(CHART).toContain('legendName(');
    expect(CHART, '截断必须对 instanceId= 形式保留尾部 ID').toMatch(/indexOf\('='\)/);
    /* 2026-11-30 实拍回归：gap-ms 写死 0 会让 polylineSegments 逐点断开（Δt>0 即断），
       曲线变成单点段、面板只剩余数字与空白。索引级图必须省略 gapMs（undefined=不断）。 */
    expect(PANEL, '索引级时序图不得把 gap-ms 写死 0').not.toContain(':gap-ms="0"');
  });

  it('调用点对账：云监控图卡 112px、索引级迷你图 72px', () => {
    const heights = [...PANEL.matchAll(/:height="(\d+)"/g)].map(m => Number(m[1]));
    expect(heights, '云监控页应有 112px 图卡').toContain(112);
    expect(heights, '索引级迷你图应有 72px').toContain(72);
    /* 112 落在三档区间、72 落在两档区间——与上面断点一致 */
    expect(112 >= 100 && 112 < 180, '112 必须命中"三档"分支').toBe(true);
    expect(72 < 100, '72 必须命中"只首末两档"分支').toBe(true);
  });

  it('gap-ms=0 会逐点断线（曲线消失），省略才连成一段', () => {
    const pts = [{ t: 0, v: 1 }, { t: 60_000, v: 2 }, { t: 120_000, v: 3 }];
    const broken = polylineSegments(pts, 600, 200, 0);
    expect(broken.length, '0 会让每个相邻点各自成段').toBeGreaterThan(1);
    expect(broken.every(s => !s.includes(' ')), '每个断段只有 1 个点 → 画不出线').toBe(true);
    const segs = polylineSegments(pts, 600, 200);
    expect(segs.length, '省略 gapMs = 永不断开 = 一段完整折线').toBe(1);
    expect(segs[0].split(' ').length).toBe(3);
  });
});
