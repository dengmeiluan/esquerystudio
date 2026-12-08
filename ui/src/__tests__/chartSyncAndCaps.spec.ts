import { describe, it, expect } from 'vitest';
import { createApp, h, nextTick } from 'vue';
import HistoryChart from '../components/HistoryChart.vue';
import { setChartSync, clearChartSync, getChartSync } from '../composables/useChartSync';
import { computeEsCaps, verAtLeast, parseVer } from '../utils/version';

describe('Step 4：HistoryChart 跨图联动 / 点击锁定 / P95 / 超阈 与 ES 6.8–9.x 能力矩阵', () => {
  it('computeEsCaps 准确判定 ES 6.8 / 7.10 / 8.0 / 8.11 / 8.15 / 9.0 全生态能力', () => {
    expect(parseVer('8.15.2')).toEqual([8, 15, 2]);
    expect(verAtLeast('8.11.0', '8.11')).toBe(true);
    expect(verAtLeast('8.10.9', '8.11')).toBe(false);

    const v68 = computeEsCaps('6.8.23');
    expect(v68.legacyTypes).toBe(true);
    expect(v68.sql).toBe(true);
    expect(v68.ilm).toBe(true);
    expect(v68.asyncSearch).toBe(false);
    expect(v68.esql).toBe(false);

    const v710 = computeEsCaps('7.10.2');
    expect(v710.legacyTypes).toBe(false);
    expect(v710.asyncSearch).toBe(true);
    expect(v710.pit).toBe(true);
    expect(v710.dataStreams).toBe(true);
    expect(v710.runtimeFields).toBe(false);
    expect(v710.knn).toBe(false);

    const v811 = computeEsCaps('8.11.3');
    expect(v811.knn).toBe(true);
    expect(v811.rrf).toBe(true);
    expect(v811.esql).toBe(true);
    expect(v811.semanticText).toBe(false);

    const v90 = computeEsCaps('9.0.0');
    expect(v90.esql).toBe(true);
    expect(v90.semanticText).toBe(true);
    expect(v90.rrf).toBe(true);
    expect(v90.legacyTypes).toBe(false);
  });

  it('HistoryChart 支持跨图同步十字线、点击锁定/Esc 解锁、P95、趋势 Delta 与超阈高亮', async () => {
    const base = Date.UTC(2026, 10, 1, 12, 0, 0);
    const pts = [40, 50, 62, 74, 86].map((v, i) => ({ t: base + i * 10_000, v }));
    const host = document.createElement('div');
    document.body.appendChild(host);
    const app = createApp({
      render: () => h('div', [
        h(HistoryChart, {
          title: 'Heap 使用率',
          unit: '%',
          card: true,
          threshold: 80,
          syncGroup: 'test-sync-grp',
          series: [{ name: 'Heap', points: pts }],
        }),
        h(HistoryChart, {
          title: 'CPU 使用率',
          unit: '%',
          card: true,
          syncGroup: 'test-sync-grp',
          series: [{ name: 'CPU', points: pts.map(p => ({ t: p.t, v: p.v * 0.5 })) }],
        }),
      ]),
    });
    try {
      app.mount(host);
      await nextTick();

      const cards = host.querySelectorAll('.hc');
      expect(cards).toHaveLength(2);
      expect(cards[0]!.classList.contains('hc-breach')).toBe(true);
      expect(cards[0]!.textContent).toContain('P95');
      expect(cards[0]!.textContent).toContain('超阈');
      expect(cards[0]!.textContent).toContain('▲ +');

      /* 模拟同组兄弟图触发跨图同步 */
      setChartSync('test-sync-grp', 'external-peer', base + 20_000, 0.5);
      await nextTick();
      expect(getChartSync('test-sync-grp')?.frac).toBe(0.5);
      expect(cards[1]!.querySelector('.hc-xline.synced')).toBeTruthy();
      expect(cards[1]!.querySelector('.hc-sync-badge')).toBeTruthy();

      clearChartSync('test-sync-grp', 'external-peer');
      await nextTick();
      expect(cards[1]!.querySelector('.hc-xline.synced')).toBeFalsy();

      /* 模拟键盘聚焦 + Esc 正常交互 */
      const canvas0 = cards[0]!.querySelector('.hc-canvas') as HTMLElement;
      canvas0.dispatchEvent(new FocusEvent('focus'));
      await nextTick();
      expect(cards[0]!.querySelector('.hc-tip')).toBeTruthy();
      canvas0.click();
      await nextTick();
      expect(cards[0]!.classList.contains('hc-pinned')).toBe(true);
      expect(cards[0]!.textContent).toContain('已锁定');

      canvas0.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      await nextTick();
      expect(cards[0]!.classList.contains('hc-pinned')).toBe(false);

      /* Wave 3：阈值警示带 + CSV 导出钮在场 */
      expect(cards[0]!.querySelector('rect.hc-thband')).toBeTruthy();
      expect(cards[0]!.querySelector('.hc-export')).toBeTruthy();
    } finally {
      clearChartSync('test-sync-grp', 'external-peer');
      app.unmount();
      host.remove();
    }
  });

  it('Wave 3：HistoryChart 图例支持 Shift+点击 / 双击独奏隔离与全部显示恢复', async () => {
    const base = Date.UTC(2026, 10, 1, 12, 0, 0);
    const mk = (name: string, mult: number) => ({
      name,
      points: [10, 20, 30].map((v, i) => ({ t: base + i * 60_000, v: v * mult })),
    });
    const host = document.createElement('div');
    document.body.appendChild(host);
    const app = createApp({
      render: () => h(HistoryChart, {
        title: '多集群 QPS',
        series: [mk('cluster-a', 1), mk('cluster-b', 2), mk('cluster-c', 3)],
      }),
    });
    try {
      app.mount(host);
      await nextTick();
      const chips = () => [...host.querySelectorAll('.hc-chip')] as HTMLButtonElement[];
      expect(chips()).toHaveLength(3);
      expect(host.querySelector('.hc-reset')).toBeNull();

      /* Shift+Click 独奏第一条序列 */
      chips()[0]!.dispatchEvent(new MouseEvent('click', { bubbles: true, shiftKey: true }));
      await nextTick();
      expect(chips()[0]!.classList.contains('off')).toBe(false);
      expect(chips()[1]!.classList.contains('off')).toBe(true);
      expect(chips()[2]!.classList.contains('off')).toBe(true);
      const resetBtn = host.querySelector('.hc-reset') as HTMLButtonElement;
      expect(resetBtn).toBeTruthy();
      expect(resetBtn.textContent).toContain('全部显示');

      /* 点击全部显示恢复所有序列 */
      resetBtn.click();
      await nextTick();
      expect(chips().every(c => !c.classList.contains('off'))).toBe(true);
      expect(host.querySelector('.hc-reset')).toBeNull();
    } finally {
      app.unmount();
      host.remove();
    }
  });
});
