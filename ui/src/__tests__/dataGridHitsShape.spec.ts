/**
 * 外部 hits 形状归一回归锁（2026-12-02 实报：
 * `TypeError: object is not iterable` @ DataGrid 列推导、
 * `TypeError: (t || []) is not iterable` @ histField 值收集）。
 *
 * 实报来源：调用方把 ES 原始 `hits` 包装体（{ total, max_score, hits: [...] }）
 * 直接传给 DataGrid/AltHitsViews/analyzeHistFields。渲染链只吃数组，
 * 统一在组件边界用 collections.asList 解包（buckets / hits / hits.hits 判别顺序单源）。
 */
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { createApp, h, nextTick } from 'vue';
import { createPinia } from 'pinia';

vi.mock('../api', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../api')>();
  return {
    ...actual,
    api: {
      ...actual.api,
      overview: () => Promise.resolve({}),
      clusterHealth: () => Promise.resolve({}),
      clusterIndices: () => Promise.resolve([]),
      setup: { ...actual.api.setup, status: () => Promise.resolve({ bound: true, mode: 'x', endpoint: null, appName: 't', hostVisible: true }) },
    },
  };
});

import DataGrid from '../components/DataGrid.vue';
import AltHitsViews from '../components/AltHitsViews.vue';
import { analyzeHistFields } from '../utils/histField';

const flush = async (n = 24) => { for (let i = 0; i < n; i++) { await nextTick(); await Promise.resolve(); } };

const HIT = { _id: 'a', _index: 'idx', _score: 1, _source: { name: 'alpha', n: 1 } };
const WRAP = { total: 1, max_score: 1, hits: [HIT] };

const apps: ReturnType<typeof createApp>[] = [];
function mount(comp: any, props: Record<string, any>) {
  const host = document.createElement('div');
  document.body.appendChild(host);
  const onError = vi.fn();
  const app = createApp({ render: () => h(comp, props) });
  app.config.errorHandler = onError;
  app.config.warnHandler = () => {};
  app.use(createPinia());
  app.mount(host);
  apps.push(app);
  return { host, onError };
}

beforeEach(() => { localStorage.clear(); });
afterEach(() => {
  apps.forEach(a => { try { a.unmount(); } catch { /* noop */ } });
  apps.length = 0;
  document.body.innerHTML = '';
});

describe('外部 hits 包装体归一', () => {
  it('DataGrid：传 { total, hits: [...] } 也能推导列并渲染（不再 object is not iterable）', async () => {
    const { host, onError } = mount(DataGrid, { hits: WRAP });
    await flush();
    expect(onError, 'errorHandler 不得被调用').not.toHaveBeenCalled();
    expect(host.textContent, '命中值必须真实渲染').toContain('alpha');
  });

  it('AltHitsViews 卡片档：包装体同样归一（卡片渲染出来）', async () => {
    const { host, onError } = mount(AltHitsViews, { view: 'cards', hits: WRAP });
    await flush();
    expect(onError).not.toHaveBeenCalled();
    expect(host.textContent).toContain('alpha');
  });

  it('IndexHub 入口归一：docsHits 与 qryResp.hits 在赋值处 asList（裸响应直存会 (hits||[]).map 崩）', () => {
    const ih = readFileSync(join(__dirname, '../views/IndexHubView.vue'), 'utf-8');
    expect(ih).toContain('docsHits.value = asList<SearchHit>(r.hits);');
    expect(ih).toContain('hits: asList<SearchHit>(r.hits), totalGte:');
  });

  it('analyzeHistFields：包装体命中可参与字段诊断（不再 (t || []) is not iterable）', () => {
    const { candidates } = analyzeHistFields(
      [{ path: 'name', type: 'keyword' }],
      { total: 2, hits: [{ _source: { name: 'x' } }, { _source: { name: 'y' } }] } as any,
    );
    expect(candidates.some(c => c.path === 'name')).toBe(true);
  });
});
