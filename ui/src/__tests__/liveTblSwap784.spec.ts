/**
 * 七百八十四批：表格内核 .tbl 改用（782 稿决议表「下批候选」落地——监控屏三表
 * Top 索引/告警历史/慢请求 挂全站 `tbl zebra` 类，免费得 hover 高亮/斑马纹/sticky
 * 表头〔表头底色分层〕；视觉变化=决议表预审预期收益，独立批走查=probe-784）。
 *
 * 改用语义分工：
 *   - 表格语言源=theme.css `.tbl` 族（表体 fs-sm/表头 fs-xs 600/sticky top:0 bg2/
 *     hover 高亮/`.zebra` 斑马/圆角表头）——起 `.tbl` 有实时监控三表 live 消费面
 *     （既有消费=AdhocRebuild 两表+MappingFieldTree）；
 *   - 本域 scoped 只保留差异化语言：紧凑密度（th/td 3px——监控页高密度不漂移）+
 *     nowrap 语义（URI/长值不折行，msg 列回开）；
 *   - scoped 基底规则（width/border-collapse/fs-sm 与 `.tbl` 逐值同）随改用整删
 *     （冗余；782 Z3 的 token 化语言移交 `.tbl` 承载）。
 *
 * 看守面：
 *   ① 三表挂载恰 3（`class="tbl zebra ld-hist-hist-t"`，DOM 锚 ld-hist-hist-t 保留）；
 *   ② scoped 基底单选择器形态不得回流（783-C1 口径=按选择器形态锁，非类名子串）；
 *   ③ 密度+msg 规则保留（改用不丢监控页密度/nowrap 语言）；
 *   ④ theme.css `.tbl` 族四正向锚（防后续批误删——改用批起是 live 依赖）；
 *   ⑤ 挂载级：面板展开后 table.tbl.zebra 真渲染（非纯文本锁；慢请求面板在
 *     canAuditAll 权限门内=源码锁① 覆盖，挂载面覆盖恒渲染的两面）。
 */
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { createApp, h, nextTick } from 'vue';
import { createPinia, setActivePinia } from 'pinia';
import { createRouter, createMemoryHistory } from 'vue-router';
import { useLiveMonitorStore } from '../stores/liveMonitor';

const liveSrc = readFileSync(join(__dirname, '../views/LiveDashboardView.vue'), 'utf-8');
const themeCss = readFileSync(join(__dirname, '../theme.css'), 'utf-8');
const strip = (s: string) => s.replace(/\/\*[\s\S]*?\*\//g, ' ').replace(/<!--[\s\S]*?-->/g, ' ');

vi.mock('../api', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../api')>();
  const anyCall: any = new Proxy(function () { return Promise.resolve(null); }, {
    get(_t, p) {
      if (p === 'then' || typeof p === 'symbol') return undefined;
      return anyCall;
    },
    apply() { return Promise.resolve(null); },
  });
  /* 告警历史 seed 两条（不同集群/指标）：供统一件 mini 检索的过滤断言用。 */
  const alertRecords = [
    { timestamp: 1000, connId: 'c1', connName: 'prod-a', level: 'WARN', metric: 'cpu', value: 90, threshold: 80, recovered: false, message: 'heap high' },
    { timestamp: 2000, connId: 'c2', connName: 'prod-b', level: 'CRIT', metric: 'disk', value: 99, threshold: 90, recovered: true, message: 'disk full' },
  ];
  const metricRecords = [
    { timestamp: 1000, connName: 'prod-a', qps: 10, indexRate: 5, heapUsedPct: 40, cpuPct: 20, diskUsedPct: 50 },
  ];
  const topRecords = [
    { index: 'orders-v1', qps: 12, idxRate: 5, storeMb: 100 },
  ];
  const proxied = new Proxy({}, {
    get: (_t, p) => (p === 'monitorAlerts'
      ? () => Promise.resolve({ records: alertRecords })
      : p === 'monitorMetrics'
        ? () => Promise.resolve({ records: metricRecords })
        : p === 'monitorTopIndexes'
          ? () => Promise.resolve({ records: topRecords })
          : anyCall),
  });
  return { ...actual, api: proxied };
});

async function settle(n = 14) {
  for (let i = 0; i < n; i++) { await nextTick(); await Promise.resolve(); }
}

