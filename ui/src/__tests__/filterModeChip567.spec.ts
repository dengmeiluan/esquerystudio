/**
 * 五百六十七批件③：RT ColFilterPopover 换内建 filterMode chip（565 批件③ QRT 半边的
 * RT 对称件）。563 已交付：ColFilterPopover 内建组合档 chip（可选 filterMode prop +
 * toggle-filter-mode emit，kernelFilterOrMode563 已锁；QRT 半边接线锁 filterModeChip565）；
 * 未接线证据：RT 弹层仍走默认槽手搓钮（<button class="dg-fmode mono">组合：…</button>
 * 注入 cfp-acts 行）。
 * ：RT 默认槽手搓钮退役，改 popover 传 :filter-mode="filterModeLive"
 * +@toggle-filter-mode="toggleFilterMode"（内建 chip，cfp-hd 头部渲染）。
 * ⚠filterModeToggle561 行为锚同串（「组合：X」/aria/title 同语汇）——语义等价迁移不删锁：
 * 弹层钮文本与翻转行为不变，561 断言应原样通过（复跑验证）。.dg-fmode 样式保留
 * （TableFilteredHint 提示行第二注入位同消费，非孤儿）。
 * 锁定：
 * 1) 源码锁：RT 不再含手搓槽钮字面（aria/title 两个手搓档独有串缺席）；
 * 2) 源码锁：popover 接线 prop/emit 在场；
 * 3) 行为：开弹层出 .cfp-fmode 内建 chip「组合：AND」，点击翻转 OR、提示行钮同步
 *    （561 第二注入位行为锚等价复验）；Esc 关层档位保持；
 * 4) 缺省（未开弹层）零渲染：无 .cfp/.cfp-fmode。
 */
import { describe, it, expect, beforeEach } from 'vitest';
import { createApp, h, nextTick } from 'vue';
import { createPinia } from 'pinia';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import ResultTable from '../testUtils/docGrid';

const rt = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');

const FHITS = [
  { _id: '1', _source: { name: 'banana', age: 2 } },
  { _id: '2', _source: { name: 'apple', age: 3 } },
] as any;

const apps: ReturnType<typeof createApp>[] = [];
const host = document.createElement('div');
document.body.appendChild(host);

const tick = async (n = 8) => { for (let i = 0; i < n; i++) { await nextTick(); await Promise.resolve(); } };

async function mountTbl(props: Record<string, any>) {
  const app = createApp({ setup: () => () => h(ResultTable as any, props) });
  app.use(createPinia());
  app.mount(host);
  apps.push(app);
  await tick();
}

const funnelOf = (label: string) =>
  [...host.querySelectorAll<HTMLButtonElement>('thead .dg-funnel')]
    .find(b => b.getAttribute('aria-label') === label);

beforeEach(() => {
  localStorage.clear();
  sessionStorage.clear();
  apps.forEach(a => { try { a.unmount(); } catch { /* 已卸载 */ } });
  apps.length = 0;
  host.innerHTML = '';
  document.querySelectorAll('.cfp, .cfp-mask').forEach(e => e.remove());
});

describe('五百六十七批件③：RT ColFilterPopover 内建 filterMode chip', () => {
  it('源码锁：手搓槽钮字面退役 + popover 接线 prop/emit 在场', () => {
    /* 统一重构后 TableFilteredHint 已内联至 DataGrid 工具行，负锁精确限定在 ColFilterPopover 区块：
       必须自闭合零手搓槽钮，走 563 内建 chip 接线 */
    const start = rt.indexOf('<ColFilterPopover');
    expect(start, 'ColFilterPopover 接线必须在场').toBeGreaterThan(-1);
    const popBlock = rt.slice(start, rt.indexOf('/>', start) + 2);
    expect(rt, 'ColFilterPopover 不得再有闭合槽体').not.toContain('</ColFilterPopover>');
    expect(popBlock, '弹层不手搓「组合：」槽钮').not.toContain('组合：');
    /* 563 内建 chip 接线 */
    expect(popBlock).toContain(':filter-mode="filterModeLive"');
    expect(popBlock).toContain('@toggle-filter-mode="toggleFilterMode"');
  });

  it('行为：内建 chip「组合：AND」点击翻转 OR，提示行同步；Esc 关层档位保持', async () => {
    await mountTbl({ hits: FHITS, total: 3, index: 'fmc567' });
    /* 先激活一列筛选（提示行 dg-filtered 仅在有生效筛选时渲染，561 同流程） */
    funnelOf('筛选 name 列')!.click(); await tick(4);
    (document.querySelector('.cfp-row .n-checkbox') as HTMLElement).click(); /* 控件升级随迁：NCheckbox 点击根元素 */
    await tick(6);
    funnelOf('筛选 age 列')!.click(); await tick(4);
    const chip = document.querySelector('.cfp .cfp-fmode') as HTMLElement;
    expect(chip, '内建 chip 在弹层头部渲染').toBeTruthy();
    expect(chip.textContent?.trim()).toBe('组合：AND');
    chip.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    await tick(6);
    expect(chip.textContent?.trim(), 'chip 就地翻转 OR').toBe('组合：OR');
    expect((host.querySelector('.dg-filtered .dg-fmode') as HTMLElement).textContent?.trim(), '提示行钮同步').toBe('OR');
    (document.querySelector('.cfp-mask') as HTMLElement).dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await tick(4);
    expect(document.querySelector('.cfp'), '弹层已关').toBeNull();
    expect((host.querySelector('.dg-filtered .dg-fmode') as HTMLElement).textContent?.trim(), '档位保持').toBe('OR');
  });

  it('缺省（未开弹层）零渲染：无 .cfp/.cfp-fmode', async () => {
    await mountTbl({ hits: FHITS, total: 3, index: 'fmc567b' });
    expect(document.querySelector('.cfp'), '未开弹层无弹层').toBeNull();
    expect(document.querySelector('.cfp-fmode'), '未开弹层无 chip').toBeNull();
  });
});
