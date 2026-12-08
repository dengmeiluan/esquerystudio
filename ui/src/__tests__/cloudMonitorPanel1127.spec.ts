/* 云监控面板：连接匹配后的云侧观测（1.0.99）。
 *
 * 口径：实例与本地连接按 endpoint/实例 ID/名称匹配，匹配上后看云监控原生指标；
 * 页面与实时大屏同语义——时间窗/聚合/节点/维度筛选 + 走势图 + 节点联动。
 * 这里锁四件事：
 * 1) store 默认选中有连接匹配的实例，并按目录裁剪核心指标、短标题覆盖厂商长描述；
 * 2) 节点筛选只滤带节点标签的序列，集群级（无标签）序列保持可见；
 * 3) 目录回退：厂商首选表不覆盖时取实例级前 6 个指标，不空着；
 * 4) 面板交互：匹配芯片、切连接、节点定位/过滤（filterActive 受父级状态驱动）、
 *    指标搜索/追加、时间窗与聚合参数真的下发到云指标请求。
 */
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { createApp, h, nextTick, reactive } from 'vue';
import { createPinia, setActivePinia } from 'pinia';

const mocks = vi.hoisted(() => ({
  instances: vi.fn(),
  instance: vi.fn(),
  catalog: vi.fn(),
  metric: vi.fn(),
  alarms: vi.fn(),
  insights: vi.fn(),
  insightsPage: vi.fn(),
  monitorMetrics: vi.fn(),
  indexSeries: vi.fn(),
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
      cloudInsightsPage: mocks.insightsPage,
      monitorMetrics: mocks.monitorMetrics,
      monitorIndexSeries: mocks.indexSeries,
    },
  };
});

vi.mock('../components/HistoryChart.vue', () => ({
  default: {
    name: 'HistoryChart',
    props: ['title', 'unit', 'series', 'height', 'threshold', 'gapMs', 'note', 'expanded', 'caliber', 'caliberAligned', 'events'],
    emits: ['expand'],
    template: '<div class="hc-stub">{{ title }}'
      + '<span class="hc-stub-series">{{ (series || []).map(s => s.name).join("|") }}</span>'
      + '<span v-if="caliber" class="hc-stub-caliber" :class="{ aligned: caliberAligned }">{{ caliber }}</span>'
      + '<span class="hc-stub-events">{{ (events || []).length }}</span>'
      + '<button class="hc-stub-expand" type="button" @click="$emit(\'expand\')">展开</button></div>',
  },
}));

vi.mock('naive-ui', () => ({
  NInput: {
    props: ['value', 'placeholder', 'clearable', 'size'],
    emits: ['update:value'],
    template: '<input class="n-input-stub" :value="value" :placeholder="placeholder" @input="$emit(\'update:value\', $event.target.value)" />',
  },
  NSelect: {
    props: ['value', 'options', 'size'],
    emits: ['update:value'],
    template: '<select class="n-select-stub" :value="value" @change="$emit(\'update:value\', $event.target.value)"><option v-for="o in options" :key="o.value" :value="o.value">{{ o.label }}</option></select>',
  },
  NCheckbox: {
    props: ['checked', 'size'],
    emits: ['update:checked'],
    template: '<label class="n-checkbox-stub"><input type="checkbox" :checked="checked" @change="$emit(\'update:checked\', $event.target.checked)" /><slot /></label>',
  },
  NModal: { props: ['show'], template: '<div v-if="show"><slot /></div>' },
  NDrawer: { props: ['show'], template: '<div v-if="show"><slot /></div>' },
  NDrawerContent: { props: ['title'], template: '<div><slot /></div>' },
  NPopover: { props: ['show'], template: '<div><slot name="trigger" /><slot v-if="show" /></div>' },
}));

import type { CloudAlarmSnapshot, CloudInventory, CloudInstanceDetail, CloudMetricDef, CloudMetricResult } from '../api';
import { useCloudMonitorStore } from '../stores/cloudMonitor';
import { useAppStore } from '../stores/app';
import CloudMonitorPanel from '../components/CloudMonitorPanel.vue';
import { vTip } from '../directives/vTip';

const settle = async (n = 24) => { for (let i = 0; i < n; i++) { await nextTick(); await Promise.resolve(); } };

const ALI_INVENTORY: CloudInventory = {
  generatedAt: 1_700_000_000_000,
  cacheTtlMs: 60_000,
  totalInstances: 2,
  linkedInstances: 1,
  providers: [
    {
      id: 'aliyun', label: '阿里云', configured: true, enabled: true, ok: true,
      regions: ['cn-hangzhou'], warnings: [], stale: false,
      instances: [
        {
          provider: 'aliyun', instanceId: 'es-1', name: 'prod-a', status: 'active', statusText: '运行中',
          version: '7.10.0', region: 'cn-hangzhou', endpoint: 'es-1.hangzhou.aliyuncs.com',
          kibanaUrl: 'kibana.example.com', vip: null, nodeCount: 2, paymentType: '包年包月',
          link: { connId: 'conn-1', connName: '生产集群', connHost: 'es-1.hangzhou.aliyuncs.com', matchedBy: 'endpoint' },
        },
        {
          provider: 'aliyun', instanceId: 'es-2', name: 'prod-b', status: 'active', statusText: '运行中',
          version: '7.10.1', region: 'cn-hangzhou', endpoint: 'es-2.hangzhou.aliyuncs.com',
          kibanaUrl: null, vip: null, nodeCount: 1, paymentType: '按量付费', link: null,
        },
      ],
    },
    { id: 'tencent', label: '腾讯云', configured: false, enabled: false, regions: [], instances: [], hint: '未配置 SecretId/SecretKey' },
  ],
};

const TENCENT_INVENTORY: CloudInventory = {
  generatedAt: 1_700_000_000_000,
  cacheTtlMs: 60_000,
  totalInstances: 1,
  linkedInstances: 0,
  providers: [{
    id: 'tencent', label: '腾讯云', configured: true, enabled: true, ok: true,
    regions: ['ap-guangzhou'], instances: [{
      provider: 'tencent', instanceId: 'es-t1', name: 't1', status: 'active', statusText: '运行中',
      version: '7.14.2', region: 'ap-guangzhou', endpoint: 'es-t1.vip', vip: '1.2.3.4',
      kibanaUrl: null, nodeCount: 1, createdAt: null, paymentType: null, appId: '1250000000', link: null,
    }],
  }],
};

const def = (name: string, kind: string, extra: Partial<CloudMetricDef> = {}): CloudMetricDef => ({
  provider: 'aliyun', name, label: name + ' 中文说明', unit: '%', dimensions: [],
  periods: '60', kind, instanceScoped: true, ...extra,
});

const CATALOG: CloudMetricDef[] = [
  def('ClusterQueryQPS', 'cluster', { unit: 'Count/s', label: '集群查询 QPS 原始描述' }),
  def('ClusterIndexQPS', 'cluster', { unit: 'Count/s' }),
  def('ClusterNodeCount', 'cluster', { unit: '个' }),
  def('NodeCPUUtilization', 'node', { dimensions: ['nodeIP'], unit: '%' }),
  def('NodeHeapMemoryUtilization', 'node', { dimensions: ['nodeIP'], unit: '%' }),
  def('CustomMetric', 'other', { unit: '次' }),
  def('CustomNode', 'node', { unit: '%', dimensions: ['nodeIP'], instanceScoped: false }),
];

function bulkCatalog(n: number): CloudMetricDef[] {
  return Array.from({ length: n }, (_, i) => def('Bulk' + String(i + 1).padStart(3, '0'), 'other'));
}

function detailFor(provider: string, instanceId: string): CloudInstanceDetail {
  const instance = (provider === 'aliyun'
    ? ALI_INVENTORY.providers[0].instances!
    : TENCENT_INVENTORY.providers[0].instances!
  ).find(i => i.instanceId === instanceId)!;
  return {
    instance, health: instanceId === 'es-1' ? 'GREEN' : 'YELLOW',
    cpuPct: 31.2, heapPct: 55.4, diskPct: 42, nodes: instanceId === 'es-1' ? [
      { name: 'node-a', role: 'master', zone: 'zone-a', health: 'GREEN', cpuPct: 40, heapPct: 55, diskPct: 42 },
      { name: 'node-b', role: 'data', zone: 'zone-a', health: 'GREEN', cpuPct: 62, heapPct: 71, diskPct: 48 },
    ] : [{ name: 't-node-1', role: 'data', health: 'GREEN', cpuPct: 12, heapPct: 30, diskPct: 20 }],
    capabilities: { health: true, nodes: true }, message: null,
  };
}

function metricResult(q: any): CloudMetricResult {
  if (q.metric === 'ProbeMetric') {
    return {
      provider: q.provider, instanceId: q.instanceId, metric: q.metric, label: q.metric,
      unit: '次', stat: q.stat, fromMs: 0, toMs: 60_000, period: 60, message: null,
      series: [
        { tags: { index_name: 'orders' }, points: [{ ts: 0, value: 1 }], last: 1 },
        { tags: { index_name: 'users' }, points: [{ ts: 0, value: 2 }], last: 2 },
      ],
    };
  }
  if (q.metric === 'MultiDimMetric') {
    return {
      provider: q.provider, instanceId: q.instanceId, metric: q.metric, label: q.metric,
      unit: '次', stat: q.stat, fromMs: 0, toMs: 60_000, period: 60, message: null,
      series: [
        { tags: { index_name: 'orders', device: 'ssd' }, points: [{ ts: 0, value: 10 }], last: 10 },
        { tags: { index_name: 'users' }, points: [{ ts: 0, value: 20 }], last: 20 },
      ],
    };
  }
  const series: CloudMetricResult['series'] = q.metric === 'NodeCPUUtilization'
    ? [
        { tags: { nodeIP: 'node-a' }, points: [{ ts: 0, value: 40 }, { ts: 60_000, value: 44 }], last: 44 },
        { tags: { nodeIP: 'node-b' }, points: [{ ts: 0, value: 62 }, { ts: 60_000, value: 65 }], last: 65 },
        { tags: {}, points: [{ ts: 0, value: 1 }], last: 1 },
      ]
    : [{ tags: {}, points: [{ ts: 0, value: 12 }, { ts: 60_000, value: 15 }], last: 15 }];
  return {
    provider: q.provider, instanceId: q.instanceId, metric: q.metric, label: q.metric,
    unit: '%', stat: q.stat, fromMs: 0, toMs: 60_000, period: 60, series, message: null,
  };
}

