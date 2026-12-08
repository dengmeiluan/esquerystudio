/**
 * 五百八十九批·R55 实时区走势卡悬浮详情——十字线+最近点+时刻值读出。
 *
 * 背景（对标阿里云基础监控每卡悬浮读数 + 用户实报「页面不够丝滑」）：实时区五张走势卡
 * （QPS/写入/Heap/CPU/磁盘）此前是裸 SVG 折线，无任何悬浮反馈；历史区 HistoryChart 早已
 * 有十字线+最近点+tooltip 全套交互（hc-xline/hc-tip），实时卡与历史卡交互语汇断裂。
 *
 * ①纯函数 sparkHoverAt（utils/sparkHover.ts）：指针分数 → 最近采样点命中
 *   （序号/十字线 x/圆点 y/原值/采样时刻），点位公式与视图 sparklinePoints(Pct) 逐字同源
 *   （pct=0-100 固定刻度 / abs=max(...data,1) 地板），保证十字线钉在曲线上。
 * ②视图接线：.ld-svgwrap 挂 mousemove/mouseleave，HTML 绝对定位层渲染
 *   ld-xline/ld-dot/ld-hv（HistoryChart 同语汇迷你版——圆点与文本不进 SVG，
 *   防 preserveAspectRatio=none 非等比缩放把圆拉成椭圆、文字变形）。
 *
 * 行为锁锚：happy-dom getBoundingClientRect 恒 0 → frac=0 → 命中首采样点（确定性断言）。
 */
import { describe, it, expect, beforeEach, vi } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { createApp, h, nextTick } from 'vue';
import { createPinia } from 'pinia';
import { createRouter, createMemoryHistory } from 'vue-router';
import { sparkHoverAt } from '../utils/sparkHover';
import { useLiveMonitorStore } from '../stores/liveMonitor';
import { fmtTime } from '../utils/format';

const liveSrc = readFileSync(join(__dirname, '../views/LiveDashboardView.vue'), 'utf-8');
const hcSrc = readFileSync(join(__dirname, '../components/HistoryChart.vue'), 'utf-8'); /* 统一重构：五张实时卡已合并进 HistoryChart */
/* 剥注释：注释里的字面不算数（flattenWave556 同一教训） */
const strip = (s: string) => s.replace(/\/\*[\s\S]*?\*\//g, ' ').replace(/<!--[\s\S]*?-->/g, ' ');

/* ═══════════ ① 纯函数 sparkHoverAt ═══════════ */

describe('五百八十九批①：sparkHoverAt 指针分数→最近采样点命中', () => {
  it('pct 模式：0-100 固定刻度，y 与 sparklinePointsPct 同式（v=10 → y=57.6@H=64）', () => {
    const hit = sparkHoverAt([10, 50, 90], [1000, 2000, 3000], 0, 300, 64, 'pct');
    expect(hit).not.toBeNull();
    expect(hit!.i).toBe(0);
    expect(hit!.v).toBe(10);
    expect(hit!.t).toBe(1000);
    expect(hit!.y).toBeCloseTo(64 - 10 / 100 * 64, 5);
    expect(hit!.x).toBe(0);
    const last = sparkHoverAt([10, 50, 90], [1000, 2000, 3000], 1, 300, 64, 'pct');
    expect(last!.i).toBe(2);
    expect(last!.v).toBe(90);
    expect(last!.y).toBeCloseTo(64 - 90 / 100 * 64, 5);
    const mid = sparkHoverAt([10, 50, 90], [1000, 2000, 3000], 0.5, 300, 64, 'pct');
    expect(mid!.i).toBe(1);
    expect(mid!.y).toBeCloseTo(32, 5);
    /* pct 语义钳到 0-100：越界值按界画（与 sparklinePointsPct 钳位一致） */
    const over = sparkHoverAt([120, 50], [1, 2], 0, 300, 64, 'pct');
    expect(over!.y).toBe(0);
  });

  it('abs 模式：max(...data,1) 地板缩放，与 sparklinePoints 同式（零值不除零）', () => {
    const hit = sparkHoverAt([0, 5], [1000, 2000], 0, 300, 64, 'abs');
    expect(hit!.v).toBe(0);
    expect(hit!.y).toBe(64); /* 0/5 → 底边 */
    const last = sparkHoverAt([0, 5], [1000, 2000], 1, 300, 64, 'abs');
    expect(last!.y).toBe(0); /* 峰值 → 顶边 */
    const flat = sparkHoverAt([0, 0], [1, 2], 0.5, 300, 64, 'abs');
    expect(flat!.y).toBe(64); /* 全零序列 mx=1 地板，不产生 NaN */
  });

  it('钳制与守门：frac 越界收敛/NaN 归零/点数不足 null/ts 缺位 t=0', () => {
    expect(sparkHoverAt([1, 2, 3], [1, 2, 3], -3, 300, 64, 'pct')!.i).toBe(0);
    expect(sparkHoverAt([1, 2, 3], [1, 2, 3], 7, 300, 64, 'pct')!.i).toBe(2);
    expect(sparkHoverAt([1, 2, 3], [1, 2, 3], NaN, 300, 64, 'pct')!.i).toBe(0);
    expect(sparkHoverAt([1], [1], 0.5, 300, 64, 'pct')).toBeNull();
    expect(sparkHoverAt([], [], 0.5, 300, 64, 'abs')).toBeNull();
    const noTs = sparkHoverAt([1, 2], [], 0.5, 300, 64, 'pct');
    expect(noTs!.t).toBe(0);
  });
});

/* ═══════════ ② 视图接线：悬浮层渲染/清除 + 采样值读出 ═══════════ */

/* api 全兜底零网络（flattenWave556 同款 Proxy 形态） */
vi.mock('../api', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../api')>();
  const anyCall: any = new Proxy(function () { return Promise.resolve(null); }, {
    get(_t, p) {
      if (p === 'then' || typeof p === 'symbol') return undefined;
      return anyCall;
    },
    apply() { return Promise.resolve(null); },
  });
  const proxied = new Proxy({}, {
    get(_target, _prop: string) { return anyCall; },
  });
  return { ...actual, api: proxied };
});

