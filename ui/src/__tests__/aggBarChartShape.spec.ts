/**
 * 桶形态归一回归锁（collections.asList 落地配套）。
 *
 * ① 非数组 buckets（`{ buckets: {} }` / null 这类外部脏形状）不得让渲染链抛错：
 *    必须落到空态，且 Vue 全局 errorHandler 一次都不被调用。
 *    归一若失效（asList 判别顺序写反、或模板仍判原始 buckets），首条即红。
 * ② 纯毫秒 date 桶（无 key_as_string）的刻度必须走日期短标签，不能直出 13 位 epoch。
 *    判据落在渲染出的 .agg-x-t 文本上，不断言 tickLabel 返回值——函数改名不假绿。
 *
 * 负控自证：把 AggBarChart 模板的 v-if 从 bars.length 改回 buckets.length，① 必红。
 */
import { describe, it, expect, afterEach, vi } from 'vitest';
import { createApp, h, nextTick } from 'vue';
import AggBarChart from '../components/AggBarChart.vue';

const tick = async (n = 10) => { for (let i = 0; i < n; i++) { await nextTick(); await Promise.resolve(); } };
const apps: ReturnType<typeof createApp>[] = [];
const host = document.createElement('div');
document.body.appendChild(host);

/** 挂载前给宿主 clientWidth 打桩（happy-dom 无布局引擎，measureW 读不到真宽）——与 histAxis1319 同款。 */
function mount(buckets: any, width = 600) {
  host.style.width = width + 'px';
  vi.spyOn(HTMLElement.prototype, 'clientWidth', 'get').mockReturnValue(width);
  const onError = vi.fn();
  const app = createApp({ setup: () => () => h(AggBarChart as any, { buckets, height: 80 }) });
  app.config.errorHandler = onError;
  app.config.warnHandler = () => {};
  app.mount(host);
  apps.push(app);
  return { onError, root: host.querySelector('.agg-chart') as HTMLElement | null };
}

const labels = () => [...document.querySelectorAll('.agg-x-t')].map(e => (e.textContent || '').trim());

afterEach(() => {
  apps.forEach(a => { try { a.unmount(); } catch { /* noop */ } });
  apps.length = 0;
  host.innerHTML = '';
  vi.restoreAllMocks();
});

describe('AggBarChart 外部桶形状归一', () => {
  it('① 桶非数组（{ buckets: {} }）：落空态、不抛错、errorHandler 零调用', async () => {
    const { onError, root } = mount({ buckets: {} });
    await tick();
    expect(onError, 'errorHandler 不得被调用').not.toHaveBeenCalled();
    expect(root, '图表根节点仍在（不是整块崩掉）').toBeTruthy();
    /* 判据不能用 querySelector('svg')：空态 EmptyState 的图标本身就是 svg，会误命中。
       图表专属结构是柱体 .agg-bar 与刻度条 .agg-x。 */
    expect(host.querySelectorAll('.agg-bar').length, '非数组桶不得画出任何柱体').toBe(0);
    expect(host.querySelector('.agg-x'), '非数组桶不得渲染刻度条').toBeNull();
    expect(host.textContent, '必须给空态文案').toContain('无直方图数据');
  });

  it('①-b null 桶同样落空态、不抛错', async () => {
    const { onError } = mount(null);
    await tick();
    expect(onError).not.toHaveBeenCalled();
    expect(host.querySelectorAll('.agg-bar').length).toBe(0);
    expect(host.textContent).toContain('无直方图数据');
  });

  it('② 纯毫秒 date 桶（无 key_as_string）：刻度出日期，不出 13 位 epoch', async () => {
    /* 1700000000000 ≈ 2023-11-15，三个连续日界桶；无 key_as_string，走 key 数量级判别 */
    const buckets = [1700000000000, 1700086400000, 1700172800000].map(k => ({ key: k, doc_count: 2 }));
    mount(buckets);
    await tick();
    const ls = labels();
    expect(ls.length, '必须有刻度').toBeGreaterThanOrEqual(2);
    for (const t of ls) {
      expect(t, `刻度「${t}」不得是 13 位 epoch`).not.toMatch(/^\d{13}$/);
      expect(t, `刻度「${t}」应为 MM-DD 或 YYYY-MM-DD`).toMatch(/^(\d{2}-\d{2}|\d{4}-\d{2}-\d{2})$/);
    }
  });
});