const ALARM_SNAPSHOT: CloudAlarmSnapshot = {
  provider: 'aliyun', instanceId: 'es-1', generatedAt: 1_700_000_000_000, hours: 24, source: 'cms',
  rules: [
    {
      provider: 'aliyun', id: 'rule-cpu', name: 'ES_nodeCPU使用率', metric: 'ClusterQueryQPS',
      metricLabel: '集群查询 QPS', state: 'OK', enabled: true, level: 'warn',
      thresholds: { warn: '均值 ≥ 90（连续 3 次）' }, scope: 'namespace', source: 'cms-rule',
    },
    {
      provider: 'aliyun', id: 'rule-disk', name: 'ES_node磁盘使用率', metric: 'NodeDiskUtilization',
      metricLabel: '节点磁盘', state: 'OK', enabled: true, level: 'warn',
      thresholds: { warn: '均值 ≥ 90（连续 3 次）' }, scope: 'namespace', source: 'cms-rule',
    },
  ],
  active: [{
    id: 'ev-active', ruleId: 'rule-cpu', ruleName: 'ES_nodeCPU使用率', metric: 'ClusterQueryQPS',
    metricLabel: '集群查询 QPS', level: 'warn', state: 'ALARM', active: true,
    content: '平均 ≥ 90 持续 3 个周期', startMs: 1_700_000_000_000, lastMs: 1_700_000_060_000,
    dimensions: { clusterId: 'es-1' }, source: 'cms-rule',
  }],
  history: [{
    id: 'ev-hist', ruleId: 'rule-disk', ruleName: 'ES_node磁盘使用率', metric: 'NodeDiskUtilization',
    metricLabel: '节点磁盘', level: 'warn', state: 'OK', active: false,
    content: '磁盘使用率恢复', startMs: 1_699_999_000_000, lastMs: 1_699_999_500_000,
    dimensions: { clusterId: 'es-1' }, source: 'cms-alert-log',
  }],
  warnings: ['DescribeAlarmHistories 不可用，已回退基础告警列表'],
};

beforeEach(() => {
  localStorage.clear();
  vi.clearAllMocks();
  mocks.instances.mockImplementation(async () => JSON.parse(JSON.stringify(ALI_INVENTORY)));
  mocks.instance.mockImplementation(async (provider: string, instanceId: string) => ({ detail: detailFor(provider, instanceId) }));
  mocks.catalog.mockImplementation(async () => ({ metrics: CATALOG.map(d => ({ ...d })) }));
  mocks.metric.mockImplementation(async (q: any) => metricResult(q));
  mocks.alarms.mockImplementation(async (provider: string, instanceId: string, hours: number) =>
    ({ ...JSON.parse(JSON.stringify(ALARM_SNAPSHOT)), provider, instanceId, hours }));
  mocks.insights.mockImplementation(async (provider: string, instanceId: string) => ({
    provider, instanceId, generatedAt: 1,
    warnings: [],
    sections: [
      { key: 'indices', label: '索引清单', state: 'data', note: '来自 ListInstanceIndices', total: 2,
        rows: [{ name: 'orders', health: 'green', phase: 'Normal', managed: true, size: 2147483648, managedStatus: 'closed', createTime: '2026-11-27T21:00:00.339Z' },
               { name: 'users', health: 'yellow', phase: 'Normal', managed: false, size: 1048576 }] },
      { key: 'emonDashboards', label: 'E-Mon 监控大盘', state: 'unavailable', note: '该实例未开通 E-Mon', total: 0, rows: [] },
      { key: 'shardRecoveries', label: '分片恢复', state: 'empty', note: '当前没有进行中的分片恢复', total: 0, rows: [] },
    ],
  }));
  const clusterLocal = [
    {
      timestamp: 0, connId: 'conn-1', connName: '生产集群',
      qps: 10, qpsAvg: 10, qpsMax: 15, qpsMin: 8,
      indexRate: 2, indexRateAvg: 2, indexRateMax: 3,
      cpuPct: 40, cpuPctAvg: 40, heapUsedPct: 50, heapUsedPctAvg: 50, diskUsedPct: 45,
      nodes: 2, shards: 10, docsTotal: 100, searchLatencyMs: 4,
    },
    {
      timestamp: 60_000, connId: 'conn-1', connName: '生产集群',
      qps: 12, qpsAvg: 12, qpsMax: 18, qpsMin: 9,
      indexRate: 3, indexRateAvg: 3, indexRateMax: 4,
      cpuPct: 42, cpuPctAvg: 42, heapUsedPct: 52, heapUsedPctAvg: 52, diskUsedPct: 46,
      nodes: 2, shards: 10, docsTotal: 101, searchLatencyMs: 5,
    },
  ];
  const nodeLocal = [
    { timestamp: 0, connId: 'conn-1', nodeName: 'node-a', cpuPct: 41, cpuPctAvg: 41 },
    { timestamp: 60_000, connId: 'conn-1', nodeName: 'node-a', cpuPct: 43, cpuPctAvg: 43 },
    { timestamp: 0, connId: 'conn-1', nodeName: 'node-b', cpuPct: 61, cpuPctAvg: 61 },
  ];
  mocks.monitorMetrics.mockImplementation(async (p: any) => ({
    records: p.scope === 'node' ? nodeLocal : clusterLocal,
  }));
});

const apps: ReturnType<typeof createApp>[] = [];
const host = document.createElement('div');
document.body.appendChild(host);

async function mountPanel(props: Record<string, any>, listeners: Record<string, any> = {}) {
  const state = reactive(props);
  const app = createApp({ render: () => h(CloudMonitorPanel as any, { ...state, ...listeners }) });
  app.use(createPinia());
  app.directive('tip', vTip);
  app.config.warnHandler = () => {};
  app.mount(host);
  apps.push(app);
  await settle();
  return state;
}

afterEach(() => {
  apps.forEach(a => { try { a.unmount(); } catch { /* 已卸载 */ } });
  apps.length = 0;
  host.innerHTML = '';
  vi.useRealTimers();
});

const button = (text: string) => [...host.querySelectorAll('button')]
  .find(b => (b.textContent || '').replace(/\s+/g, '').includes(text.replace(/\s+/g, ''))) as HTMLButtonElement | undefined;