async function mountLive() {
  location.hash = '#/';
  const pinia = createPinia();
  setActivePinia(pinia);
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/', component: { template: '<div/>' } }] });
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

function seed(mon: ReturnType<typeof useLiveMonitorStore>) {
  mon.nodes = [{ nodeId: 'd1', name: 'node-d-01', roles: ['data'], heapPct: 60, cpuPct: 20, diskTotal: 1000, diskFree: 300, queryTotal: 100, indexTotal: 40 }];
  mon.nodeSeries = { 'node-d-01': { heap: [60, 61], cpu: [20, 21], disk: [70, 71], qps: [1, 2], idx: [3, 4] } };
  mon.sampleTs = [1000, 2000];
  mon.qpsSeries = [10, 12]; mon.indexRateSeries = [4, 5]; mon.heapSeries = [60, 61]; mon.cpuSeries = [20, 21]; mon.diskSeries = [70, 71];
}

let app: ReturnType<typeof createApp> | null = null;
let hostEl: HTMLElement | null = null;
beforeEach(async () => {
  localStorage.clear();
  document.body.innerHTML = '';
  const m = await mountLive();
  app = m.app; hostEl = m.host;
  seed(useLiveMonitorStore(m.pinia));
  await settle();
});
afterEach(() => { app?.unmount(); hostEl?.remove(); app = null; hostEl = null; });

describe('784：三表 .tbl 改用（源码锁）', () => {
  it('监控四表挂 `tbl zebra`（Top 索引/告警历史/慢请求/节点水位），旧裸类形态退役', () => {
    const t = strip(liveSrc);
    /* 统一化：监控四主表（Top 索引/慢请求/告警历史/节点水位）均升级为声明式
       <DataGrid mode="mini" zebra ... table-class="ld-hist-hist-t">，旧裸 table 标签形态双向禁止回流。 */
    const grids = t.match(/<DataGrid\b[^>]*>/g) || [];
    const mainGrids = grids.filter(g => g.includes('mode="mini"') && /\bzebra\b/.test(g) && g.includes('table-class="ld-hist-hist-t"'));
    const topTblGrids = mainGrids.filter(g => g.includes(`v-if="topView === 'table'"`));
    const steadyGrids = mainGrids.filter(g => !g.includes(`v-if="topView === 'table'"`));
    expect(steadyGrids.length, '恒驻改用形态（告警历史/慢请求/节点水位）恰 3+Top 表格视图条件面').toBe(3);
    expect(topTblGrids.length, 'Top 表格视图条件面恰 1').toBe(1);
    expect(t, '旧裸类 table 形态不得回流').not.toContain('<table class="ld-hist-hist-t">');
    expect(t, '旧裸 table 标签形态不得回流').not.toContain('<table class="tbl zebra ld-hist-hist-t">');
  });

  it('scoped 基底规则整删（与 .tbl 逐值同=冗余；字号语言源移交 theme.css .tbl）', () => {
    const t = strip(liveSrc);
    /* 783-C1 口径：按选择器形态锁——`.ld-hist-hist-t {` 单选择器整块形态；
       th,td 复合形态与 .ld-hist-hist-msg 后代形态是保留件，不命中 */
    expect(t, 'scoped 基底单选择器形态不得回流').not.toMatch(/\.ld-hist-hist-t \{[^}]*\}/);
  });

  it('密度+nowrap 语义保留（改用不丢监控页高密度语言）', () => {
    const t = strip(liveSrc);
    /* 1085：改用 MiniTable 后 th 在统一件内部，密度规则经 :deep 穿透（口径不变） */
    expect(t, 'th/td 紧凑密度规则在场').toMatch(/:deep\(\.ld-hist-hist-t th\), :deep\(\.ld-hist-hist-t td\) \{[^}]*padding: 3px var\(--sp-2\);[^}]*white-space: nowrap; \}/);
    expect(t, 'msg 列回开规则在场').toMatch(/\.ld-hist-hist-t \.ld-hist-hist-msg \{ white-space: normal; \}/);
  });
});

describe('784：theme.css .tbl 族正向锚（改用批起是 live 依赖，防误删）', () => {
  it('基底+sticky 表头+hover 高亮+斑马纹四件全在场', () => {
    const css = strip(themeCss);
    expect(css, '基底（表体 fs-sm 字号语言源）').toMatch(/\.tbl \{ width: 100%; border-collapse: collapse; font-size: var\(--fs-sm\); \}/);
    expect(css, '表头 sticky（免费三件之一）').toMatch(/\.tbl th \{[^}]*position: sticky; top: 0;/);
    expect(css, '行 hover 高亮（免费三件之二）').toMatch(/\.tbl tbody tr:hover \{ background: var\(--bg2\); box-shadow: inset 3px 0 0 var\(--ac-hi\); \}/);
    /* 七百八十七批锁同步更新：786 刀B 将斑马底换 --tbl-zebra token（比旧 hl-soft 深一档）
       时漏同步更新本正则——与 semanticTier531 fmtNum 同族 786 遗留锁碎，787 基线归因补账 */
    expect(css, '斑马纹（免费三件之三）').toMatch(/\.tbl\.zebra tbody tr:nth-child\(even\) \{ background: var\(--tbl-zebra\); \}/);
  });
});

