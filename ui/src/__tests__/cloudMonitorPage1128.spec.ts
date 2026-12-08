/* 专属云监控页（/cloud）：云实例盘点、厂商页签、连接匹配与深链。
 *
 * 页面把云监控从「实时大屏内嵌」升级为独立工作台；本规格锁四件事：
 * 1) 页面契约与路由：/cloud 存在且归 health 组，允许进入；
 * 2) 厂商页签只换展示面，且把 providerFilter 传给面板（面板只渲染该厂商）；
 * 3) 深链 ?conn=<id> 命中的云实例被选中（与大屏观测连接同口径）；
 * 4) 大屏只留入口卡，不再内嵌 CloudMonitorPanel。
 */
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { createApp, h, nextTick, reactive } from 'vue';
import { createPinia, setActivePinia } from 'pinia';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const mocks = vi.hoisted(() => ({
  instances: vi.fn(),
  instance: vi.fn(),
  catalog: vi.fn(),
  metric: vi.fn(),
  alarms: vi.fn(),
  insights: vi.fn(),
  monitorMetrics: vi.fn(),
}));

vi.mock('../api', async (importOriginal) => {
  const orig = await importOriginal<any>();
  return {
    ...orig,
    api: {
      ...orig.api,
      cloudInstances: mocks.instances,
      cloudInstance: mocks.instance,
      cloudMetricCatalog: mocks.catalog,
      cloudMetric: mocks.metric,
      cloudAlarms: mocks.alarms,
      cloudInsights: mocks.insights,
      monitorMetrics: mocks.monitorMetrics,
    },
  };
});

vi.mock('../components/HistoryChart.vue', () => ({
  default: {
    name: 'HistoryChart',
    props: ['title', 'unit', 'series', 'height', 'threshold', 'gapMs', 'note', 'expanded', 'caliber', 'caliberAligned', 'events'],
    emits: ['expand'],
    template: '<div class="hc-stub">{{ title }}</div>',
  },
}));

vi.mock('naive-ui', () => ({
  NInput: { props: ['value', 'placeholder', 'clearable', 'size'], emits: ['update:value'], template: '<input />' },
  NSelect: { props: ['value', 'options', 'size'], emits: ['update:value'], template: '<select><option v-for="o in options" :key="o.value" :value="o.value">{{ o.label }}</option></select>' },
  NCheckbox: { props: ['checked', 'size'], emits: ['update:checked'], template: '<label><input type="checkbox" :checked="checked" /><slot /></label>' },
  NModal: { props: ['show'], template: '<div v-if="show"><slot /></div>' },
  NDrawer: { props: ['show'], template: '<div v-if="show"><slot /></div>' },
  NDrawerContent: { props: ['title'], template: '<div><slot /></div>' },
  NPopover: { props: ['show'], template: '<div><slot name="trigger" /><slot v-if="show" /></div>' },
}));

import type { CloudAlarmSnapshot, CloudInventory } from '../api';
import { useCloudMonitorStore } from '../stores/cloudMonitor';
import { useAppStore } from '../stores/app';
import CloudMonitorView from '../views/CloudMonitorView.vue';
import { vTip } from '../directives/vTip';
import { NAV_ITEMS } from '../router';

const settle = async (n = 24) => { for (let i = 0; i < n; i++) { await nextTick(); await Promise.resolve(); } };