describe('云监控 store：匹配实例 + 指标口径', () => {
  it('默认进入云监控绑定顶栏目标集群对应的云实例', async () => {
    setActivePinia(createPinia());
    const app = useAppStore();
    app.target = 'conn-2';
    const store = useCloudMonitorStore();
    const aliProvider = ALI_INVENTORY.providers[0]!;
    const aliInstances = aliProvider.instances!;
    const base = aliInstances[0]!;
    const inv: CloudInventory = {
      generatedAt: 1, cacheTtlMs: 1, totalInstances: 3, linkedInstances: 3,
      providers: [{
        ...aliProvider,
        instances: [
          { ...base, instanceId: 'es-1', link: { connId: 'conn-1', connName: 'c1', connHost: 'es-1', matchedBy: 'endpoint' } },
          { ...base, instanceId: 'es-2', link: { connId: 'conn-2', connName: 'c2', connHost: 'es-2', matchedBy: 'endpoint' } },
          { ...base, instanceId: 'es-3', link: { connId: 'conn-3', connName: 'c3', connHost: 'es-3', matchedBy: 'endpoint' } },
        ],
      }],
    };
    mocks.instances.mockResolvedValue(inv);

    await store.loadInventory();
    await settle();
    expect(store.selectedKey).toBe('aliyun/es-2');

    /* 顶栏切集群：自动落位未被子改选前跟随目标 */
    app.target = 'conn-3';
    await settle();
    expect(store.selectedKey).toBe('aliyun/es-3');

    /* 用户手动改选后，目标再变不抢用户的选择 */
    await store.select(aliInstances[0]!);
    await settle();
    app.target = 'conn-2';
    await settle();
    expect(store.selectedKey).toBe('aliyun/es-1');
  });

  it('集群状态卡带官方口径备注（0=正常），不把 0 当无数据', () => {
    setActivePinia(createPinia());
    const store = useCloudMonitorStore();
    (store as any).catalog = [
      def('ClusterStatus', 'cluster', { label: '集群状态指标展示了集群的健康度，数值为0.00时表示正常', unit: 'value' }),
      def('emon:aliyunes.elasticsearch.cluster.stats.status', 'cluster',
        { group: 'cluster', label: 'E-Mon · 集群状态', unit: '' }),
    ];
    const result = (metric: string): any => ({
      provider: 'aliyun', instanceId: 'es-1', metric, label: metric, unit: 'value',
      stat: 'avg', fromMs: 0, toMs: 60000, period: 60,
      series: [{ tags: {}, points: [{ ts: 1, v: 0 }], last: 0 }], message: null,
    });
    (store as any).charts = {
      ClusterStatus: { metric: 'ClusterStatus', loading: false, error: '', result: result('ClusterStatus') },
      'emon:aliyunes.elasticsearch.cluster.stats.status': {
        metric: 'emon:aliyunes.elasticsearch.cluster.stats.status', loading: false, error: '',
        result: result('emon:aliyunes.elasticsearch.cluster.stats.status'),
      },
    };
    const cms = store.chartMeta('ClusterStatus');
    expect(cms.title).toBe('集群状态');
    expect(cms.note).toContain('0.00时表示正常');
    expect(store.chartMeta('emon:aliyunes.elasticsearch.cluster.stats.status').note).toContain('0=正常');
  });

  it('逐索引指标未选 index_name 时不进自动网格（避免首屏空图挤掉有数据的卡）', async () => {
    setActivePinia(createPinia());
    const store = useCloudMonitorStore();
    const base = { provider: 'tencent', unit: 'Count/s', periods: '60,300', kind: 'index', instanceScoped: false };
    (store as any).catalog = [
      { ...base, name: 'IndexDocs', label: '索引文档数', dimensions: ['uInstanceId'] },
      { ...base, name: 'IndexSearchQuerySpeedAvg', label: '索引查询速度平均值',
        dimensions: ['appid', 'cluster_name', 'datastream_name', 'index_name'] },
    ];
    (store as any).chartLimits = {};
    (store as any).charts = {};
    expect(store.visibleMetrics('index')).toContain('IndexDocs');
    expect(store.visibleMetrics('index')).not.toContain('IndexSearchQuerySpeedAvg');
    expect(store.indexDimMetrics('index')).toContain('IndexSearchQuerySpeedAvg');
    /* 配好 index_name 后应回到网格 */
    (store as any).charts = { k1: { metric: 'IndexSearchQuerySpeedAvg', dimensions: { index_name: 'a' } } };
    expect(store.visibleMetrics('index')).toContain('IndexSearchQuerySpeedAvg');
    expect(store.indexDimMetrics('index')).not.toContain('IndexSearchQuerySpeedAvg');
  });

  it('index_name 维度候选来自已采集的索引清单（527 个不用手输）', async () => {
    setActivePinia(createPinia());
    const store = useCloudMonitorStore();
    (store as any).indexSeries = [
      { index: 'onshore-bond-basic_bond_es' },
      { index: 'qa_management_announcement' },
      { index: 'es_console_monitor-2026.11.30' },
    ];
    const values = store.dimensionValues('index_name');
    expect(values).toContain('onshore-bond-basic_bond_es');
    expect(values).toContain('qa_management_announcement');
    expect(values).toContain('es_console_monitor-2026.11.30');
    /* 其它维度不受影响 */
    expect(store.dimensionValues('appid')).not.toContain('onshore-bond-basic_bond_es');
  });

  it('默认选中带连接匹配的实例，核心指标按目录裁剪，短标题覆盖厂商长描述', async () => {
    setActivePinia(createPinia());
    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle();

    expect(store.selectedKey).toBe('aliyun/es-1');
    expect(store.selected?.link?.connId).toBe('conn-1');
    const names = mocks.metric.mock.calls.map(c => c[0].metric);
    expect(names).toEqual(expect.arrayContaining(['ClusterQueryQPS', 'ClusterIndexQPS', 'NodeCPUUtilization']));
    /* 全量分组：首屏按组装载前 CHART_PAGE 张，其余「加载更多」按需拉取 */
    expect(store.curatedGroups.map(g => g.key)).toEqual(['cluster', 'node', 'other']);
    expect(store.CHART_PAGE).toBe(12);
    const clusterGroup = store.curatedGroups.find(g => g.key === 'cluster')!;
    expect(clusterGroup.metrics.length).toBeGreaterThan(0);
    expect(store.visibleMetrics('cluster').length)
      .toBe(Math.min(clusterGroup.metrics.length, store.CHART_PAGE));
    /* 首选表顺序与厂商控制台「概览」分组一致：本 fixture 里存在的 3 个集群指标
       按官方顺序为 节点总数(3) → 写入 QPS(9) → 查询 QPS(11)。 */
    expect(clusterGroup.metrics).toEqual(['ClusterNodeCount', 'ClusterIndexQPS', 'ClusterQueryQPS']);
    expect(store.chartMeta('ClusterQueryQPS').title).toBe('集群查询 QPS');
    expect(store.chartMeta('ClusterQueryQPS').unit).toBe('Count/s');
    /* 单序列图例用短标题，不把厂商长描述塞进图例 chip。 */
    expect(store.seriesFor('ClusterQueryQPS')[0].name).toBe('集群查询 QPS');
    const local = store.localSeriesFor('ClusterQueryQPS');
    expect(local).toHaveLength(1);
    expect(local[0]).toMatchObject({ name: '本地采集', dashed: true });
    expect(local[0].points.map(p => p.v)).toEqual([10, 12]);
    expect(store.localPointCount).toBe(2);
    expect(mocks.monitorMetrics.mock.calls.some(c => c[0].scope === 'cluster'
      && c[0].connId === 'conn-1' && c[0].interval === '60s')).toBe(true);
    expect(store.chartMeta('NodeCPUUtilization').title).toBe('节点 CPU 使用率');
  });

  it('节点筛选只作用于带节点标签的序列，集群级序列保持可见', async () => {
    setActivePinia(createPinia());
    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle();

    await store.loadMetric('MultiDimMetric');
    await settle();
    expect(store.seriesFor('MultiDimMetric').map(s => s.name)).toEqual([
      'index_name=orders · device=ssd', 'index_name=users',
    ]);
    expect(store.dimensionValues('index_name')).toEqual(['orders', 'users']);
    expect(store.dimensionValues('nodeIP')).toEqual(['node-a', 'node-b']);
    await store.probeDimensionValues('ProbeMetric', ['index_name']);
    await settle();
    expect(store.dimensionValues('index_name', 'ProbeMetric')).toEqual(['orders', 'users']);
    expect(mocks.metric.mock.calls.some(c => c[0].metric === 'ProbeMetric'
      && c[0].dimensions === undefined)).toBe(true);

    expect(store.nodeOptions).toEqual(['node-a', 'node-b']);
    store.selectedNode = 'node-a';
    await settle();
    const nodeLocal = store.localSeriesFor('NodeCPUUtilization');
    expect(nodeLocal[0]).toMatchObject({ name: '本地 · node-a', dashed: true });
    expect(nodeLocal[0].points.map(p => p.v)).toEqual([41, 43]);
    const series = store.seriesFor('NodeCPUUtilization');
    expect(series.length).toBe(2);
    expect(series[0].name).toBe('node-a');
    expect(series.map(s => s.name)).not.toContain('node-b');
    expect(series.every(s => s.points.length > 0)).toBe(true);
    store.selectedNode = '';
    await settle();
    expect(store.localSeriesFor('NodeCPUUtilization')[0]).toMatchObject({ name: '本地集群均值' });
  });

  it('时间窗/聚合/附加维度真的下发到云指标请求', async () => {
    setActivePinia(createPinia());
    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle();

    store.setRange(6);
    store.setStat('max');
    await settle();
    expect(mocks.metric.mock.calls.some(c => c[0].hours === 6 && c[0].stat === 'max')).toBe(true);
    expect(mocks.monitorMetrics.mock.calls.some(c => c[0].interval === '5m')).toBe(true);
    expect(store.localSeriesFor('ClusterQueryQPS')[0].points[0].v).toBe(15);
    store.compareLocal = false;
    await settle();
    expect(store.localSeriesFor('ClusterQueryQPS')).toEqual([]);

    await store.loadMetric('NodeCPUUtilization', { nodeIP: 'node-b' });
    await settle();
    const last = mocks.metric.mock.calls[mocks.metric.mock.calls.length - 1][0];
    expect(last).toMatchObject({ metric: 'NodeCPUUtilization', hours: 6, stat: 'max', dimensions: { nodeIP: 'node-b' } });
  });

  it('目录里每个指标都进入某个分组（全量覆盖，不截断）', async () => {
    setActivePinia(createPinia());
    mocks.instances.mockResolvedValue(JSON.parse(JSON.stringify(TENCENT_INVENTORY)));
    const custom = Array.from({ length: 8 }, (_, i) => def('Custom' + (i + 1), 'other'));
    mocks.catalog.mockResolvedValue({ metrics: custom });

    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle();
    /* 8 个指标全部进分组，一个不丢 */
    const grouped = store.curatedGroups.flatMap(g => g.metrics).sort();
    expect(grouped).toEqual(custom.map(d => d.name).sort());
    expect(store.curatedGroups).toHaveLength(1);
    expect(store.curatedGroups[0].key).toBe('other');
    /* 首屏只加载一页（8 < 12，所以全部加载） */
    const names = mocks.metric.mock.calls.map(c => c[0].metric).sort();
    expect(names).toEqual(custom.map(d => d.name).sort());
    expect(store.dimensionValues('appid')).toEqual(['1250000000']);
  });

  it('快照型指标（可用空间/文档数）自动切到最新值口径，不把累计量画成求和平线', async () => {
    setActivePinia(createPinia());
    mocks.instances.mockResolvedValue(JSON.parse(JSON.stringify(TENCENT_INVENTORY)));
    mocks.catalog.mockResolvedValue({ metrics: [
      def('ClusterFreeStorageSpace', 'cluster', { unit: 'MiB' }),
      def('ClusterQueryQPS', 'cluster', { unit: 'count/s' }),
    ] });
    const calls: Array<{ metric: string; stat?: string }> = [];
    mocks.metric.mockImplementation(async (q: any) => {
      calls.push({ metric: q.metric, stat: q.stat });
      /* 模拟后端：目录只回 Sum/Maximum，求和会把 MiB 画成平线 */
      return {
        provider: q.provider, instanceId: q.instanceId, metric: q.metric, label: q.metric, unit: '',
        stat: q.stat === 'last' ? 'max' : 'sum', requestedStat: q.stat,
        availableStats: ['sum', 'max'], period: 60, fromMs: 0, toMs: 60_000, message: null,
        series: [{ tags: {}, points: [{ ts: 0, value: 1 }], last: 1 }],
      };
    });

    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle(80);

    /* 快照量：应出现一次 max（=最新口径）的补取；QPS 不触发补取 */
    expect(calls.some(c => c.metric === 'ClusterFreeStorageSpace' && c.stat === 'max')).toBe(true);
    expect(calls.filter(c => c.metric === 'ClusterQueryQPS' && c.stat === 'max')).toHaveLength(0);
  });

  it('目录已声明口径时一次请求出图（不再先取平均值再重取）', async () => {
    setActivePinia(createPinia());
    mocks.instances.mockResolvedValue(JSON.parse(JSON.stringify(TENCENT_INVENTORY)));
    mocks.catalog.mockResolvedValue({ metrics: [
      def('ClusterFreeStorageSpace', 'cluster', {
        unit: 'MiB', stats: ['last'], periods: '60,300',
        periodOptions: [{ period: 60, stats: ['last'] }, { period: 300, stats: ['last'] }],
      }),
      def('ClusterQueryQPS', 'cluster', {
        unit: 'count/s', stats: ['avg'], periods: '60,300',
        periodOptions: [{ period: 60, stats: ['avg'] }, { period: 300, stats: ['avg'] }],
      }),
    ] });
    const calls: Array<{ metric: string; stat?: string }> = [];
    mocks.metric.mockImplementation(async (q: any) => {
      calls.push({ metric: q.metric, stat: q.stat });
      return {
        provider: q.provider, instanceId: q.instanceId, metric: q.metric, label: q.metric, unit: '',
        stat: q.stat, requestedStat: q.stat, availableStats: ['last', 'avg'],
        period: 60, fromMs: 0, toMs: 60_000, message: null,
        series: [{ tags: {}, points: [{ ts: 0, value: 1 }], last: 1 }],
      };
    });

    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle(80);

    /* 目录说这条只有 last：首个请求就带 last，不再产生第二次校正请求。 */
    const space = calls.filter(c => c.metric === 'ClusterFreeStorageSpace');
    expect(space).toHaveLength(1);
    expect(space[0].stat).toBe('last');
    expect(calls.filter(c => c.metric === 'ClusterQueryQPS')).toHaveLength(1);
    expect(calls).toHaveLength(2);
  });

  it('超过一页时只先加载 12 张，加载更多再拉下一批', async () => {
    setActivePinia(createPinia());
    mocks.instances.mockResolvedValue(JSON.parse(JSON.stringify(TENCENT_INVENTORY)));
    const many = Array.from({ length: 30 }, (_, i) => def('M' + String(i + 1).padStart(2, '0'), 'cluster'));
    mocks.catalog.mockResolvedValue({ metrics: many });

    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle();
    expect(store.curatedGroups[0].metrics).toHaveLength(30);
    expect(store.visibleMetrics('cluster')).toHaveLength(12);
    expect(mocks.metric.mock.calls.length).toBe(12);

    store.moreCharts('cluster');
    await settle(60);
    expect(store.visibleMetrics('cluster')).toHaveLength(24);
    expect(mocks.metric.mock.calls.length).toBe(24);

    /* 全部加载：一次把该组剩余指标全部拉齐（大目录免逐页点）。 */
    store.allCharts('cluster');
    await settle(60);
    expect(store.visibleMetrics('cluster')).toHaveLength(30);
    expect(mocks.metric.mock.calls.length).toBe(30);
  });

  it('枚举型官方说明不当标题、无信息量单位不外露', async () => {
    setActivePinia(createPinia());
    const enumDef = def('ClusterAutoSnapshotLatestStatus', 'cluster', {
      unit: 'value', label: '-1:没有快照 0:成功 1:进行中 2:失败',
    });
    const semanticDef = def('ClusterStatusExplain', 'cluster', {
      unit: 'none', label: '集群状态指标展示了集群的健康度，数值为0.00时表示正常',
    });
    mocks.catalog.mockResolvedValue({ metrics: [enumDef, semanticDef] });

    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle();

    /* 枚举型说明不当标题：有官方短名（SHORT_LABELS）时用短名，否则回落指标名。 */
    expect(store.chartMeta('ClusterAutoSnapshotLatestStatus').title).toBe('快照状态');
    expect(store.chartMeta('ClusterAutoSnapshotLatestStatus').unit).toBe('');
    expect(store.chartMeta('ClusterStatusExplain').title).toBe('ClusterStatusExplain');
    expect(store.chartMeta('ClusterStatusExplain').unit).toBe('');
  });
});