describe('784：挂载级改用验证', () => {
  it('面板展开后 table.tbl.zebra 真渲染（DOM 类名级，非纯文本锁）', async () => {
    const host = hostEl!;
    /* 800 同步更新：三面板合并「监控明细」单容器（ld-detail）——开容器+切告警视图出第二面表格 */
    const detailToggle = host.querySelector<HTMLButtonElement>('.ld-detail-toggle');
    expect(detailToggle, '监控明细容器钮在场').toBeTruthy();
    detailToggle!.click();
    await settle(8);
    /* 恒渲染两视图（Top 索引=非 nodeMode 档默认 tab、告警历史=切 tab）；慢请求在 canAuditAll 权限门内由源码锁① 覆盖 */
    const segBtns = [...host.querySelectorAll<HTMLButtonElement>('.ld-detail-seg button')];
    expect(segBtns.length, '明细 seg 视图钮 ≥2').toBeGreaterThanOrEqual(2);
    /* 794 件2 同步更新：Top 索引默认曲线视图；切表格视图后出第一面表格 */
    expect(host.querySelector('.ld-top-plot'), 'Top 索引默认曲线视图').toBeTruthy();
    const topTblBtn = [...host.querySelectorAll('.ld-top-viewseg button')].find(b => (b.textContent || '').includes('表格')) as HTMLButtonElement | undefined;
    topTblBtn?.click();
    await settle(6);
    expect(host.querySelectorAll('table.tbl.zebra.ld-hist-hist-t').length, 'Top 表格视图改用面在场').toBeGreaterThanOrEqual(1);
    /* 800 同步更新：切告警视图=第二面表格（单容器内两视图表格） */
    const alertBtn = segBtns.find(b => (b.textContent || '').includes('告警历史')) as HTMLButtonElement | undefined;
    alertBtn?.click();
    await settle(6);
    const n = host.querySelectorAll('table.tbl.zebra.ld-hist-hist-t').length;
    expect(n, '告警视图改用表格在场').toBeGreaterThanOrEqual(1);
    /* 收起→再展开：改用类随重挂载稳定（铁律 D1 序列①） */
    detailToggle!.click();
    await settle(4);
    detailToggle!.click();
    await settle(8);
    expect(host.querySelectorAll('table.tbl.zebra.ld-hist-hist-t').length, '再展开后告警表格仍在场（单容器重开）').toBeGreaterThanOrEqual(1);
  });
  it('数据多可快速定位：告警表统一件检索真实过滤行，筛空出提示行', async () => {
    const host = hostEl!;
    host.querySelector<HTMLButtonElement>('.ld-detail-toggle')!.click();
    await settle(8);
    const segBtns = [...host.querySelectorAll<HTMLButtonElement>('.ld-detail-seg button')];
    segBtns.find(b => (b.textContent || '').includes('告警历史'))?.click();
    await settle(20);
    const table = host.querySelector('table.tbl.zebra.ld-hist-hist-t');
    expect(table, '告警历史表在场').toBeTruthy();
    const dataRows = () => [...table!.querySelectorAll('tbody tr')];
    expect(dataRows().length, '两条告警种子行在场').toBe(2);
    const inp = host.querySelector<HTMLInputElement>('input.dg-qsearch-inp');
    expect(inp, '统一件检索框在场（不再自造过滤控件）').toBeTruthy();
    inp!.value = 'disk';
    inp!.dispatchEvent(new Event('input', { bubbles: true }));
    await settle(6);
    expect(dataRows().length, '只留命中 disk 的一行').toBe(1);
    expect(dataRows()[0].textContent, '命中行是 disk 告警').toContain('disk');
    inp!.value = 'zzz-no-such';
    inp!.dispatchEvent(new Event('input', { bubbles: true }));
    await settle(6);
    expect(host.textContent, '筛空给统一 EmptyState 提示而非空白表体').toContain('没有匹配「zzz-no-such」的行');
    expect(host.textContent, '筛空带一键清除筛选入口').toContain('清除全部筛选');
  });

  it('1158：三表行右键接线在挂载态不炸（菜单组件随面板渲染）', async () => {
    const host = hostEl!;
    const detailToggle = host.querySelector<HTMLButtonElement>('.ld-detail-toggle');
    expect(detailToggle, '监控明细容器钮在场').toBeTruthy();
    detailToggle!.click();
    await settle(8);
    /* 告警历史视图（mock 已 seed 两条）：右键数据行必须真的出菜单，且视图不崩 */
    const segBtns = [...host.querySelectorAll<HTMLButtonElement>('.ld-detail-seg button')];
    segBtns.find(b => (b.textContent || '').includes('告警历史'))?.click();
    await settle(20);
    const table = host.querySelector('table.tbl.zebra.ld-hist-hist-t');
    expect(table, '告警历史表在场').toBeTruthy();
    const dataRow = table!.querySelector('tbody tr');
    expect(dataRow, 'seed 数据行在场').toBeTruthy();
    dataRow!.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true }));
    await settle(6);
    expect(document.querySelectorAll('.ccm-mask').length, '右键出统一行菜单').toBeGreaterThanOrEqual(1);
    /* 视图仍然稳定（面板未因右键事件崩掉） */
    expect(host.querySelector('table.tbl.zebra.ld-hist-hist-t')).toBeTruthy();
  });
});