const INVENTORY: CloudInventory = {
  generatedAt: 1_700_000_000_000, cacheTtlMs: 60_000, totalInstances: 2, linkedInstances: 1,
  providers: [
    {
      id: 'aliyun', label: '阿里云 Elasticsearch', configured: true, enabled: true, ok: true,
      regions: ['cn-hangzhou'], warnings: [], stale: false,
      instances: [{
        provider: 'aliyun', instanceId: 'es-1', name: 'prd-general-es', status: 'active', statusText: '运行中',
        version: '7.10.0', region: 'cn-hangzhou', endpoint: 'es-1.aliyuncs.com', kibanaUrl: null, vip: null,
        nodeCount: 2, paymentType: 'prepaid',
        link: { connId: 'conn-1', connName: '生产集群', connHost: 'es-1.aliyuncs.com', matchedBy: 'endpoint' },
      }],
    },
    {
      id: 'tencent', label: '腾讯云 Elasticsearch', configured: true, enabled: true, ok: true,
      regions: ['ap-shanghai'], warnings: [], stale: false,
      instances: [{
        provider: 'tencent', instanceId: 'es-tx-1', name: 'uat2-es-tx', status: 'active', statusText: '运行中',
        version: '7.10.1', region: 'ap-shanghai', endpoint: 'es-tx-1.tencentelasticsearch.com', kibanaUrl: null,
        vip: null, nodeCount: 3, paymentType: null, appId: '1319159479', link: null,
      }],
    },
  ],
};

const ALARMS: CloudAlarmSnapshot = {
  provider: 'aliyun', instanceId: 'es-1', generatedAt: 1_700_000_000_000, hours: 24, source: 'cms',
  rules: [{ provider: 'aliyun', id: 'r1', name: 'ES_nodeCPU使用率', metric: 'NodeCPUUtilization', state: 'OK', enabled: true, level: 'warn', thresholds: { warn: '均值 ≥ 90（连续 3 次）' } }],
  active: [], history: [], warnings: [],
};

beforeEach(() => {
  localStorage.clear();
  vi.clearAllMocks();
  mocks.instances.mockImplementation(async () => JSON.parse(JSON.stringify(INVENTORY)));
  mocks.instance.mockImplementation(async (provider: string, instanceId: string) => ({
    detail: { instance: (provider === 'aliyun' ? INVENTORY.providers[0] : INVENTORY.providers[1]).instances![0], health: 'GREEN', nodes: [], capabilities: {} },
  }));
  mocks.catalog.mockImplementation(async () => ({ metrics: [
    { provider: 'aliyun', name: 'ClusterQueryQPS', label: '集群查询 QPS', unit: 'count/s', dimensions: [], kind: 'cluster', instanceScoped: true, periods: '60', stats: ['avg'] },
    { provider: 'aliyun', name: 'ClusterStatus', label: '集群状态', unit: 'value', dimensions: [], kind: 'cluster', instanceScoped: true, periods: '60,300', stats: ['avg', 'max'] },
  ] }));
  mocks.metric.mockImplementation(async (q: any) => ({
    provider: q.provider, instanceId: q.instanceId, metric: q.metric, label: q.metric, unit: '%',
    stat: q.stat || 'avg', period: 60, availableStats: ['avg'], fromMs: 0, toMs: 60_000,
    series: [{ tags: {}, points: [{ ts: 0, value: 1 }], last: 1 }],
  }));
  mocks.alarms.mockImplementation(async (provider: string, instanceId: string, hours: number) =>
    ({ ...JSON.parse(JSON.stringify(ALARMS)), provider, instanceId, hours }));
  mocks.monitorMetrics.mockResolvedValue({ records: [] });
  mocks.insights.mockImplementation(async (provider: string, instanceId: string) => ({
    provider, instanceId, generatedAt: 1, warnings: [],
    sections: [{ key: 'indices', label: '索引清单', state: 'data', total: 1, rows: [{ name: 'orders' }] }],
  }));
});

const apps: ReturnType<typeof createApp>[] = [];
const host = document.createElement('div');
document.body.appendChild(host);

const pinia = createPinia();