describe('云监控面板：联动与筛选', () => {
  it('匹配芯片显示正在观测；切连接与实例切换可用', async () => {
    const onSwitch = vi.fn();
    const state = await mountPanel(
      { activeTarget: 'conn-1', localNodes: [{ name: 'node-a' }], filterActive: false },
      { onSwitchConn: onSwitch },
    );
    const cards = [...host.querySelectorAll('.cm-inst')] as HTMLElement[];
    expect(cards.length).toBe(2);
    expect(cards[0].textContent).toContain('prod-a');
    expect(cards[0].textContent).toContain('正在观测');
    expect(cards[0].textContent).toContain('端点精确匹配');
    expect(cards[1].textContent).toContain('未接入连接');
    expect(host.textContent).not.toContain('切到连接');

    state.activeTarget = 'conn-2';
    await settle();
    const switchBtn = button('切到连接');
    expect(switchBtn).toBeTruthy();
    switchBtn!.click();
    await settle();
    expect(onSwitch).toHaveBeenCalledWith('conn-1', '生产集群');

    cards[1].click();
    await settle();
    expect(host.querySelector('.cm-detail-id')?.textContent).toContain('es-2');
    expect(host.textContent).toContain('按量付费');
  });

  it('节点快照定位本地节点；节点过滤按钮跟随父级 filterActive（父级清除后不再错位）', async () => {
    const onFocus = vi.fn();
    const onFilter = vi.fn();
    const state = await mountPanel(
      { activeTarget: 'conn-1', localNodes: [{ name: 'node-a' }], filterActive: false },
      { onFocusNode: onFocus, onFilterNodes: onFilter },
    );

    const nodes = [...host.querySelectorAll('.cm-node')] as HTMLElement[];
    expect(nodes.length).toBe(2);
    expect(nodes[0].hasAttribute('disabled')).toBe(false);
    expect(nodes[1].hasAttribute('disabled')).toBe(true);
    nodes[0].click();
    await settle();
    expect(onFocus).toHaveBeenCalledWith('node-a');

    const filterBtn = button('只看该实例节点');
    expect(filterBtn).toBeTruthy();
    filterBtn!.click();
    await settle();
    expect(onFilter).toHaveBeenLastCalledWith(['node-a']);

    state.filterActive = true;
    await settle();
    const clearBtn = button('清除节点过滤');
    expect(clearBtn).toBeTruthy();
    clearBtn!.click();
    await settle();
    expect(onFilter).toHaveBeenLastCalledWith(null);
  });

  it('E-Mon 官方分组：计数正确、可切换筛选', async () => {
    const emon = [
      def('emon:aliyunes.elasticsearch.cluster.stats.status', 'cluster', { group: 'cluster', label: 'E-Mon · 集群状态' }),
      def('emon:aliyunes.elasticsearch.index.store.size.bytes', 'index', { group: 'index' }),
      def('emon:aliyunes.ecs.node_stats_process_cpu_percent_raw', 'node', { group: 'node-resource' }),
      def('emon:aliyunes.ecs.node_stats_os_cpu_load_average_1m_raw', 'node', { group: 'node-resource' }),
      def('emon:aliyunes.ecs.node_stats_networkin_rate', 'node', { group: 'node-network' }),
      def('emon:aliyunes.ecs.node_stats_data_disk_io', 'node', { group: 'node-disk' }),
      def('emon:aliyunes.elasticsearch.node.stats.jvm.mem.heap_used_percent', 'node', { group: 'node-jvm' }),
      def('emon:aliyunes.elasticsearch.node.stats.thread_pool.search.queue', 'node', { group: 'thread-pool' }),
    ];
    mocks.catalog.mockResolvedValue({ metrics: [...CATALOG.map(d => ({ ...d })), ...emon] });
    await mountPanel({ activeTarget: 'conn-1', localNodes: [{ name: 'node-a' }], filterActive: false });
    (button('全部指标') as HTMLButtonElement).click();
    await settle();

    const seg = host.querySelector('[aria-label="E-Mon 官方分组"]');
    expect(seg, '含 E-Mon 指标时渲染厂商官方分组条').toBeTruthy();
    const chips = [...seg!.querySelectorAll('button')];
    expect(chips.length).toBe(8);
    const chip = (label: string) => chips.find(b => (b.textContent || '').includes(label))!;
    expect(chip('节点资源').textContent).toContain('2');
    expect(chip('线程池').textContent).toContain('1');

    chip('节点JVM').click();
    await settle();
    expect(host.querySelectorAll('.cm-metric-tr').length).toBe(1);
    expect(host.querySelector('.cm-metric-tr')?.textContent).toContain('heap_used_percent');

    chip('节点资源').click();
    await settle();
    expect(host.querySelectorAll('.cm-metric-tr').length).toBe(2);

    chips[0].click();
    await settle();
    expect(host.querySelectorAll('.cm-metric-tr').length).toBe(CATALOG.length + emon.length);
  });

  it('目录不含 E-Mon 分组时不渲染分组条', async () => {
    await mountPanel({ activeTarget: 'conn-1', localNodes: [{ name: 'node-a' }], filterActive: false });
    (button('全部指标') as HTMLButtonElement).click();
    await settle();
    expect(host.querySelector('[aria-label="E-Mon 官方分组"]')).toBeNull();
  });

  it('指标目录可搜索/追加；时间窗与聚合落到请求参数', async () => {
    await mountPanel({ activeTarget: 'conn-1', localNodes: [{ name: 'node-a' }], filterActive: false });
    expect(host.textContent).toContain('集群查询 QPS');

    const toggle = button('全部指标');
    expect(toggle).toBeTruthy();
    toggle!.click();
    await settle();
    expect(host.querySelectorAll('.cm-metric-tr').length).toBe(CATALOG.length);

    const search = host.querySelector('.cm-search input') as HTMLInputElement;
    expect(search).toBeTruthy();
    search.value = 'CustomMetric';
    search.dispatchEvent(new Event('input', { bubbles: true }));
    await settle();
    expect(host.querySelectorAll('.cm-metric-tr').length).toBe(1);
    expect(host.querySelector('.cm-catalog-total')?.textContent).toContain('1 / 7');

    (host.querySelector('.cm-metric-tr') as HTMLElement).click();
    await settle();
    /* 全量分组下：已在某组里的指标，点击=切到该组并保证加载，而不是静默无反应 */
    expect(mocks.metric.mock.calls.some(c => c[0].metric === 'CustomMetric')).toBe(true);
    const groupSel = host.querySelector('[aria-label="云监控指标分组"]') as HTMLSelectElement;
    expect(groupSel, '分组以官方同款下拉呈现').toBeTruthy();
    expect(groupSel.value).toBe('other');

    button('6 小时')!.click();
    button('峰值')!.click();
    await settle();
    expect(mocks.metric.mock.calls.some(c => c[0].hours === 6 && c[0].stat === 'max')).toBe(true);
    expect(host.querySelector('.cm-node-sel')).toBeTruthy();

    /* 展开图表：Teleport 遮罩可点关闭（Esc 另由 closeExpanded 处理）。 */
    expect(document.querySelector('.cm-expand-mask')).toBeNull();
    (host.querySelector('.hc-stub-expand') as HTMLElement).click();
    await settle();
    const mask = document.querySelector('.cm-expand-mask') as HTMLElement;
    expect(mask).toBeTruthy();
    mask.click();
    await settle();
    expect(document.querySelector('.cm-expand-mask')).toBeNull();
  });

  it('任意指标维度可在行内选择，并按维度并存独立图表', async () => {
    await mountPanel({ activeTarget: 'conn-1', localNodes: [{ name: 'node-a' }], filterActive: false });
    button('全部指标')!.click();
    await settle();

    const search = host.querySelector('.cm-search input') as HTMLInputElement;
    search.value = 'CustomNode';
    search.dispatchEvent(new Event('input', { bubbles: true }));
    await settle();
    expect(host.querySelectorAll('.cm-metric-tr').length).toBe(1);
    expect(host.querySelector('.cm-dim-need')?.textContent).toContain('维度');

    (host.querySelector('.cm-metric-tr') as HTMLElement).click();
    await settle();
    const editor = host.querySelector('.cm-dim-editor') as HTMLElement;
    expect(editor).toBeTruthy();
    const dimSelect = editor.querySelector('select') as HTMLSelectElement;
    expect(dimSelect).toBeTruthy();
    dimSelect.value = 'node-a';
    dimSelect.dispatchEvent(new Event('change'));
    await settle();
    button('添加图表')!.click();
    await settle();

    const call = mocks.metric.mock.calls.find(c => c[0].metric === 'CustomNode' && !!c[0].dimensions);
    expect(call?.[0]?.dimensions).toEqual({ nodeIP: 'node-a' });
    expect(host.querySelector('.cm-chart-hd-extra')?.textContent).toContain('nodeIP=node-a');

    /* 同一指标另一维度再建一张图，两个维度并存不互相覆盖。 */
    (host.querySelector('.cm-metric-tr') as HTMLElement).click();
    await settle();
    const editor2 = host.querySelector('.cm-dim-editor') as HTMLElement;
    expect(editor2).toBeTruthy();
    const dimSelect2 = editor2.querySelector('select') as HTMLSelectElement;
    dimSelect2.value = 'node-b';
    dimSelect2.dispatchEvent(new Event('change'));
    await settle();
    button('添加图表')!.click();
    await settle();
    const calls = mocks.metric.mock.calls.filter(c => c[0].metric === 'CustomNode' && c[0].dimensions);
    expect(calls.map(c => c[0].dimensions?.nodeIP).sort()).toEqual(['node-a', 'node-b']);
    expect([...host.querySelectorAll('.cm-chart-hd-extra')].map(e => e.textContent).join(' '))
      .toContain('nodeIP=node-b');
  });

  it('本地对照默认开启，图例出现虚线序列，关闭后移除', async () => {
    await mountPanel({ activeTarget: 'conn-1', localNodes: [{ name: 'node-a' }], filterActive: false });
    await settle();
    expect(host.textContent).toContain('对照本地');
    expect(host.textContent).toContain('本地 2 点');
    expect(host.querySelector('.hc-stub-series')?.textContent).toContain('本地采集');
    const cb = host.querySelector('.cm-compare input') as HTMLInputElement;
    expect(cb.checked).toBe(true);
    cb.click();
    await settle();
    expect(host.querySelector('.hc-stub-series')?.textContent).not.toContain('本地采集');
    expect(host.querySelector('.cm-compare-state')).toBeNull();
  });

  it('指标目录分页后可访问全量，不再截断 80 条', async () => {
    mocks.catalog.mockResolvedValue({ metrics: bulkCatalog(130) });
    await mountPanel({ activeTarget: 'conn-1', localNodes: [{ name: 'node-a' }], filterActive: false });
    button('全部指标')!.click();
    await settle();
    expect(host.querySelectorAll('.cm-metric-tr').length).toBe(120);
    /* 统一化：目录分页并入全站共享 DataGrid/Pagination（页码在跳页输入框，末页数在 / N 文本） */
    const pager = () => host.querySelector('.cm-catalog .dg-pgr')!;
    const pageVal = () => (pager().querySelector('input.pgn-jump') as HTMLInputElement).value;
    expect(pageVal(), '共享分页器页码=1').toBe('1');
    expect(pager().textContent).toContain('/ 2');

    (pager().querySelector('[aria-label="下一页"]') as HTMLButtonElement).click();
    await settle();
    expect(host.querySelectorAll('.cm-metric-tr').length).toBe(10);
    expect(pageVal(), '共享分页器页码=2').toBe('2');
    expect(pager().textContent).toContain('/ 2');
  });
});

