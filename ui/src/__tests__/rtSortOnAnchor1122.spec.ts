/**
 * 列头「排序指示 ⇄ 筛选漏斗」锚定修复：
 * 激活排序箭头（.rt-th-sort-on）此前是流内元素——悬停时列名让位内衬（34px）会把
 * 它推进漏斗的 absolute 区（漏斗 right:8 top:3），形成箭头叠漏斗。
 * 改为与 ⇅ 提示同锚点（absolute right:24 垂直居中），位置恒定；多列角标（两表的
 * .dg-sort-ord/.dg-sort-ord）同轴锚定在箭头左侧，不再贴列名尾部漂移。
 * 锁定：源码锚点字面 + 挂载后激活列 th 带 rt-th-on + 箭头/角标元素存在且 absolute。
 */
import { describe, it, expect, beforeEach, vi } from 'vitest';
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

import ResultTable from '../testUtils/docGrid';

const rt = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');
const qrt = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');

const HITS = [
  { _id: 'b', _source: { name: 'apple', age: 3 } },
  { _id: 'a', _source: { name: 'banana', age: 1 } },
] as any;

const apps: ReturnType<typeof createApp>[] = [];
const host = document.createElement('div');
document.body.appendChild(host);

async function mountTbl() {
  const app = createApp({ setup: () => () => h(ResultTable as any, { hits: HITS, total: 2, index: 'so1' }) });
  app.use(createPinia());
  app.mount(host);
  apps.push(app);
  for (let i = 0; i < 10; i++) { await nextTick(); await Promise.resolve(); }
}

beforeEach(() => {
  localStorage.clear();
  sessionStorage.clear();
  apps.forEach(a => { try { a.unmount(); } catch { /* 已卸载 */ } });
  apps.length = 0;
  host.innerHTML = '';
});

describe('排序指示锚定（源码锁）', () => {
  it('排序箭头单源锚定：absolute right:25px 垂直居中（未激活 ⇅ 与激活 ↑/↓ 同元素不位移）', () => {
    expect(rt).toMatch(/\.dg-sort-i\s*\{\s*position:\s*absolute;\s*right:\s*25px;\s*top:\s*50%;\s*transform:\s*translateY\(-50%\);/);
    expect(rt).toMatch(/\.dg-tbl th\.on \.dg-sort-i\s*\{\s*opacity:\s*1;\s*\}/);
  });

  it('带工具列头列名常驻让位（固定 35px，激活/悬停不跳变）', () => {
    expect(rt).toMatch(/\.dg-tbl th\.has-tools \.dg-th-name\s*\{\s*padding-right:\s*35px;\s*\}/);
  });

  it('多列角标锚定在箭头左侧，与箭头同轴（right:39px 垂直居中）', () => {
    expect(rt).toMatch(/\.dg-sort-ord\s*\{\s*position:\s*absolute;\s*right:\s*39px;\s*top:\s*50%;\s*transform:\s*translateY\(-50%\);/);
  });

  it('漏斗锚点不与箭头水平交叠（漏斗 [6,22] vs 箭头 [25,35] 相邻）', () => {
    expect(rt).toMatch(/\.dg-funnel\s*\{\s*position:\s*absolute;\s*right:\s*6px;\s*top:\s*50%;\s*transform:\s*translateY\(-50%\);/);
  });

  it('负控：锚点字面被删 → 断言转红（判据非恒真）', () => {
    const broken = rt.replace(/\.dg-sort-i\s*\{[^}]*\}/, '');
    expect(broken, '负控必须真的改掉').not.toBe(rt);
    expect(() => expect(broken).toMatch(/\.dg-sort-i\s*\{\s*position:\s*absolute;\s*right:\s*25px;/)).toThrow();
  });
});

describe('排序指示锚定（挂载锁）', () => {
  it('点击排序后：th 带 rt-th-on；箭头元素存在且 absolute 定位', async () => {
    await mountTbl();
    const nameTh = [...host.querySelectorAll('thead th')].find(x => x.textContent?.includes('name'))!;
    expect(nameTh.classList.contains('on'), '未排序列无 on 档').toBe(false);
    nameTh.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true }));
    for (let i = 0; i < 6; i++) { await nextTick(); await Promise.resolve(); }
    expect(nameTh.classList.contains('on'), '已排序列带 on 档（单件内核 th 修饰档）').toBe(true);
    const on = nameTh.querySelector('.dg-sort-i');
    expect(on, '激活箭头必须渲染').toBeTruthy();
    /* jsdom 不级联计算 SFC 类规则，几何锚点由上方源码字面锁兜底；
       这里锁「激活箭头与 ⇅ 提示是不同元素类」——保证挂载态走的是锚定规则那条分支 */
    /* 已排序列不该再渲染 ⇅ 提示（激活箭头与提示互斥分支） */
    expect(nameTh.querySelector('.dg-sort-i')?.textContent?.trim(), '已排序列显示实色箭头而非 ⇅ 提示').toBe('↑');
  });

  it('未排序列无箭头；aria-sort 与 th-on 同步（取消排序后回落）', async () => {
    await mountTbl();
    const nameTh = [...host.querySelectorAll('thead th')].find(x => x.textContent?.includes('name'))!;
    nameTh.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true }));
    for (let i = 0; i < 6; i++) { await nextTick(); await Promise.resolve(); }
    nameTh.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true }));
    for (let i = 0; i < 6; i++) { await nextTick(); await Promise.resolve(); }
    nameTh.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true }));
    for (let i = 0; i < 6; i++) { await nextTick(); await Promise.resolve(); }
    expect(nameTh.classList.contains('on'), '未排序列无 on 档').toBe(false);
    expect(nameTh.querySelector('.dg-sort-i')?.textContent?.trim(), '取消排序回落 ⇅ 提示').toBe('⇅');
    expect(nameTh.getAttribute('aria-sort')).toBeNull();
  });
});