let lastRouter: any = null;
async function mountView(initialPath = '/') {
  const app = createApp({ render: () => h(CloudMonitorView as any) });
  app.use(pinia);
  app.use({ install(app: any) { app.directive('tip', vTip); } } as any);
  app.config.warnHandler = () => {};
  try {
    const vr = await import('vue-router');
    const router = vr.createRouter({ history: vr.createMemoryHistory(), routes: [{ path: '/:p(.*)', component: { render: () => null } }] });
    await router.push(initialPath);
    await router.isReady();
    lastRouter = router;
    app.use(router);
  } catch { lastRouter = null; /* 无 router 也能渲染（usePref 走 localStorage） */ }
  app.mount(host);
  apps.push(app);
  await settle(40);
  return app;
}

afterEach(() => {
  apps.forEach(a => { try { a.unmount(); } catch { /* 已卸载 */ } });
  apps.length = 0;
  host.innerHTML = '';
});

const button = (text: string) => [...host.querySelectorAll('button')]
  .find(b => (b.textContent || '').replace(/\s+/g, '').includes(text.replace(/\s+/g, ''))) as HTMLButtonElement | undefined;

describe('专属云监控页：契约与入口', () => {
  it('/cloud 已进入页面契约（health 组），大屏不再内嵌云监控面板', () => {
    const item = NAV_ITEMS.find(i => i.path === '/cloud');
    expect(item, '/cloud 必须在 NAV_ITEMS 中').toBeTruthy();
    expect(item!.pageKey).toBe('cloud');
    expect(item!.group).toBe('health');
    expect(item!.name).toBe('云监控');

    const liveSrc = readFileSync(join(__dirname, '../views/LiveDashboardView.vue'), 'utf-8');
    expect(liveSrc, '大屏不得再内嵌 CloudMonitorPanel').not.toContain('<CloudMonitorPanel');
    expect(liveSrc, '大屏保留云监控入口').toContain('ld-cloud-entry');
    expect(liveSrc).toContain("path: '/cloud'");
  });

  it('厂商页签：全部 / 阿里云 / 腾讯云，并带实例计数', async () => {
    await mountView();
    const tabs = [...host.querySelectorAll('[role="tab"]')].map(t => (t.textContent || '').replace(/\s+/g, ''));
    expect(tabs.some(t => t.startsWith('全部'))).toBe(true);
    expect(tabs.some(t => t.startsWith('阿里云'))).toBe(true);
    expect(tabs.some(t => t.startsWith('腾讯云'))).toBe(true);
    expect(tabs.find(t => t.startsWith('阿里云'))).toContain('1');
    expect(tabs.find(t => t.startsWith('腾讯云'))).toContain('1');
  });

  it('切到腾讯云页签只渲染腾讯实例，切回阿里云恢复', async () => {
    await mountView();
    await settle();
    expect(host.textContent).toContain('prd-general-es');
    expect(host.textContent).toContain('uat2-es-tx');

    const txTab = [...host.querySelectorAll('[role="tab"]')].find(t => (t.textContent || '').includes('腾讯云')) as HTMLElement;
    txTab.click();
    await settle();
    expect(host.textContent).toContain('uat2-es-tx');
    expect(host.textContent).not.toContain('prd-general-es');

    const allTab = [...host.querySelectorAll('[role="tab"]')].find(t => (t.textContent || '').startsWith('全部')) as HTMLElement;
    allTab.click();
    await settle();
    expect(host.textContent).toContain('prd-general-es');
  });
});