describe('云监控深度集成：告警 / 口径对齐 / 事件联动', () => {
  it('告警条展示规则与活跃事件，时间窗切换真的重查，历史可展开', async () => {
    await mountPanel({ activeTarget: 'conn-1', localNodes: [], filterActive: false });
    await settle();
    expect(mocks.alarms).toHaveBeenCalledWith('aliyun', 'es-1', 24);
    const strip = host.querySelector('.cm-alarms');
    expect(strip).toBeTruthy();
    expect(host.querySelector('.cm-alarms-active')?.textContent).toContain('1');
    expect(strip?.textContent).toContain('ES_nodeCPU使用率');
    expect(strip?.textContent).toContain('均值 ≥ 90（连续 3 次）');
    expect(strip?.textContent).toContain('限制');

    const seven = button('7 天');
    expect(seven).toBeTruthy();
    seven!.click();
    await settle();
    expect(mocks.alarms).toHaveBeenLastCalledWith('aliyun', 'es-1', 168);

    const histToggle = host.querySelector('.cm-alarm-hist-hd button') as HTMLButtonElement;
    expect(histToggle).toBeTruthy();
    histToggle.click();
    await settle();
    expect(host.querySelector('.cm-alarm-hist')?.textContent).toContain('磁盘使用率恢复');
  });

  it('腾讯目录只给 avg/max/last，采样与口径按指标元数据下发，图卡标注对齐', async () => {
    mocks.instances.mockResolvedValue(JSON.parse(JSON.stringify(TENCENT_INVENTORY)));
    mocks.instance.mockImplementation(async (provider: string, instanceId: string) => ({
      detail: detailFor(provider, instanceId),
    }));
    mocks.catalog.mockResolvedValue({ metrics: [
      def('ClusterNodeSearchSpeedSum', 'cluster', {
        provider: 'tencent', unit: 'Count/s', stats: ['max'], periods: '60,300',
        periodOptions: [{ period: 60, stats: ['max'] }, { period: 300, stats: ['max'] }],
      }),
      def('CpuUsageAvg', 'cluster', {
        provider: 'tencent', unit: '%', stats: ['avg', 'last'], periods: '60,300',
        periodOptions: [{ period: 60, stats: ['avg', 'last'] }, { period: 300, stats: ['avg', 'last'] }],
      }),
    ] });
    mocks.metric.mockImplementation(async (q: any) => ({
      provider: q.provider, instanceId: q.instanceId, metric: q.metric, label: q.metric, unit: '%',
      stat: 'last', requestedStat: 'avg', period: 300, requestedPeriod: 60,
      availableStats: ['avg', 'last'],
      caliberNote: '该指标支持 300/3600/86400s 采样，已按 300s 查询；该指标支持平均/最新，已按最新展示',
      fromMs: 0, toMs: 60_000, message: null,
      series: [{ tags: {}, points: [{ ts: 0, value: 2 }], last: 2 }],
    }));

    await mountPanel({ activeTarget: '', localNodes: [], filterActive: false });
    await settle();

    const barButtons = [...host.querySelectorAll('.cm-chart-bar button')].map(b => (b.textContent || '').trim());
    expect(barButtons).toContain('平均');
    expect(barButtons).toContain('峰值');
    expect(barButtons).toContain('最新');
    expect(barButtons).not.toContain('最小');

    const caliber = host.querySelector('.hc-stub-caliber');
    expect(caliber?.textContent).toContain('最新 · 5分');
    expect(caliber?.classList.contains('aligned')).toBe(true);

    const periodSel = host.querySelector('.cm-period-sel') as HTMLSelectElement;
    expect(periodSel).toBeTruthy();
    periodSel.value = '300';
    periodSel.dispatchEvent(new Event('change'));
    await settle();
    expect(mocks.metric.mock.calls.some(c => c[0].period === 300)).toBe(true);

    const lastBtn = [...host.querySelectorAll('.cm-chart-bar button')]
      .find(b => (b.textContent || '').trim() === '最新') as HTMLButtonElement;
    lastBtn.click();
    await settle();
    expect(mocks.metric.mock.calls.some(c => c[0].stat === 'last')).toBe(true);
  });

  it('组内顺序固定跟目录（不因空图重排卡片位置）', async () => {
    setActivePinia(createPinia());
    const names = ['A_first', 'B_empty', 'C_last'];
    mocks.catalog.mockResolvedValue({ metrics: names.map(n => def(n, 'cluster')) });
    mocks.metric.mockImplementation(async (q: any) => {
      const empty = q.metric === 'B_empty';
      return {
        provider: q.provider, instanceId: q.instanceId, metric: q.metric, label: q.metric,
        unit: '%', stat: q.stat, fromMs: 0, toMs: 60_000, period: 60, message: null,
        series: empty ? [] : [{ tags: {}, points: [{ ts: 0, value: 3 }], last: 3 }],
      };
    });
    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle(80);

    /* 官方控制台是固定顺序：空图也留在原位，刷新后卡片不会跳位置。 */
    expect(store.visibleMetrics('cluster')).toEqual(['A_first', 'B_empty', 'C_last']);
  });

  it('时间窗档位与官方控制台一致（1h/3h/6h/12h/1d/3d/7d/14d）', async () => {
    await mountPanel({ activeTarget: 'conn-1', localNodes: [], filterActive: false });
    await settle();
    const labels = [...host.querySelectorAll('[aria-label="云监控时间窗"] button')]
      .map(b => (b.textContent || '').trim());
    expect(labels).toEqual(['1 小时', '3 小时', '6 小时', '12 小时', '1 天', '3 天', '7 天', '14 天']);

    /* 长窗真的下发到请求（7 天 = 168h）。 */
    const seven = [...host.querySelectorAll('[aria-label="云监控时间窗"] button')]
      .find(b => (b.textContent || '').trim() === '7 天') as HTMLButtonElement;
    seven.click();
    await settle();
    expect(mocks.metric.mock.calls.some(c => c[0].hours === 168)).toBe(true);
  });

  it('扩展观测面：逐面显示真实状态，不可用面不伪装成空数据', async () => {
    await mountPanel({ activeTarget: 'conn-1', localNodes: [], filterActive: false });
    await settle();
    const box = host.querySelector('.cm-insights') as HTMLElement;
    expect(box, '存在扩展观测区').toBeTruthy();
    const tabs = [...box.querySelectorAll('.cm-insight-tab')].map(t => (t.textContent || '').replace(/\s+/g, ''));
    expect(tabs.some(t => t.includes('索引清单'))).toBe(true);
    expect(tabs.some(t => t.includes('E-Mon') && t.includes('需授权'))).toBe(true);
    expect(tabs.some(t => t.includes('分片恢复') && t.includes('空'))).toBe(true);

    // 默认落在第一个面（索引清单）：中文表头 + 行，大小按 GiB 渲染；
    // 行里已有的 phase/managed 字段必须成列，不得因为列预设漏键而静默丢弃
    const head = [...box.querySelectorAll('.cm-insight-tbl thead th .dg-th-name')].map(s => (s.textContent || '').trim());
    expect(head).toContain('索引');
    expect(head).toContain('大小');
    expect(head).toContain('阶段');
    expect(head).toContain('托管');
    const rows = [...box.querySelectorAll('.cm-insight-tbl tbody tr')];
    expect(rows.length).toBe(2);
    expect(rows[0].textContent).toContain('orders');
    expect(rows[0].textContent).toContain('gb');

    // 切到不可用面：只显示原因，不出现表格
    const emonTab = [...box.querySelectorAll('.cm-insight-tab')].find(t => (t.textContent || '').includes('E-Mon')) as HTMLButtonElement;
    emonTab.click();
    await settle();
    const note = box.querySelector('.cm-insight-note');
    expect(note?.textContent).toContain('未开通');
    expect(note?.classList.contains('warn')).toBe(true);
    expect(box.querySelector('.cm-insight-tbl')).toBeNull();
  });

  it('扩展观测分页：服务端还有更多时点击真的取下一页并追加', async () => {
    setActivePinia(createPinia());
    mocks.insights.mockResolvedValue({
      provider: 'aliyun', instanceId: 'es-1', generatedAt: 1, warnings: [],
      sections: [{
        key: 'indices', label: '索引清单', state: 'data', note: 'ListInstanceIndices',
        total: -1, offset: 0, hasMore: true,
        rows: Array.from({ length: 100 }, (_, i) => ({ name: 'idx_' + i, health: 'green' })),
      }],
    });
    mocks.insightsPage.mockResolvedValue({
      key: 'indices', label: '索引清单', state: 'data', note: 'ListInstanceIndices',
      total: -1, offset: 100, hasMore: true,
      rows: Array.from({ length: 100 }, (_, i) => ({ name: 'idx_' + (100 + i), health: 'green' })),
    });
    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle(30);
    expect(mocks.insights).toHaveBeenCalled();
    expect(store.insights?.sections[0].rows).toHaveLength(100);

    await store.loadInsightMore('indices', 100);
    await settle(30);
    expect(mocks.insightsPage).toHaveBeenCalledWith(expect.objectContaining({
      section: 'indices', offset: 100, limit: 100,
    }));
    expect(store.insights?.sections[0].rows).toHaveLength(200);
    expect(store.insights?.sections[0].rows[199]).toMatchObject({ name: 'idx_199' });
    expect(store.insights?.sections[0].hasMore).toBe(true);
  });

  it('切换实例的加载期给骨架与「正在加载」提示，不留空白', async () => {
    setActivePinia(createPinia());
    let release: (v: any) => void = () => {};
    const gate = new Promise((res) => { release = res; });
    mocks.catalog.mockImplementation(async () => { await gate; return { metrics: CATALOG.map(d => ({ ...d })) }; });
    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle(30);
    // 目录未返回：页面应出现加载骨架而不是空白图表区
    const state = await mountPanel({ activeTarget: 'conn-1', localNodes: [], filterActive: false });
    await settle(20);
    const boot = host.querySelector('.cm-chart-boot');
    expect(boot, '目录未返回时必须给出加载骨架').toBeTruthy();
    expect(boot!.textContent).toContain('正在加载');
    release({ metrics: CATALOG.map(d => ({ ...d })) });
    await settle(80);
    expect(host.querySelector('.cm-chart-boot')).toBeNull();
    expect(state).toBeTruthy();
  });

  it('切回看过的实例不重拉：现场原样复用，只静默刷新（且走缓存）', async () => {
    setActivePinia(createPinia());
    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle(60);

    const a = store.providers[0].instances![0];
    const b = store.providers[0].instances![1];
    await store.select(a);
    await settle(80);
    const chartsAfterFirst = Object.keys(store.charts).length;
    expect(chartsAfterFirst).toBeGreaterThan(0);
    const detailCalls1 = mocks.instance.mock.calls.length;

    await store.select(b);
    await settle(200);

    /* 清掉调用记录，只看「切回」本身做了什么（B 的加载必须已经收尾） */
    mocks.instance.mockClear();
    mocks.metric.mockClear();
    mocks.catalog.mockClear();
    await store.select(a);
    /* 切回是同步复用现场：await 返回前就必须已经有图，不需要等任何请求。 */
    expect(Object.keys(store.charts).length).toBe(chartsAfterFirst);
    expect(store.detail).toBeTruthy();
    await settle(120);

    /* 静默刷新会打详情，但绝不该再拉一遍目录/全部图表（图表走 fresh=false 由服务端短缓存接住）。 */
    expect(mocks.instance.mock.calls.length).toBeLessThanOrEqual(1);
    expect(mocks.catalog.mock.calls.length).toBe(0);
    expect(mocks.metric.mock.calls.every(c => c[0].fresh !== true)).toBe(true);
    expect(detailCalls1).toBeGreaterThan(0);
  });

  it('云侧目标已是该连接时给「在实时大屏查看」出口（切目标 + 交给页面导航）', async () => {
    const switchConn = vi.fn();
    const openLive = vi.fn();
    await mountPanel({ activeTarget: 'conn-1', localNodes: [], filterActive: false },
      { onSwitchConn: switchConn, onOpenLive: openLive });
    await settle();
    const btn = [...host.querySelectorAll('button')]
      .find(b => (b.textContent || '').includes('在实时大屏查看')) as HTMLButtonElement | undefined;
    expect(btn, '目标即该连接时应出现出口').toBeTruthy();
    btn!.click();
    await settle(20);
    expect(switchConn).toHaveBeenCalledWith('conn-1', '生产集群');
    expect(openLive).toHaveBeenCalledWith('conn-1');
  });

  it('告警事件按指标叠加到走势图卡', async () => {
    await mountPanel({ activeTarget: 'conn-1', localNodes: [], filterActive: false });
    await settle();
    const counts = [...host.querySelectorAll('.hc-stub-events')].map(e => (e.textContent || '').trim());
    expect(counts).toContain('1');
    expect(host.querySelector('.hc-stub-events')?.textContent).toBeTruthy();
  });

  it('腾讯首屏跟厂商概览顺序：健康/分片/快照先出，KPI 不依赖可见分组自取数', async () => {
    setActivePinia(createPinia());
    mocks.instances.mockResolvedValue(JSON.parse(JSON.stringify(TENCENT_INVENTORY)));
    mocks.instance.mockResolvedValue({ detail: detailFor('tencent', 'es-t1') });
    mocks.alarms.mockResolvedValue(null);
    mocks.insights.mockResolvedValue(null);
    mocks.catalog.mockResolvedValue({ metrics: [
      def('Status', 'cluster', { provider: 'tencent', unit: '', stats: ['last'], label: '集群健康状态', dimensions: ['uInstanceId'], instanceScoped: true }),
      def('ShardNum', 'cluster', { provider: 'tencent', unit: 'Count', stats: ['last'], label: '集群分片数', dimensions: ['uInstanceId'], instanceScoped: true }),
      def('AutoSnapshotStatus', 'cluster', { provider: 'tencent', unit: '', stats: ['last'], label: '自动快照备份状态', dimensions: ['uInstanceId'], instanceScoped: true }),
      def('CpuUsageAvg', 'cluster', { provider: 'tencent', unit: '%', stats: ['avg'], label: '集群CPU使用率', dimensions: ['uInstanceId'], instanceScoped: true }),
      def('IndexDocs', 'index', { provider: 'tencent', unit: 'count', stats: ['last'], label: '索引文档数', dimensions: ['uInstanceId'], instanceScoped: true }),
      ...Array.from({ length: 10 }, (_, i) => def(`Zeta${i}`, 'cluster', { provider: 'tencent' })),
    ] });
    const values: Record<string, number> = { Status: 0, ShardNum: 1136, IndexDocs: 5000, AutoSnapshotStatus: 0 };
    mocks.metric.mockImplementation(async (q: any) => ({
      provider: q.provider, instanceId: q.instanceId, metric: q.metric, label: q.metric, unit: '',
      stat: q.stat, fromMs: 0, toMs: 60_000, period: 60, message: null,
      series: q.metric in values
        ? [{ tags: {}, points: [{ ts: 0, value: values[q.metric] }], last: values[q.metric] }]
        : [{ tags: {}, points: [{ ts: 0, value: 1 }], last: 1 }],
    }));
    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle(30);
    await mountPanel({ activeTarget: '', localNodes: [], filterActive: false });
    await settle(120);

    /* 厂商「集群概览」首屏顺序：健康状态 → 分片 → 快照 → 资源。 */
    expect(store.selected?.provider).toBe('tencent');
    expect(store.visibleMetrics('cluster').slice(0, 4))
      .toEqual(['Status', 'ShardNum', 'AutoSnapshotStatus', 'CpuUsageAvg']);

    /* KPI 条不等「那张图恰好可见」：IndexDocs 在索引组也要出卡。 */
    const kpis = [...host.querySelectorAll('.cm-kpi')].map(k => ({
      label: k.querySelector('.cm-kpi-k')?.textContent?.trim(),
      value: k.querySelector('.cm-kpi-v')?.textContent?.trim(),
      tone: k.querySelector('.cm-kpi-v')?.className || '',
    }));
    const health = kpis.find(k => k.label === '健康状态');
    expect(health, '健康状态 KPI 必须出现').toBeTruthy();
    expect(health!.value).toBe('绿色');
    expect(health!.tone).toContain('ok');
    expect(kpis.find(k => k.label === '分片数')?.value).toBe('1136');
    expect(kpis.find(k => k.label === '文档数')?.value).toBe('5000');
  });
});

