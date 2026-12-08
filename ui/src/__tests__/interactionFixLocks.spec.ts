/**
 * 合并件交互修复行为锁（本批收尾）：每处修复至少一条产品行为断言——
 * 1) doc 档每行只有一个展开钮（操作列）；矩阵档行尾一颗——同一动作不重复；
 * 2) doc 档 Esc 清行勾选并回落提示条（原 RT 语义）；
 * 3) JSON 导出按列名映射（doc 档整文档 {_id, ..._source}，不再按矩阵列位）。
 * 挂载样板照抄 rowNavActions（裸 createApp + pinia + api mock）。
 */
import { describe, it, expect, beforeEach, vi } from 'vitest';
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

import ResultTable from '../testUtils/docGrid';
import QueryResultTable from '../testUtils/matrixGrid';

const HITS = [
  { _id: 'a', _source: { name: 'banana', age: 2 } },
  { _id: 'b', _source: { name: 'apple', age: 3 } },
] as any;

const apps: ReturnType<typeof createApp>[] = [];
const host = document.createElement('div');
document.body.appendChild(host);

const tick = async (n = 8) => { for (let i = 0; i < n; i++) { await nextTick(); await Promise.resolve(); } };

async function mountTbl(comp: any, props: Record<string, any>) {
  const app = createApp({ setup: () => () => h(comp as any, props) });
  app.use(createPinia());
  app.mount(host);
  apps.push(app);
  await tick();
}

beforeEach(() => {
  localStorage.clear();
  sessionStorage.clear();
  apps.forEach(a => { try { a.unmount(); } catch { /* 已卸载 */ } });
  apps.length = 0;
  host.innerHTML = '';
});

const dataRows = () => [...host.querySelectorAll('tbody tr')].filter(tr => tr.querySelector('td.dg-cell, td.dg-cell')) as HTMLElement[];

describe('行展开钮唯一（同一动作不重复）', () => {
  it('doc 档每行只有 1 颗展开钮（操作列），点击后出 dg-expand 行', async () => {
    await mountTbl(ResultTable, { hits: HITS, total: 2, index: 'fx1' });
    const rows = dataRows();
    expect(rows.length).toBe(2);
    for (const tr of rows) {
      const btns = [...tr.querySelectorAll('[aria-label="展开此行详情"]')] as HTMLElement[];
      expect(btns.length, 'doc 行展开钮应唯一').toBe(1);
    }
    (rows[0].querySelector('[aria-label="展开此行详情"]') as HTMLElement).click();
    await tick(6);
    expect(host.querySelector('tbody tr.dg-expand'), '展开行应出现').toBeTruthy();
  });

  it('矩阵档每行同样只有 1 颗展开钮（行尾格）', async () => {
    await mountTbl(QueryResultTable, { cols: ['name', 'age'], rows: [['banana', 2], ['apple', 3]], storageKey: 'fx2' });
    for (const tr of dataRows()) {
      const btns = [...tr.querySelectorAll('[aria-label="展开此行详情"]')] as HTMLElement[];
      expect(btns.length, '矩阵行展开钮应唯一').toBe(1);
    }
  });
});

describe('Esc 清行勾选（原 RT 语义）', () => {
  it('勾选一行 → 状态栏显示已选 → Esc 清勾选并回落提示', async () => {
    await mountTbl(ResultTable, { hits: HITS, total: 2, index: 'fx3' });
    const box = host.querySelector('tbody td.dg-chk [role="checkbox"]') as HTMLElement;
    box.click();
    await tick(6);
    expect(box.getAttribute('aria-checked')).toBe('true');
    expect((host.querySelector('.dg-status') as HTMLElement).textContent).toContain('已选 1 行');
    (host.querySelector('.dg') as HTMLElement).dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }));
    await tick(6);
    expect(box.getAttribute('aria-checked'), 'Esc 后勾选被清除').toBe('false');
    expect((host.querySelector('.dg-status') as HTMLElement).textContent, '已选徽标回落').not.toContain('已选 1 行');
  });
});

describe('JSON 导出按列名映射', () => {
  it('doc 档导出的每条=整文档 {_id, ..._source}（列名语义，与列位无关）', async () => {
    const mod = await import('../utils/format');
    const dl = vi.spyOn(mod, 'downloadText').mockImplementation(() => {});
    await mountTbl(ResultTable, { hits: HITS, total: 2, index: 'fx4' });
    (host.querySelector('[aria-label^="导出当前视图（"]') as HTMLElement).click();
    await tick(6);
    (document.querySelector('[aria-label="导出当前视图 JSON"]') as HTMLElement).click();
    await tick(6);
    const [name, content] = dl.mock.calls[dl.mock.calls.length - 1] as any[];
    expect(String(name)).toMatch(/\.json$/);
    const docs = JSON.parse(String(content));
    expect(docs[0]).toEqual({ _id: 'a', name: 'banana', age: 2 });
    expect(docs[1]).toEqual({ _id: 'b', name: 'apple', age: 3 });
    dl.mockRestore();
  });
});