describe('专属云监控页：连接口径', () => {
  it('目标连接变化：命中的云实例被选中（深链 / 大屏入口同口径）', async () => {
    setActivePinia(pinia);
    const app = useAppStore();
    const store = useCloudMonitorStore();
    await mountView();
    await settle(60);
    /* 挂载后切目标连接（等价于深链 ?conn 生效后的目标切换） */
    app.setTarget('conn-1', '生产集群');
    await settle(60);
    expect(store.selectedKey).toBe('aliyun/es-1');
    expect(store.selected?.link?.connId).toBe('conn-1');
  });

  it('页面布局：顶部实例横条 + KPI 总览条，点实例切换观测对象', async () => {
    await mountView();
    await settle(60);
    expect(host.querySelector('.cm-split-body.split'), '页面用全宽主区').toBeTruthy();
    /* 官方控制台同构：实例选择在顶部横条，不占左侧一整列（避免大屏留白）。 */
    expect(host.querySelector('.cm-rail-strip'), '存在实例横条').toBeTruthy();
    expect(host.querySelector('.cm-rail'), '不再有左侧竖栏').toBeNull();
    expect(host.querySelectorAll('.cm-rail-chip').length).toBe(2);
    expect(host.querySelectorAll('.cv-kpi').length).toBe(4);

    /* 点腾讯实例 → 详情切到腾讯（不依赖厂商页签） */
    const tx = [...host.querySelectorAll('.cm-rail-chip')]
      .find(b => (b.textContent || '').includes('uat2-es-tx')) as HTMLButtonElement;
    expect(tx, '实例横条包含腾讯实例').toBeTruthy();
    tx.click();
    await settle(60);
    const store = useCloudMonitorStore();
    expect(store.selectedKey).toBe('tencent/es-tx-1');
  });

  it('页头显示实例/已接入连接汇总，告警条展示规则', async () => {
    await mountView();
    await settle();
    expect(host.querySelector('.cv-sum')?.textContent).toContain('2');
    expect(host.querySelector('.cv-sum')?.textContent).toContain('1');
    expect(host.textContent).toContain('ES_nodeCPU使用率');
  });
});

describe('专属云监控页：选中即稳定链接', () => {
  /* 用户实报：选中实例后地址栏没有可分享的链接，刷新/复制回去落不到同一实例。
     约定：已接入连接用 ?conn=，未接入连接用 ?instance=provider:instanceId，
     进站深链优先于目标默认落位，且选择变化立即回写地址。 */
  function resetCloudState() {
    setActivePinia(pinia);
    useCloudMonitorStore().reset();
    useAppStore().setTarget('', '');
    localStorage.clear();
  }

  it('深链 ?conn= 落位后地址保留，刷新可复现同一实例', async () => {
    resetCloudState();
    const store = useCloudMonitorStore();
    await mountView('/cloud?conn=conn-1');
    await settle(60);
    expect(store.selectedKey).toBe('aliyun/es-1');
    expect(lastRouter.currentRoute.value.query.conn).toBe('conn-1');
  });

  it('切到未接入连接的实例：地址改写为 ?instance=provider:id 并移除 conn', async () => {
    resetCloudState();
    const store = useCloudMonitorStore();
    await mountView('/cloud?conn=conn-1');
    await settle(60);
    const tx = [...host.querySelectorAll('.cm-rail-chip')]
      .find(b => (b.textContent || '').includes('uat2-es-tx')) as HTMLButtonElement;
    expect(tx, '实例横条包含腾讯实例').toBeTruthy();
    tx.click();
    await settle(60);
    expect(store.selectedKey).toBe('tencent/es-tx-1');
    const q = lastRouter.currentRoute.value.query;
    expect(q.instance).toBe('tencent:es-tx-1');
    expect(q.conn).toBeUndefined();
  });

  it('?instance= 深链可落位未接入连接的实例（不依赖 link）', async () => {
    resetCloudState();
    const store = useCloudMonitorStore();
    await mountView('/cloud?instance=tencent:es-tx-1');
    await settle(60);
    expect(store.selectedKey).toBe('tencent/es-tx-1');
    expect(lastRouter.currentRoute.value.query.instance).toBe('tencent:es-tx-1');
  });

  it('无深链进站：默认落位后地址立即含 conn，可直接复制', async () => {
    resetCloudState();
    setActivePinia(pinia);
    useAppStore().setTarget('conn-1', '生产集群');
    const store = useCloudMonitorStore();
    await mountView('/cloud');
    await settle(60);
    expect(store.selectedKey).toBe('aliyun/es-1');
    expect(lastRouter.currentRoute.value.query.conn).toBe('conn-1');
  });
});