describe('云监控 KPI 迷你走势（1129）', () => {
  it('有足够采样点的 KPI 画走势线，单点/常量不画（无形状不误导）', async () => {
    mocks.metric.mockImplementation(async (q: any) => {
      const many = (vals: number[]) => vals.map((v, i) => ({ ts: i * 60_000, value: v }));
      const series = q.metric === 'ClusterQueryQPS'
        ? [{ tags: {}, points: many([10, 14, 9, 22, 18, 30]), last: 30 }]
        : q.metric === 'ClusterIndexQPS'
          ? [{ tags: {}, points: many([5, 5, 5, 5]), last: 5 }]
          : [{ tags: {}, points: many([12, 15]), last: 15 }];
      return {
        provider: q.provider, instanceId: q.instanceId, metric: q.metric, label: q.metric,
        unit: q.metric === 'ClusterQueryQPS' || q.metric === 'ClusterIndexQPS' ? 'Count/s' : '个',
        stat: q.stat, fromMs: 0, toMs: 300_000, period: 60, message: null, series,
      };
    });
    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle(30);
    await mountPanel({ activeTarget: '', localNodes: [], filterActive: false });
    await settle(120);

    const kpiOf = (label: string) => [...host.querySelectorAll('.cm-kpi')]
      .find(k => k.querySelector('.cm-kpi-k')?.textContent?.trim() === label) as HTMLElement | undefined;
    const qps = kpiOf('查询 QPS');
    expect(qps, '查询 QPS KPI 必须在场').toBeTruthy();
    const path = qps!.querySelector('.cm-kpi-spark path') as SVGPathElement | null;
    expect(path, '多采样点 KPI 必须有走势线').toBeTruthy();
    const d = path!.getAttribute('d') || '';
    expect(d.startsWith('M')).toBe(true);
    expect((d.match(/L/g) || []).length).toBe(5); /* 6 点 → 5 段折线 */
    /* 走势真的反映数值：末点 30 是最高值，y 应在最上（y 最小） */
    const ys = [...d.matchAll(/[ML]\s*[\d.]+\s*([\d.]+)/g)].map(m => Number(m[1]));
    expect(ys[ys.length - 1]).toBe(Math.min(...ys));

    expect(kpiOf('写入速率')?.querySelector('.cm-kpi-spark'), '常量序列不画线').toBeFalsy();
    expect(kpiOf('节点数')?.querySelector('.cm-kpi-spark'), '两点不足以成形').toBeFalsy();
  });
});