async function settle(n = 14) {
  for (let i = 0; i < n; i++) { await nextTick(); await Promise.resolve(); }
}

async function mountLive() {
  location.hash = '#/';
  const pinia = createPinia();
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/', component: { template: '<div/>' } }],
  });
  await router.push('/');
  await router.isReady();
  const mod = await import('../views/LiveDashboardView.vue');
  const app = createApp({ render: () => h(mod.default as any) });
  app.use(pinia);
  app.use(router);
  const host = document.createElement('div');
  document.body.appendChild(host);
  app.mount(host);
  await settle();
  return { app, host, pinia };
}

describe('五百八十九批②：LiveDashboardView 走势卡悬浮详情接线', () => {
  beforeEach(() => {
    localStorage.clear();
    document.body.innerHTML = '';
  });

  it('pointermove → 十字线/圆点/读出层在场，读出=首采样点值+时刻；pointerleave → 全收', async () => {
    const { app, host, pinia } = await mountLive();
    try {
      const mon = useLiveMonitorStore(pinia);
      mon.qpsSeries = [3.2, 7.5, 5];
      mon.heapSeries = [10, 90];
      mon.sampleTs = [1000, 2000, 3000];
      await settle();
      /* 序列 >1 点后 SVG 与 .hc-canvas 在场（统一 HistoryChart 悬浮宿主） */
      const plots = host.querySelectorAll('.ld-charts .hc-plot');
      expect(plots.length, '五张走势卡都有图区宿主').toBe(5);
      const qpsCanvas = plots[0].querySelector('.hc-canvas') as HTMLElement;
      expect(qpsCanvas, 'QPS 卡绘图宿主在场').toBeTruthy();
      expect(qpsCanvas.querySelector('svg.hc-svg'), 'QPS 卡 SVG 在场').toBeTruthy();

      const rect = { left: 0, top: 0, width: 300, height: 88, right: 300, bottom: 88, x: 0, y: 0, toJSON: () => ({}) } as DOMRect;
      vi.spyOn(qpsCanvas, 'getBoundingClientRect').mockReturnValue(rect);

      /* clientX=0 → frac=0 → 命中首点（v=3.2，无 unit 按 fmtUnit 整数 3，时刻 HH:mm） */
      qpsCanvas.dispatchEvent(new MouseEvent('pointermove', { bubbles: true, clientX: 0, clientY: 40 }));
      await settle(4);
      const tip = qpsCanvas.querySelector('.hc-tip');
      expect(tip, '悬浮读出层在场').toBeTruthy();
      expect(tip!.textContent).toContain('QPS');
      expect(tip!.textContent).toContain('3');
      const d0 = new Date(1000);
      const hm0 = String(d0.getHours()).padStart(2, '0') + ':' + String(d0.getMinutes()).padStart(2, '0');
      expect(tip!.textContent).toContain(hm0);
      expect(fmtTime(1000)).toContain(hm0);
      expect(qpsCanvas.querySelector('.hc-xline'), '十字线在场').toBeTruthy();
      expect(qpsCanvas.querySelector('.hc-dot'), '最近点圆点在场').toBeTruthy();

      qpsCanvas.dispatchEvent(new MouseEvent('pointerleave', { bubbles: false }));
      await settle(4);
      expect(qpsCanvas.querySelector('.hc-tip'), '离开后读出层收起').toBeNull();
      expect(qpsCanvas.querySelector('.hc-xline'), '离开后十字线收起').toBeNull();

      /* pct 卡：Heap 首点 10 → 读出 10.0%（值域与单位语义随卡） */
      const heapCanvas = plots[2].querySelector('.hc-canvas') as HTMLElement;
      vi.spyOn(heapCanvas, 'getBoundingClientRect').mockReturnValue(rect);
      heapCanvas.dispatchEvent(new MouseEvent('pointermove', { bubbles: true, clientX: 0, clientY: 40 }));
      await settle(4);
      expect(heapCanvas.querySelector('.hc-tip')!.textContent).toContain('10.0%');
    } finally {
      app.unmount();
      host.remove();
    }
  });

  it('采样不足（<2 点）无 SVG 无悬浮宿主行为：进入等待占位态零读出', async () => {
    const { app, host, pinia } = await mountLive();
    try {
      const mon = useLiveMonitorStore(pinia);
      mon.qpsSeries = [3];
      await settle();
      const qpsPlot = host.querySelectorAll('.ld-charts .hc-plot')[0];
      expect(qpsPlot.querySelector('svg.hc-svg'), '点数不足 SVG 不渲染').toBeNull();
      expect(qpsPlot.querySelector('.hc-wait'), '点数不足展示等待占位').toBeTruthy();
      qpsPlot.dispatchEvent(new MouseEvent('pointermove', { bubbles: true, clientX: 0, clientY: 40 }));
      await settle(4);
      expect(qpsPlot.querySelector('.hc-tip'), '空序列 hover 零读出').toBeNull();
    } finally {
      app.unmount();
      host.remove();
    }
  });
});

/* ═══════════ ③ 源码锁：悬浮层语汇在场防回流 ═══════════ */

describe('五百八十九批③：源码锁（hc-canvas 挂接+HTML 悬浮层三件）', () => {
  it('统一图卡宿主 @pointermove/@pointerleave 接线 + hc-xline/hc-dot/hc-tip 语汇', () => {
    const c = strip(hcSrc);
    expect(c, '宿主挂 pointermove（统一进 HistoryChart）').toContain('@pointermove="onMove"');
    expect(c, '宿主挂 pointerleave（统一进 HistoryChart）').toContain('@pointerleave="onLeave"');
    expect(c, '绘图宿主容器').toContain('class="hc-canvas"');
    expect(c, '十字线件').toContain('.hc-xline');
    expect(c, '最近点圆点件').toContain('.hc-dot');
    expect(c, '读出层件').toContain('.hc-tip');
    expect(c, '读出时刻同源格式化').toContain('hmLabel(');
    expect(strip(liveSrc), '视图对比卡/Top 仍消费 sparkHoverAt 单源').toContain('sparkHoverAt');
  });
});