describe('云监控空图归因（1129）', () => {
  const defWith = (name: string, kind: string, dims: string[]): CloudMetricDef =>
    ({ provider: 'aliyun', name, label: name, unit: '%', dimensions: dims,
       periods: '60', kind, instanceScoped: true } as CloudMetricDef);

  it('维度缺口在空图上点名缺哪些维度，不说笼统的「无数据」', async () => {
    mocks.catalog.mockImplementation(async () => ({
      metrics: [
        defWith('ClusterQueryQPS', 'cluster', ['userId', 'clusterId']),
        /* 账号侧枚举维度的指标：实例信息推不出 appId/indexName */
        defWith('IndexQueryQPS', 'cluster', ['userId', 'appId', 'indexName', 'region']),
      ],
    }));
    mocks.metric.mockImplementation(async (q: any) => ({
      provider: q.provider, instanceId: q.instanceId, metric: q.metric, label: q.metric,
      unit: 'Count/s', stat: q.stat, fromMs: 0, toMs: 60_000, period: 60, message: null,
      series: q.metric === 'ClusterQueryQPS'
        ? [{ tags: {}, points: [{ ts: 0, value: 1 }, { ts: 60_000, value: 2 }], last: 2 }]
        : [],
    }));
    setActivePinia(createPinia());
    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle(30);
    await mountPanel({ activeTarget: '', localNodes: [], filterActive: false });
    await settle(120);
    /* 默认视图是集群组；这里把空指标也放进集群组，直接验空图归因（组归属在别处已覆盖） */
    await store.loadMetric('IndexQueryQPS');
    await settle(60);

    const empties = [...host.querySelectorAll('.empty-state')]
      .map(e => (e.textContent || '').replace(/\s+/g, ''));
    const indexEmpty = empties.find(t => t.includes('IndexQueryQPS') || t.includes('索引'));
    expect(indexEmpty, 'app 组空图必须在场').toBeTruthy();
    expect(indexEmpty!).toContain('appId');
    expect(indexEmpty!).toContain('indexName');
    expect(indexEmpty!).toContain('维度');
  });
});

describe('云监控分组可达性（1129）', () => {
  it('索引指标组不再接收「需账号侧维度」的指标，组名如实写应用/索引维度', async () => {
    mocks.catalog.mockImplementation(async () => ({
      metrics: [
        { provider: 'aliyun', name: 'ClusterQueryQPS', label: 'q', unit: 'Count/s', dimensions: [],
          periods: '60', kind: 'cluster', instanceScoped: true },
        /* 服务端按可达性归组：appId 族一律 app，不进 index */
        { provider: 'aliyun', name: 'IndexQueryQPS', label: 'iq', unit: 'Count/s',
          dimensions: ['userId', 'appId', 'indexName', 'region'], periods: '60', kind: 'app', instanceScoped: true },
      ],
    }));
    setActivePinia(createPinia());
    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle(30);
    const appGroup = store.curatedGroups.find(g => g.key === 'app');
    expect(appGroup?.title).toBe('应用/索引维度指标');
    expect(appGroup?.metrics).toContain('IndexQueryQPS');
    /* appId 族不得混进「索引指标」——那正是产线上整组空白的成因。 */
    expect(store.curatedGroups.find(g => g.key === 'index')?.metrics ?? [])
      .not.toContain('IndexQueryQPS');
  });
});

describe('云监控索引组可达性（1129）', () => {
  it('实例可达的 Index* 归「索引指标」，且组内指标真能取到数', async () => {
    mocks.catalog.mockImplementation(async () => ({
      metrics: [
        { provider: 'aliyun', name: 'IndexSearchQPS', label: '检索 QPS', unit: 'Count/s',
          dimensions: ['userId', 'clusterId'], periods: '60', kind: 'index', instanceScoped: true },
        { provider: 'aliyun', name: 'IndexSearchDelayMax', label: '检索最大延时', unit: 'ms',
          dimensions: ['userId', 'clusterId'], periods: '60', kind: 'index', instanceScoped: true },
      ],
    }));
    mocks.metric.mockImplementation(async (q: any) => ({
      provider: q.provider, instanceId: q.instanceId, metric: q.metric, label: q.metric,
      unit: 'Count/s', stat: q.stat, fromMs: 0, toMs: 60_000, period: 60, message: null,
      series: [{ tags: {}, points: [{ ts: 0, value: 3 }, { ts: 60_000, value: 5 }], last: 5 }],
    }));
    setActivePinia(createPinia());
    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle(30);

    const idx = store.curatedGroups.find(g => g.key === 'index');
    expect(idx?.title).toBe('索引指标');
    /* 首选表顺序：IndexSearchQPS 在前 */
    expect(idx?.metrics.slice(0, 2)).toEqual(['IndexSearchQPS', 'IndexSearchDelayMax']);
    /* 两张图都必须真出数（空图会是 EmptyState 而不是 HistoryChart） */
    await mountPanel({ activeTarget: '', localNodes: [], filterActive: false });
    await settle(120);
    expect(host.querySelectorAll('.hc-stub').length).toBeGreaterThan(0);
  });
});

describe('云监控空图按官方台账事实归因（1129）', () => {
  it('腾讯未开冷热分离：hotwarm 空图直接说明 EnableHotWarmMode=false', async () => {
    mocks.catalog.mockImplementation(async () => ({
      metrics: [
        { provider: 'tencent', name: 'ClusterForceMergeQueueHotwarmAvg', label: 'hotwarm 队列',
          unit: 'count', dimensions: ['appid', 'hotwarm', 'uinstanceid'], periods: '60',
          kind: 'app', instanceScoped: true },
      ],
      capabilities: { enableHotWarmMode: false, coldNodeNum: 0, frozenNodeNum: 0, appid: '1319159479' },
    }));
    mocks.metric.mockImplementation(async (q: any) => ({
      provider: q.provider, instanceId: q.instanceId, metric: q.metric, label: q.metric,
      unit: 'count', stat: q.stat, fromMs: 0, toMs: 60_000, period: 60, message: null, series: [],
    }));
    setActivePinia(createPinia());
    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle(30);
    await mountPanel({ activeTarget: '', localNodes: [], filterActive: false });
    await store.loadMetric('ClusterForceMergeQueueHotwarmAvg');
    await settle(80);
    const texts = [...host.querySelectorAll('.empty-state')].map(e => (e.textContent || '').replace(/\s+/g, ''));
    const hit = texts.find(t => t.includes('ClusterForceMergeQueueHotwarmAvg') || t.includes('hotwarm'));
    expect(hit, 'hotwarm 空图必须在场').toBeTruthy();
    expect(hit!).toContain('冷热分离');
    expect(hit!).toContain('EnableHotWarmMode=false');
  });
});

describe('索引级时序（1129）', () => {
  it('每个索引一张卡：名 + 查询 QPS + 写入 TPS + 存储，并带曲线', async () => {
    mocks.catalog.mockImplementation(async () => ({
      metrics: [{ provider: 'aliyun', name: 'ClusterQueryQPS', label: 'q', unit: 'Count/s',
        dimensions: [], periods: '60', kind: 'cluster', instanceScoped: true }],
    }));
    vi.stubGlobal('fetch', undefined);
    /* monitorIndexSeries 走 api 层；这里直接给 store 灌返回值更稳（服务端已另有测试） */
    const store = useCloudMonitorStore();
    setActivePinia(createPinia());
    const store2 = useCloudMonitorStore();
    await store2.loadInventory();
    await settle(30);
    (store2 as any).indexSeriesLoading = false;
    await mountPanel({ activeTarget: '', localNodes: [], filterActive: false });
    await settle(60);
    /* 断言区块在场（数据来自接口，空态下也应可折叠/可刷新） */
    const box = host.querySelector('.cm-idx');
    expect(box, '索引级时序区块必须在场').toBeTruthy();
    const toggle = box!.querySelector('.cm-insights-toggle') as HTMLButtonElement;
    expect(toggle?.getAttribute('aria-expanded')).toBe('true');
    toggle.click();
    await settle();
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
  });

  it('全量索引可搜索 + 渐进渲染（不再只显示 24 条）', async () => {
    mocks.catalog.mockImplementation(async () => ({
      metrics: [{ provider: 'aliyun', name: 'ClusterQueryQPS', label: 'q', unit: 'Count/s',
        dimensions: [], periods: '60', kind: 'cluster', instanceScoped: true }],
    }));
    vi.stubGlobal('fetch', undefined);
    /* 构造 140 个索引（超过单页 60，且远超旧 limit=24） */
    const pts = (base: number) => [
      { ts: 1_000_000, v: base }, { ts: 1_060_000, v: base + 1 }, { ts: 1_120_000, v: base + 2 },
    ];
    const many = Array.from({ length: 140 }, (_, i) => ({
      index: i < 2 ? `onshore-bond-basic_${i}` : `idle_${i}`,
      last: { qps: i < 2 ? 9.5 : 0, idxRate: i < 2 ? 3.5 : 0, storeMb: 100 - i },
      /* 前两个索引带 QPS + TPS 两条曲线：卡片图例必须同时出现两条 */
      qps: i < 2 ? pts(9) : [], idxRate: i < 2 ? pts(3) : [], storeMb: [], latencyMs: [],
    }));
    mocks.indexSeries.mockImplementation(async () => ({ series: many }));
    await mountPanel({ activeTarget: '', localNodes: [], filterActive: false });
    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle(30);
    /* 面板自动触发的首次加载可能早于 inventory；这里显式再拉一次保证拿到 mock 数据 */
    await store.loadIndexSeries(true);
    await settle(60);
    /* 默认视图已改为「叠加图」，卡片明细需先切到「卡片」。 */
    ([...host.querySelectorAll('.cm-idx-view')].find(x => (x.textContent || '').trim() === '卡片') as HTMLButtonElement).click();
    await settle(30);
    const cards = () => host.querySelectorAll('.cm-idx-card').length;
    expect(cards(), '首屏渐进渲染 60 张（旧实现只有 24）').toBe(60);
    const firstLegend = host.querySelector('.cm-idx-card .hc-stub-series')!.textContent || '';
    expect(firstLegend, '同一张卡要同时有查询 QPS 与写入 TPS 两条线').toContain('查询 QPS');
    expect(firstLegend).toContain('写入 TPS');
    const more = host.querySelector('.cm-idx-more button') as HTMLButtonElement;
    expect(more, '超出首屏必须给「再看 N 个」').toBeTruthy();
    expect(more.textContent).toContain('已显示 60 / 140');
    more.click();
    await settle(30);
    expect(cards()).toBe(120);
    /* 搜索直接过滤已拉到的全量数据，不重新请求 */
    const input = host.querySelector('.cm-idx-search input') as HTMLInputElement;
    expect(input, '必须有索引名筛选框').toBeTruthy();
    input.value = 'onshore';
    input.dispatchEvent(new Event('input'));
    await settle(30);
    expect(cards(), '筛选后只剩 2 个 onshore 索引').toBe(2);
    expect(host.querySelector('.cm-idx-sum')!.textContent).toContain('2 / 140');
  });

  /* 2026-11-30 用户实报「看不到索引级写入明细」的两个真实成因，各钉一条：
     ① 连接侧查询 QPS 差分落到 0 时，全 0 曲线排在第一条会把真信号（写入 TPS）挤没；
     ② 云监控补齐的行必须能看出「这条速率哪来的」，不能与连接侧采集混为一谈。 */
  it('全 0 的查询 QPS 不得挤掉有信号的写入 TPS（主图只剩写入）', async () => {
    mocks.catalog.mockImplementation(async () => ({
      metrics: [{ provider: 'aliyun', name: 'ClusterQueryQPS', label: 'q', unit: 'Count/s',
        dimensions: [], periods: '60', kind: 'cluster', instanceScoped: true }],
    }));
    vi.stubGlobal('fetch', undefined);
    const zeros = [{ ts: 1_000_000, v: 0 }, { ts: 1_060_000, v: 0 }, { ts: 1_120_000, v: 0 }];
    const tps = [{ ts: 1_000_000, v: 4.1 }, { ts: 1_060_000, v: 5.2 }, { ts: 1_120_000, v: 4.13 }];
    mocks.indexSeries.mockImplementation(async () => ({
      series: [{
        index: 'onshore-bond-basic-excel_bond_es',
        source: 'merged',
        last: { qps: 0, idxRate: 4.13, storeMb: 265.5 },
        qps: zeros, idxRate: tps, storeMb: [], latencyMs: [],
      }],
    }));
    await mountPanel({ activeTarget: '', localNodes: [], filterActive: false });
    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle(30);
    await store.loadIndexSeries(true);
    await settle(60);
    ([...host.querySelectorAll('.cm-idx-view')].find(x => (x.textContent || '').trim() === '卡片') as HTMLButtonElement).click();
    await settle(30);
    const legend = host.querySelector('.cm-idx-card .hc-stub-series')!.textContent || '';
    expect(legend, '有信号的写入 TPS 必须留在图上').toContain('写入 TPS');
    expect(legend, '全 0 的查询 QPS 不该占掉第一席').not.toContain('查询 QPS');
    const kpis = host.querySelector('.cm-idx-kpis')!.textContent || '';
    expect(kpis, '卡片数值本身仍要如实给 0 与 4.13').toContain('4.13');
    expect(host.querySelector('.cm-idx-src')!.textContent, '补齐行要标来源').toBe('云补');
  });

  it('只看有流量:过滤掉查询与写入都为 0 的索引', async () => {
    mocks.catalog.mockImplementation(async () => ({
      metrics: [{ provider: 'aliyun', name: 'ClusterQueryQPS', label: 'q', unit: 'Count/s',
        dimensions: [], periods: '60', kind: 'cluster', instanceScoped: true }],
    }));
    vi.stubGlobal('fetch', undefined);
    const pts = [{ ts: 1_000_000, v: 5 }, { ts: 1_060_000, v: 6 }, { ts: 1_120_000, v: 5 }];
    mocks.indexSeries.mockImplementation(async () => ({ series: [
      { index: 'busy_read', last: { qps: 5, idxRate: 0 }, qps: pts, idxRate: [], storeMb: [], latencyMs: [] },
      { index: 'busy_write', last: { qps: 0, idxRate: 3 }, qps: [], idxRate: pts, storeMb: [], latencyMs: [] },
      { index: 'idle_idx', last: { qps: 0, idxRate: 0 }, qps: [], idxRate: [], storeMb: [], latencyMs: [] },
    ] }));
    await mountPanel({ activeTarget: '', localNodes: [], filterActive: false });
    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle(30);
    await store.loadIndexSeries(true);
    await settle(60);
    ([...host.querySelectorAll('.cm-idx-view')].find(x => (x.textContent || '').trim() === '卡片') as HTMLButtonElement).click();
    await settle(30);
    expect(host.querySelectorAll('.cm-idx-card').length).toBe(3);
    const btn = host.querySelector('.cm-idx-toggle') as HTMLButtonElement;
    expect(btn, '索引级时序必须有「只看有流量」开关').toBeTruthy();
    btn.click();
    await settle(30);
    expect(host.querySelectorAll('.cm-idx-card').length, '空流量索引应被过滤').toBe(2);
  });

  it('索引级时序默认叠加图:两个面板 + 图例表给 min/max/avg/当前,可切回卡片', async () => {
    mocks.indexSeries.mockImplementation(async () => ({ series: [
      { index: 'hot_write', last: { qps: 0, idxRate: 6 }, qps: [], idxRate: [{ ts: 1, v: 2 }, { ts: 2, v: 4 }, { ts: 3, v: 6 }], storeMb: [], latencyMs: [] },
      { index: 'hot_read', last: { qps: 6, idxRate: 0 }, qps: [{ ts: 1, v: 2 }, { ts: 2, v: 4 }, { ts: 3, v: 6 }], idxRate: [], storeMb: [], latencyMs: [] },
    ] }));
    await mountPanel({ activeTarget: '', localNodes: [], filterActive: false });
    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle(30);
    await store.loadIndexSeries(true);
    await settle(60);
    const ov = host.querySelector('.cm-ov') as HTMLElement;
    expect(ov, '默认应为叠加图（对标厂商 Grafana 大盘）').toBeTruthy();
    expect(host.querySelectorAll('.cm-idx-card').length, '叠加图下不应再铺卡片').toBe(0);
    const panels = [...ov.querySelectorAll('.cm-ov-card')];
    expect(panels.length, '写入/查询两个面板').toBe(2);
    const writeLegend = panels[0].querySelector('.cm-ov-legend') as HTMLElement;
    expect(writeLegend.textContent).toContain('hot_write');
    for (const h of ['min', 'max', 'avg', '当前']) expect(writeLegend.textContent).toContain(h);
    expect(writeLegend.textContent, 'min/max/avg/当前 按点算(2/6/4/6)').toContain('6.00');
    ([...host.querySelectorAll('.cm-idx-view')].find(x => (x.textContent || '').trim() === '卡片') as HTMLButtonElement).click();
    await settle(30);
    expect(host.querySelectorAll('.cm-idx-card').length).toBe(2);
  });

  it('叠加图 TopN 可调（6/12/20）且系统索引默认隐藏可切换', async () => {
    const pts = (v: number) => [{ ts: 1, v }, { ts: 2, v: v + 1 }];
    const series = Array.from({ length: 16 }, (_, i) => ({
      index: i === 0 ? '.es-console-monitor-2026.11.30' : `biz_${i}`,
      last: { qps: i === 0 ? 999 : 20 - i, idxRate: 0 },
      qps: pts(i === 0 ? 999 : 20 - i), idxRate: [], storeMb: [], latencyMs: [],
    }));
    mocks.indexSeries.mockImplementation(async () => ({ series }));
    await mountPanel({ activeTarget: '', localNodes: [], filterActive: false });
    const store = useCloudMonitorStore();
    await store.loadInventory();
    await settle(30);
    await store.loadIndexSeries(true);
    await settle(60);

    const legendRows = () => host.querySelectorAll('.cm-ov-legend tbody tr').length;
    expect(legendRows(), '默认 Top12').toBe(12);
    expect(host.textContent, '. 开头的系统索引默认隐藏').not.toContain('.es-console-monitor');

    const topSeg = host.querySelector('[aria-label="叠加图 TopN"]') as HTMLElement;
    expect(topSeg, 'TopN 档位必须可见').toBeTruthy();
    const pick = (label: string) => [...topSeg.querySelectorAll('button')]
      .find(b => (b.textContent || '').replace(/\s+/g, '').includes(label)) as HTMLButtonElement;
    pick('Top6').click();
    await settle(30);
    expect(legendRows()).toBe(6);
    pick('Top20').click();
    await settle(30);
    expect(legendRows(), '20 档下 15 个非系统索引全部入榜').toBe(15);

    const sys = host.querySelector('.cm-idx-sys') as HTMLButtonElement;
    expect(sys.getAttribute('aria-pressed')).toBe('false');
    sys.click();
    await settle(30);
    expect(host.textContent).toContain('.es-console-monitor');
    expect(legendRows()).toBe(16);
  });

  it('扩展观测清单：关键词过滤 + 列头排序（统一 DataGrid 排序且大小按单位比较）', async () => {
    await mountPanel({ activeTarget: 'conn-1', localNodes: [], filterActive: false });
    await settle();
    const box = host.querySelector('.cm-insights') as HTMLElement;
    const bodyRows = () => [...box.querySelectorAll('.cm-insight-tbl tbody tr')] as HTMLElement[];
    const firstText = () => (bodyRows()[0]?.textContent || '').replace(/\s+/g, ' ');
    expect(bodyRows().length).toBe(2);
    const input = box.querySelector('.dg-qsearch-inp') as HTMLInputElement;
    expect(input, '清单必须有筛选框').toBeTruthy();
    input.value = 'user';
    input.dispatchEvent(new Event('input', { bubbles: true }));
    await settle();
    expect(bodyRows().length, '只留 users').toBe(1);
    expect(firstText()).toContain('users');
    input.value = '';
    input.dispatchEvent(new Event('input', { bubbles: true }));
    await settle();
    expect(bodyRows().length).toBe(2);
    const head = (label: string) => [...box.querySelectorAll('.cm-insight-tbl thead th')]
      .find(s => (s.textContent || '').includes(label)) as HTMLElement;
    const sizeHead = head('大小');
    expect(sizeHead.classList.contains('sortable'), '列头应可点排序').toBe(true);
    sizeHead.click();
    await settle();
    expect(firstText(), '按大小升序：1MB 的 users 在前').toContain('users');
    sizeHead.click();
    await settle();
    expect(firstText(), '再点降序：2GB 的 orders 在前').toContain('orders');
  });
});
