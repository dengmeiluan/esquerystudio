import { defineStore } from 'pinia';
import { computed, ref, watch } from 'vue';
import { api, type CloudAlarmSnapshot, type CloudInsightSnapshot, type CloudInventory, type CloudInstance, type CloudInstanceDetail, type CloudMetricDef, type CloudMetricResult, type MonitorMetricsRecord, type MonitorIndexSeries } from '../api';
import { isBrowserMode } from '../platform/browserApi';
import { isDemoMode } from '../platform/demoApi';
import { usePref } from '../composables/urlState';
import { useAuthStore } from './auth';
import { useAppStore } from './app';

/** 云监控展示的“核心指标”首选表；目录里不存在的指标自动跳过（不同厂商/实例开通面不同）。 */
/* 首选表顺序 = 厂商控制台「概览」分组的图表顺序（阿里云实践：26 张，集群 12 + 节点 14）。 */
const CURATED: Record<string, { cluster: string[]; node: string[]; index: string[] }> = {
  aliyun: {
    /* E-Mon（高级监控 / 引擎指标）：控制台「集群监控」大盘的主指标，排最前。 */
    /* 索引组首选顺序 = 阿里云控制台「索引指标」大盘阅读顺序。
       引擎指标（elasticsearch-server.*）是**逐索引**真值：带 index 维度时按索引拆序列。 */
    index: ['emon:elasticsearch-server.search_total',
      'emon:elasticsearch-server.search_time_in_millis.max',
      'emon:elasticsearch-server.bulk_total_operations',
      'emon:elasticsearch-server.search_aggregation_total',
      'emon:elasticsearch-server.bulk_total_time_in_millis.max',
      'emon:elasticsearch-server.merge_total',
      'emon:elasticsearch-server.refresh_total',
      'emon:aliyunes.elasticsearch.index.summary.total.search.query_total_qps',
      'emon:aliyunes.elasticsearch.index.summary.total.indexing.index_total_qps',
      'emon:aliyunes.elasticsearch.index.store.size.bytes',
      'emon:aliyunes.elasticsearch.index.segments.count',
      'IndexSearchQPS', 'IndexSearchDelayMax'],
    cluster: [
      'emon:aliyunes.elasticsearch.cluster.stats.status',
      'emon:aliyunes.elasticsearch.cluster.stats.indices.total',
      'emon:aliyunes.elasticsearch.cluster.stats.indices.shards.count',
      'ClusterStatus', 'ClusterAutoSnapshotLatestStatus', 'ClusterNodeCount', 'ClusterDisconnectedNodeCount',
      'ClusterIndexCount', 'ClusterShardCount', 'ClusterPrimaryShardCount', 'ClusterSlowSearchingCount',
      'ClusterIndexQPS', 'ClusterIndexingLatency', 'ClusterQueryQPS', 'ClusterSearchLatency',
      'ClusterSearchableDocuments', 'ClusterDeletedDocuments', 'ClusterFreeStorageSpace',
      'BulkTotalOperation', 'FielddataMemoryUsedBytes', 'IndexSearchQPS', 'IndexSearchDelayMax',
    ],
    /* 2026-11-29 实测：节点族 71 项里 46 项有真实数据（9 个节点序列），
       其中 JVM/线程池/数据盘/网络是控制台「节点」页的主看板，一并排进首屏。 */
    node: [
      'NodeCPUUtilization', 'NodeHeapMemoryUtilization', 'NodeDiskUtilization', 'NodeLoad_1m',
      'NodeStatsNetworkinRate', 'NodeStatsNetworkoutRate', 'NodeStatsNetworkinPackages', 'NodeStatsNetworkoutPackages',
      'NodeStatsTcpEstablished', 'NodeStatsDataDiskUtil', 'NodeStatsDataDiskRm', 'NodeStatsDataDiskWm',
      'NodeStatsDataDiskR', 'NodeStatsDataDiskW', 'JVMMemoryOldUsedBytes', 'JVMGCOldCollectionCount',
      'JVMGCOldCollectionDuration', 'JVMGCYoungCollectionCount', 'JVMGCYoungCollectionDuration',
      'SearchThreadpoolQueue', 'SearchThreadpoolRejected', 'WriteThreadpoolQueue', 'WriteThreadpoolRejected',
      'ForcemergeThreadpoolQueue', 'DiskAverageQueueSize', 'NodeStatsCpuIOWaitPercentage',
      'NodeStatsSystemMemoryUtilization', 'NodeSystemCPUUtilization', 'NodeFreeStorageSpace',
      'NodeStatsNetworkRetransRate', 'NodeStatsDataDiskIoMbPerS', 'MasterHeapMemoryUtilization',
      'MasterReachableFromNode',
    ],
  },
  /* 腾讯控制台「集群概览」首屏是健康状态 / 分片 / 快照 / 资源三件套，再往下是
     HTTP 连接、慢查询、待处理任务。SDK 目录里它们叫 Status / ShardNum /
     AutoSnapshotStatus，不进首选表会被字母序挤到第 100 名开外，
     默认 12 张图就只剩 Cluster 开头的空指标。
     2026-11-29 按实测可达面补：集群组 67 项、节点组 75 项有真实数据，
     首选表随之覆盖「连接/VIP 流量/JVM/线程池/缓存命中」这些控制台首屏也会看的指标。 */
  tencent: {
    /* 真正的逐索引指标（2026-11-30 实测）：维度 appid+cluster_name(实例ID)+index_name，
       11 个指标有真实数据。排在这组最前——这正是「索引级 QPS / 写入 TPS 明细」的官方口径。 */
    index: ['IndexSearchQuerySpeedAvg', 'IndexIndexSpeedAvg', 'IndexStoreLast', 'IndexDocsLast',
      'IndexSearchQueryLatencyAvg', 'IndexIndexLatencyAvg', 'IndexTotalShardsLast', 'IndexStatus', 'MergesTotal',
      'IndexDocs', 'IndexSpeed', 'IndexTotalDif', 'IndexLatencyAvg', 'IndexLatencyMax'],
    cluster: ['Status', 'ShardNum', 'ShardNumLimitPercen', 'AutoSnapshotStatus', 'CpuUsageAvg', 'JvmMemUsageAvg',
      'DiskUsageAvg', 'ClusterHttpCurrentOpen', 'ClusterHttpCurrentOpenV2', 'VipInByte', 'VipOutByte',
      'ClusterSlowSearchCount1min', 'ClusterSlowIndexingCount1min', 'ClusterNumberOfPendingTasks',
      'CpuLoad1minAvg', 'SearchLatencyAvg', 'IndexLatencyAvg', 'SearchCompletedSpeed', 'IndexSpeed',
      'IndexDocs', 'IndexTotalDif', 'SearchCompletedDif', 'SearchQueue', 'WriteQueue', 'ForceMergeQueue',
      'IsIndexBlock', 'IsReadOnly', 'QueryCacheHitRate', 'RequestCacheHitRate',
      'SearchQueueAvg', 'WriteQueueAvg', 'ForceMergeQueueAvg'],
    node: ['ClusterNodeSearchSpeedSum', 'ClusterNodeIndexSpeedSum', 'ClusterNodeSingleOldGcDurationMax',
      'ClusterNodeSingleYoungGcDurationMax', 'ClusterNodeDiskWriteIopsRateMax', 'ClusterNodeDiskReadIopsRateMax',
      'NodeCpuUsageAvg', 'NodeCpuLoad1minAvg', 'NodeMemUsageAvg', 'NodeDiskUtilAvg', 'NodeDiskAwaitAvg',
      'NodeJvmMemUsageAvg', 'NodeJvmOldMemUsageAvg', 'NodeFielddataMemoryInBytesAvg',
      'NodeSearchOpenContextsAvg', 'NodeYoungGcTimeDifAvg', 'NodeOldGcTimeDifAvg',
      'NodeDiskReadTrafficAvg', 'NodeDiskWriteTrafficAvg', 'NodeSearchRejectedCompletedPercentAvg',
      'NodeBulkRejectedCompletedPercentAvg'],
  },
};

/** 核心指标短标题（厂商描述是长句，卡头只放可扫读的名字；目录指标仍用原生 description）。
 *  阿里云这组名字取自控制台图表标题，与「概览」分组一一对应。 */
/** 厂商口径说明：状态类指标值是枚举（0=正常），官方解释句会被短标题截断丢掉，卡上必须保留。 */
const METRIC_NOTES: Record<string, string> = {
  'emon:aliyunes.elasticsearch.cluster.stats.status': '阿里云口径：0=正常（非 0 为异常原始值；E-Mon cluster.stats.status）',
};

const SHORT_LABELS: Record<string, string> = {
  ClusterQueryQPS: '集群查询 QPS',
  ClusterIndexQPS: '集群写入 QPS',
  ClusterSearchLatency: '集群搜索平均耗时',
  ClusterIndexingLatency: '集群写入平均耗时',
  ClusterStatus: '集群状态',
  ClusterAutoSnapshotLatestStatus: '快照状态',
  ClusterNodeCount: '集群内节点总数',
  ClusterDisconnectedNodeCount: '集群内失联节点总数',
  ClusterIndexCount: '集群索引数量',
  ClusterShardCount: '集群分片数量',
  ClusterPrimaryShardCount: '集群主分片数量',
  ClusterSlowSearchingCount: '集群慢查询条数',
  ClusterSearchableDocuments: '可搜索文档数',
  NodeCPUUtilization: '节点 CPU 使用率',
  NodeHeapMemoryUtilization: '节点堆内存使用率',
  NodeDiskUtilization: '节点磁盘使用率',
  NodeLoad_1m: '节点 Load_1m',
  NodeStatsNetworkinRate: '节点网络带宽_输入',
  NodeStatsNetworkoutRate: '节点网络带宽_输出',
  NodeStatsNetworkinPackages: '节点网络包_输入',
  NodeStatsNetworkoutPackages: '节点网络包_输出',
  NodeStatsTcpEstablished: '节点 TCP 链接数',
  NodeStatsDataDiskUtil: 'IOUtil',
  NodeStatsDataDiskRm: '磁盘带宽_读',
  NodeStatsDataDiskWm: '磁盘带宽_写',
  NodeStatsDataDiskR: '磁盘 IOPS_读',
  NodeStatsDataDiskW: '磁盘 IOPS_写',
  JVMGCOldCollectionDuration: 'Old GC 耗时',
  JVMGCOldCollectionCount: 'Old GC 次数',
  JVMGCYoungCollectionDuration: 'Young GC 耗时',
  SearchThreadpoolQueue: '查询线程池队列',
  SearchThreadpoolActiveThreads: '查询线程池活跃',
  SearchThreadpoolRejected: '查询线程池拒绝',
  NodeStatsNetworkioKbPerS: '节点网络带宽',
  ClusterNodeSearchSpeedSum: '查询 QPS（节点合计）',
  ClusterNodeIndexSpeedSum: '写入速率（节点合计）',
  ClusterNodeSearchSpeedAvg: '查询 QPS（节点均值）',
  ClusterNodeIndexSpeedAvg: '写入速率（节点均值）',
  CpuUsageAvg: '集群 CPU',
  CpuUsageMax: '集群 CPU 峰值',
  CpuLoad1minAvg: '集群 1 分钟负载',
  Status: '集群健康状态',
  ShardNum: '集群分片数',
  ShardNumLimitPercen: '集群分片使用率',
  AutoSnapshotStatus: '自动快照备份状态',
  JvmMemUsageAvg: '集群 JVM 内存',
  DiskUsageAvg: '集群磁盘使用率',
  ClusterNodeSingleOldGcDurationMax: '最大 Old GC 停顿',
  ClusterNodeSingleYoungGcDurationMax: '最大 Young GC 停顿',
  ClusterNodeDiskWriteIopsRateMax: '最大写 IOPS 使用率',
  ClusterNodeDiskReadIopsRateMax: '最大读 IOPS 使用率',
  /* 2026-11-29 新进首屏的实测可达指标（厂商描述是长句，卡头只放可扫读名） */
  ClusterFreeStorageSpace: '集群剩余存储',
  ClusterDeletedDocuments: '待清理文档数',
  BulkTotalOperation: 'Bulk 总数',
  FielddataMemoryUsedBytes: 'Fielddata 内存占用',
  'emon:aliyunes.elasticsearch.index.summary.total.search.query_total_qps': 'E-Mon 查询 QPS',
  'emon:aliyunes.elasticsearch.index.summary.total.indexing.index_total_qps': 'E-Mon 写入 QPS',
  'emon:aliyunes.elasticsearch.index.store.size.bytes': 'E-Mon 索引存储',
  'emon:aliyunes.elasticsearch.index.segments.count': 'E-Mon Segments 数',
  'emon:aliyunes.elasticsearch.cluster.stats.status': 'E-Mon 集群状态',
  'emon:aliyunes.elasticsearch.cluster.stats.indices.total': 'E-Mon 索引数',
  'emon:aliyunes.elasticsearch.cluster.stats.indices.shards.count': 'E-Mon 分片数',
  IndexSearchQPS: '索引检索 QPS',
  IndexSearchDelayMax: '索引检索最大延时',
  JVMMemoryOldUsedBytes: 'Old 区已用内存',
  JVMGCYoungCollectionCount: 'Young GC 次数',
  WriteThreadpoolQueue: '写入线程池队列',
  WriteThreadpoolRejected: '写入线程池拒绝',
  WriteThreadpoolActiveThreads: '写入线程池活跃',
  ForcemergeThreadpoolQueue: 'ForceMerge 队列',
  ForcemergeThreadpoolRejected: 'ForceMerge 拒绝',
  ForcemergeThreadpoolThreads: 'ForceMerge 线程数',
  DiskAverageQueueSize: '磁盘平均队列长度',
  NodeStatsCpuIOWaitPercentage: 'CPU IO 等待率',
  NodeStatsSystemMemoryUtilization: '系统内存使用率',
  NodeSystemCPUUtilization: '系统 CPU 使用率',
  NodeFreeStorageSpace: '节点剩余存储',
  NodeStatsNetworkRetransRate: '网络重传率',
  NodeStatsDataDiskIoMbPerS: '磁盘吞吐 MB/s',
  MasterHeapMemoryUtilization: 'Master 堆内存',
  MasterReachableFromNode: 'Master 可达性',
  SearchThreadpoolRejectedV2: '查询线程池拒绝 V2',
  /* 腾讯新增首屏 */
  ClusterHttpCurrentOpen: 'HTTP 当前连接数',
  ClusterHttpCurrentOpenV2: 'HTTP 当前连接数 V2',
  VipInByte: 'VIP 入流量',
  VipOutByte: 'VIP 出流量',
  ClusterNumberOfPendingTasks: '待处理任务',
  SearchLatencyAvg: '查询平均延时',
  SearchLatencyMax: '查询最大延时',
  IndexLatencyAvg: '写入平均延时',
  IndexSpeed: '写入速率',
  IndexDocs: '索引文档数',
  'emon:elasticsearch-server.search_total': '端到端查询 QPS',
  'emon:elasticsearch-server.search_time_in_millis.max': '端到端查询延迟',
  'emon:elasticsearch-server.search_aggregation_total': '聚合查询 QPS',
  'emon:elasticsearch-server.bulk_total_operations': 'bulk 写入 TPS',
  'emon:elasticsearch-server.bulk_total_time_in_millis.max': 'bulk 写入延迟',
  'emon:elasticsearch-server.bulk_avg_size_in_bytes': '单条 bulk 大小',
  'emon:elasticsearch-server.merge_total': '段合并次数',
  'emon:elasticsearch-server.refresh_total': 'refresh 次数',
  IndexSearchQuerySpeedAvg: '索引查询 QPS',
  IndexIndexSpeedAvg: '索引写入 TPS',
  IndexStoreLast: '索引存储',
  IndexDocsLast: '索引文档数',
  IndexSearchQueryLatencyAvg: '索引查询延迟',
  IndexIndexLatencyAvg: '索引写入延迟',
  IndexTotalShardsLast: '索引分片数',
  IndexStatus: '索引状态',
  MergesTotal: '段合并次数',
  IndexTotalDif: '索引总数',
  SearchQueue: '查询队列深度',
  WriteQueue: '写入队列深度',
  ForceMergeQueue: 'ForceMerge 队列深度',
  SearchCompletedSpeed: '查询完成速率',
  SearchCompletedDif: '查询完成数',
  IsIndexBlock: '索引写入阻塞',
  IsReadOnly: '索引只读',
  QueryCacheHitRate: '查询缓存命中率',
  RequestCacheHitRate: '请求缓存命中率',
  SearchQueueAvg: '查询队列',
  WriteQueueAvg: '写入队列',
  ForceMergeQueueAvg: 'ForceMerge 队列',
  NodeCpuUsageAvg: '节点 CPU',
  NodeCpuLoad1minAvg: '节点 1 分钟负载',
  NodeMemUsageAvg: '节点内存',
  NodeDiskUtilAvg: '节点磁盘使用率',
  NodeDiskAwaitAvg: '节点磁盘等待',
  NodeJvmMemUsageAvg: '节点 JVM 内存',
  NodeJvmOldMemUsageAvg: '节点 Old 区内存',
  NodeFielddataMemoryInBytesAvg: '节点 Fielddata 内存',
  NodeSearchOpenContextsAvg: '节点查询上下文',
  NodeYoungGcTimeDifAvg: '节点 Young GC 耗时',
  NodeOldGcTimeDifAvg: '节点 Old GC 耗时',
  NodeDiskReadTrafficAvg: '节点磁盘读吞吐',
  NodeDiskWriteTrafficAvg: '节点磁盘写吞吐',
  NodeSearchRejectedCompletedPercentAvg: '节点查询拒绝率',
  NodeBulkRejectedCompletedPercentAvg: '节点 Bulk 拒绝率',
};

export interface CloudChartState {
  metric: string; dimensions?: Record<string, string>;
  loading: boolean; error: string; result: CloudMetricResult | null;
  /** 降级卡的原始响应（只进卡片 title/详情，正文用按数据源命名的 error） */
  errorDetail?: string;
  /** 已做过一次语义口径校正（防止在 avg/last 之间来回重取） */
  statAdjusted?: boolean;
}

const NODE_TAG_KEYS = ['nodeIP', 'ip', 'nodeId', 'node'];
const AUTO_DIMENSION = /^(clusterId|uInstanceId)$/i;
/** 只影响图例命名的噪声维度（账号/地域在同一实例内恒定，不该占序列名）。 */
const NOISE_TAG = /^(userId|region|clusterId|uInstanceId|appid|app_id)$/i;
const LABEL_TAG_ORDER = [
  ...NODE_TAG_KEYS, 'index_name', 'index', 'datastream_name', 'hotwarm', 'device', 'appid', 'domain', 'zone', 'role',
  'instanceId', 'clusterId', 'uInstanceId',
];

function nodeTagOf(tags?: Record<string, string> | null): string {
  for (const key of NODE_TAG_KEYS) {
    const v = tags?.[key];
    if (v) return String(v);
  }
  return '';
}

/** 任意维度标签 → 可读序列名；实例级恒定标签（userId/region/appid…）不占图例。 */
function tagLabelOf(tags?: Record<string, string> | null): string {
  if (!tags) return '';
  const entries = Object.entries(tags)
    .filter(([k, v]) => v && !AUTO_DIMENSION.test(k) && !NOISE_TAG.test(k))
    .sort((a, b) => {
      const ai = LABEL_TAG_ORDER.indexOf(a[0]);
      const bi = LABEL_TAG_ORDER.indexOf(b[0]);
      return (ai < 0 ? 99 : ai) - (bi < 0 ? 99 : bi) || a[0].localeCompare(b[0]);
    });
  if (!entries.length) return '';
  const first = NODE_TAG_KEYS.includes(entries[0][0]) ? entries[0][1] : `${entries[0][0]}=${entries[0][1]}`;
  return entries.length > 1 ? `${first} · ${entries[1][0]}=${entries[1][1]}` : first;
}

export function isAutoCloudDimension(dim: string): boolean {
  return AUTO_DIMENSION.test(String(dim || '').trim());
}

/** 云指标 ↔ 本地连接采集字段的近似对照表；只映射语义一致的指标，宁缺毋滥。 */
const LOCAL_FIELDS: Record<string, { field: string; node?: boolean }> = {
  ClusterQueryQPS: { field: 'qps' },
  ClusterIndexQPS: { field: 'indexRate' },
  ClusterSearchLatency: { field: 'searchLatencyMs' },
  ClusterIndexingLatency: { field: 'indexingLatencyMs' },
  ClusterNodeCount: { field: 'nodes' },
  ClusterShardCount: { field: 'shards' },
  ClusterSearchableDocuments: { field: 'docsTotal' },
  ClusterNodeSearchSpeedSum: { field: 'qps' },
  ClusterNodeIndexSpeedSum: { field: 'indexRate' },
  CpuUsageAvg: { field: 'cpuPct' },
  CpuUsageMax: { field: 'cpuPct' },
  NodeCPUUtilization: { field: 'cpuPct', node: true },
  NodeHeapMemoryUtilization: { field: 'heapUsedPct', node: true },
  NodeDiskUtilization: { field: 'diskUsedPct', node: true },
  NodeStatsDataDiskUtil: { field: 'diskUsedPct', node: true },
  NodeLoad_1m: { field: 'load1m', node: true },
  SearchThreadpoolQueue: { field: 'tpSearchQueue', node: true },
  SearchThreadpoolActiveThreads: { field: 'tpSearchActive', node: true },
};

/**
 * 官方说明是长句（含阈值/口径解释）：卡头只取第一句，最多 28 字。
 * 少数指标的官方说明是「取值枚举」（如「-1:没有快照 0:成功 1:进行中 2:失败」）或
 * 「指标语义解释」（如「集群状态指标展示了…0.00时表示正常」）——这类不能当标题，
 * 命中即返回空串，由调用方回落到指标名。
 */
function shortLabel(raw?: string | null): string {
  const s = String(raw || '').trim();
  if (!s) return '';
  if (/^-?\d+\s*[:：]/.test(s)) return '';
  if (/[<>＝=＞＜]/.test(s)) return '';
  if (/(展示了|表示|数值为|说明|含义)/.test(s)) return '';
  const head = s.split(/[，。；;,]/)[0].trim();
  return head.length > 28 ? head.slice(0, 28) + '…' : head;
}

/** 厂商单位 → 展示单位：无信息量（value/none/0）的不进卡头，避免「集群状态 value」这种标签；
 *  其余保留厂商原文，仅把两家写法不一的字节单位归一。 */
const UNIT_ALIASES: Record<string, string> = {
  'bytes': 'B', 'mibytes': 'MiB', 'mbytes': 'MB', 'kbytes/s': 'KB/s',
};
function displayUnit(raw?: string | null): string {
  const s = String(raw || '').trim();
  if (!s) return '';
  const lower = s.toLowerCase();
  /* 「Count / 个 / 次」这类是计数的默认单位，贴在图卡头上只是噪声（厂商控制台也不显示）。
     %、ms、MiB 这些有量纲的一律保留。 */
  if (lower === 'value' || lower === 'none' || lower === '0' || lower === '(none)'
      || lower === 'count' || lower === '个' || lower === '次') return '';
  return UNIT_ALIASES[lower] ?? s;
}

/**
 * 指标语义 → 默认展示口径。官方目录里不少指标是「快照/累计量」（可用空间、文档数、分片数），
 * 对它们求和/求均值没有物理意义（会把 114 万 MiB 画成一条平线）。
 * 只做「首选口径」提示；用户仍可手动切到目录支持的其他口径。
 */
const GAUGE_PATTERNS = /(Space|Storage|Count|Documents|Shards|Size|NodeCount|LatestStatus|Status|Free|Used|Total)/i;
const RATE_PATTERNS = /(QPS|TPS|Speed|Rate|PerS|Latency|Duration|Time|Load|Utilization|Percent|Usage)/i;
function preferredStatFor(metric: string, available: string[]): string | null {
  if (!available.length) return null;
  const upper = String(metric || '');
  if (RATE_PATTERNS.test(upper)) return available.includes('avg') ? 'avg' : null;
  if (GAUGE_PATTERNS.test(upper)) {
    for (const s of ['last', 'value', 'max', 'avg']) if (available.includes(s)) return s;
  }
  return null;
}

/** 发请求前先按目录口径预判：命中就不再需要「先拿一次、再按语义重取」的第二次往返。 */
function preselectStat(def: CloudMetricDef | undefined, metric: string, period: number, requested: string): string | null {
  if (!def) return null;
  const forPeriod = def.periodOptions?.find(p => p.period === period)?.stats
    ?? def.periodOptions?.[0]?.stats ?? def.stats ?? [];
  const stat = preferredStatFor(metric, forPeriod.map(s => String(s).toLowerCase()));
  if (!stat) return null;
  const req = String(requested || 'avg').toLowerCase();
  return stat === req ? null : stat;
}

function statSuffix(stat: unknown): 'Avg' | 'Max' | 'Min' {
  const s = String(stat || 'avg').toLowerCase();
  return s === 'max' ? 'Max' : s === 'min' ? 'Min' : 'Avg';
}

function localValue(record: MonitorMetricsRecord, field: string, stat: unknown): number | null {
  const withStat = (record as any)[field + statSuffix(stat)];
  if (typeof withStat === 'number' && Number.isFinite(withStat)) return withStat;
  const raw = (record as any)[field];
  return typeof raw === 'number' && Number.isFinite(raw) ? raw : null;
}

export const useCloudMonitorStore = defineStore('cloudMonitor', () => {
  const serverOnly = isBrowserMode || isDemoMode;
  const inventory = ref<CloudInventory | null>(null);
  const loading = ref(false);
  const error = ref('');
  const loadedAt = ref(0);

  const selectedKey = ref('');
  const detail = ref<CloudInstanceDetail | null>(null);
  const detailLoading = ref(false);
  const detailError = ref('');
  const catalog = ref<CloudMetricDef[]>([]);
  /** 厂商台账事实（catalog 接口附带）：解释 appId 族 / hotwarm 族为什么没有点。 */
  const capabilities = ref<Record<string, unknown>>({});
  /** 索引级时序（每个索引一条曲线）：来自连接自身 /_stats 差分。 */
  const indexSeries = ref<MonitorIndexSeries[]>([]);
  const indexSeriesLoading = ref(false);
  const indexSeriesError = ref('');
  const indexSeriesDegraded = ref('');
  const catalogLoading = ref(false);
  const catalogError = ref('');
  /* 全量指标覆盖审计（按需触发，服务端 10 分钟缓存）。 */
  const coverage = ref<any>(null);
  const coverageLoading = ref(false);
  const coverageError = ref('');
  const charts = ref<Record<string, CloudChartState>>({});
  const chartUpdatedAt = ref(0);
  const rangeHours = usePref('cloud.rangeHours', 1);
  const stat = usePref('cloud.stat', 'avg');
  const period = usePref('cloud.period', 0);
  const selectedNode = ref('');
  const compareLocal = usePref('cloud.compareLocal', true);
  const localCluster = ref<MonitorMetricsRecord[]>([]);
  const localNodes = ref<MonitorMetricsRecord[]>([]);
  const localLoading = ref(false);
  const localError = ref('');
  const localUpdatedAt = ref(0);
  const dimensionProbe = ref<Record<string, Record<string, string[]>>>({});
  const alarms = ref<CloudAlarmSnapshot | null>(null);
  const alarmsLoading = ref(false);
  const alarmsError = ref('');
  const alarmHours = usePref('cloud.alarmHours', 24);
  const alarmUpdatedAt = ref(0);
  const insights = ref<CloudInsightSnapshot | null>(null);
  const insightsLoading = ref(false);
  const insightsError = ref('');
  const insightsUpdatedAt = ref(0);
  let localSeq = 0;

  /**
   * 按实例保留观测现场（切走再切回不重拉）：
   * 详情/目录/已出的图/告警/观测面都属于「云侧事实」，同一次会话内切回可原样复用；
   * 时间窗/统计口径变化会走 reloadCharts 重新取数，所以快照不会被写成陈旧数据。
   * 图表上限（chartLimits）也按实例记住，否则切回又被裁回首屏 12 张。
   */
  interface InstanceSnapshot {
    detail: CloudInstanceDetail | null;
    catalog: CloudMetricDef[];
    capabilities: Record<string, unknown>;
    charts: Record<string, CloudChartState>;
    alarms: CloudAlarmSnapshot | null;
    insights: CloudInsightSnapshot | null;
    chartLimits: Record<string, number>;
    at: number;
  }
  const snapshots = new Map<string, InstanceSnapshot>();
  const SNAPSHOT_MAX = 8;

  let inflight: Promise<void> | null = null;

  const providers = computed(() => inventory.value?.providers ?? []);
  const readyProviders = computed(() => providers.value.filter(p => p.configured && p.instances?.length));
  const selected = computed<CloudInstance | null>(() => {
    if (!selectedKey.value) return null;
    for (const p of providers.value) {
      for (const i of p.instances ?? []) {
        if (`${i.provider}/${i.instanceId}` === selectedKey.value) return i;
      }
    }
    return null;
  });
  const selectedProvider = computed(() => selected.value?.provider ?? '');
  const matchedInstance = computed(() => {
    const all: CloudInstance[] = [];
    for (const p of providers.value) all.push(...(p.instances ?? []));
    return all.find(i => !!i.link) ?? null;
  });
  /** 顶栏目标集群对应的云实例（link.connId 匹配）：云监控默认入口按它落位。 */
  function linkedInstanceForTarget(connId: string | null | undefined): CloudInstance | null {
    const tid = String(connId || '').trim();
    if (!tid || tid.toLowerCase() === 'host') return null;
    for (const p of providers.value) {
      for (const i of p.instances ?? []) {
        if (i.link?.connId === tid) return i;
      }
    }
    return null;
  }
  const targetLinkedInstance = computed(() => linkedInstanceForTarget(useAppStore().target));
  const nodeNames = computed(() => (detail.value?.nodes ?? []).map(n => n.name || n.ip || '').filter(Boolean));
  const metricDefs = computed(() => {
    const map = new Map<string, CloudMetricDef>();
    for (const d of catalog.value) map.set(d.name, d);
    return map;
  });
  /**
   * 全量走势图分组：按 SDK 目录的 kind 归组（官方口径），不再只画 6 张固定图。
   * 每组内厂商首选指标排前，其余按名称排序；图表数量由目录决定（阿里 153 / 腾讯 349）。
   */
  const KIND_ORDER = ['cluster', 'node', 'index', 'app', 'other'] as const;
  /* app 组不是「应用的指标」，而是「维度含账号侧枚举值（appId / datastream / hotwarm）的指标」——
     厂商 SDK 目录里这些指标存在，但实例信息推不出维度值，控制台靠账号侧上下文才画得出来。
     组名如实写成「应用/索引维度」，用户点开就知道去维度编辑器补值，而不是以为监控坏了。 */
  const KIND_TITLES: Record<string, string> = {
    cluster: '集群指标', node: '节点指标', index: '索引指标',
    app: '应用/索引维度指标', other: '其他指标',
  };
  const curatedGroups = computed(() => {
    const provider = selectedProvider.value;
    const pref = CURATED[provider] ?? { cluster: [], node: [], index: [] };
    /* 首选表按给定顺序作为本组前导（顺序即阅读顺序），其余按名称。
       每个名称的序号只在本组内有效——目录把某个指标归到别的组时，不能因为
       它挂在另一组序列表里就抢到本组最前（节点指标曾被排到集群组第一张）。 */
    const preferredIn = (kind: string): Map<string, number> => {
      const list = kind === 'node' ? pref.node
        : kind === 'cluster' ? pref.cluster
          : kind === 'index' ? pref.index : [];
      const order = new Map<string, number>();
      list.forEach((n, i) => order.set(n, i));
      return order;
    };
    const orderByKind = new Map<string, Map<string, number>>();
    for (const k of KIND_ORDER) orderByKind.set(k, preferredIn(k));
    const buckets = new Map<string, CloudMetricDef[]>();
    for (const d of catalog.value) {
      const k = KIND_ORDER.includes(d.kind as any) ? d.kind : 'other';
      if (!buckets.has(k)) buckets.set(k, []);
      buckets.get(k)!.push(d);
    }
    return KIND_ORDER
      .map(k => {
        const preferredOrder = orderByKind.get(k)!;
        const defs = (buckets.get(k) ?? []).slice().sort((a, b) => {
          const pa = preferredOrder.has(a.name) ? preferredOrder.get(a.name)! : 1e6;
          const pb = preferredOrder.has(b.name) ? preferredOrder.get(b.name)! : 1e6;
          return pa - pb || a.name.localeCompare(b.name);
        });
        return { key: k as string, title: KIND_TITLES[k], metrics: defs.map(d => d.name), defs };
      })
      .filter(g => g.metrics.length > 0);
  });

  /** 分组内默认展开的图表数（全量目录太大，分批加载，其余点「加载更多」）。 */
  const CHART_PAGE = 12;
  const chartLimits = ref<Record<string, number>>({});
  function chartLimit(kind: string): number {
    return chartLimits.value[kind] ?? CHART_PAGE;
  }
  function moreCharts(kind: string) {
    chartLimits.value = { ...chartLimits.value, [kind]: chartLimit(kind) + CHART_PAGE };
    void loadGroupFor(kind).then(() => chartUpdatedAt.value = Date.now());
  }
  /** 一次展开该组全部指标（大目录免逐页点；仍按 6 并发分批请求）。 */
  function allCharts(kind: string) {
    const g = curatedGroups.value.find(x => x.key === kind);
    if (!g) return;
    chartLimits.value = { ...chartLimits.value, [kind]: g.metrics.length };
    void loadGroupFor(kind).then(() => chartUpdatedAt.value = Date.now());
  }
  /** 当前已加载的图表键（受 chartLimit 限制），供模板渲染。
   *  组内顺序固定跟厂商目录/首选表（官方控制台也是固定顺序），已探明无数据的指标
   *  不参与重排——只在「加载更多」里自然出现，避免同一指标的卡片位置随刷新跳动。 */
  /** 该指标是否「必须选索引才有图」且当前没有任何已配置的 index_name 实例。
   *  这类指标不进自动网格：否则索引组首屏会被一排「待选索引」空图占满，
   *  真正有数据的聚合卡片被挤出首屏（用户视角就是「看不到索引指标」）。 */
  function needsUnsetIndexDim(metric: string): boolean {
    const def = metricDefs.value.get(metric);
    if (!def) return false;
    const needIndex = (def.dimensions || []).some(d => /^index_name$/i.test(d));
    if (!needIndex) return false;
    return !Object.values(charts.value).some(c => c.metric === metric
      && c.dimensions && Object.keys(c.dimensions).some(k => /^index_name$/i.test(k)));
  }
  /** 组内需要选索引的指标数量（全部指标目录可见，图表网格自动跳过）。 */
  function indexDimMetrics(kind: string): string[] {
    const g = curatedGroups.value.find(x => x.key === kind);
    if (!g) return [];
    return g.metrics.filter(m => needsUnsetIndexDim(m));
  }
  function visibleMetrics(kind: string): string[] {
    const g = curatedGroups.value.find(x => x.key === kind);
    if (!g) return [];
    return g.metrics.filter(m => !needsUnsetIndexDim(m)).slice(0, chartLimit(kind));
  }
  const nodeOptions = computed(() => {
    const set = new Set<string>();
    for (const c of Object.values(charts.value)) {
      for (const s of c.result?.series ?? []) {
        const tag = nodeTagOf(s.tags);
        if (tag) set.add(tag);
      }
    }
    return [...set].sort();
  });

  /** 厂商目录声明的统计口径并集；阿里云目录不声明统计类型时退回通用三档。 */
  const statOptions = computed(() => {
    const set = new Set<string>();
    for (const d of catalog.value) for (const s of d.stats ?? []) set.add(String(s).toLowerCase());
    if (!set.size) return ['avg', 'max', 'min'];
    const order = ['avg', 'max', 'min', 'last', 'sum', 'value'];
    return order.filter(s => set.has(s));
  });

  const localPointCount = computed(() => {
    if (!selectedNode.value) return localCluster.value.length;
    return localNodes.value.filter(r => String(r.nodeName || '') === selectedNode.value).length;
  });

  /** 打开维度编辑器时按指标探测一次标签值；已加载图表无需额外请求。 */
  async function probeDimensionValues(metric: string, required: string[] = []): Promise<void> {
    if (serverOnly || !metric || dimensionProbe.value[metric]) return;
    const inst = selected.value;
    if (!inst) return;
    const seed: Record<string, string[]> = {};
    const add = (target: Record<string, string[]>, k: string, v: string) => {
      if (!v || AUTO_DIMENSION.test(k)) return;
      const list = target[k] || (target[k] = []);
      if (!list.includes(v)) list.push(v);
    };
    for (const state of Object.values(charts.value)) {
      if (state.metric !== metric) continue;
      for (const s of state.result?.series ?? []) {
        for (const [k, v] of Object.entries(s.tags || {})) add(seed, k, String(v));
      }
    }
    const needProbe = required.some(k => !(seed[k] && seed[k].length));
    if (!needProbe && Object.keys(seed).length) {
      dimensionProbe.value = { ...dimensionProbe.value, [metric]: seed };
      return;
    }
    try {
      const result = await api.cloudMetric({
        provider: inst.provider, instanceId: inst.instanceId, metric,
        hours: 1, stat: 'avg', period: Number(period.value) || undefined,
      });
      for (const s of result.series ?? []) {
        for (const [k, v] of Object.entries(s.tags || {})) add(seed, k, String(v));
      }
      dimensionProbe.value = { ...dimensionProbe.value, [metric]: seed };
    } catch {
      dimensionProbe.value = { ...dimensionProbe.value, [metric]: seed };
    }
  }

  /** 全量维度值：已加载序列的真实标签 + 按指标探测值 + 云侧节点快照 + 当前实例自动维度。 */
  function dimensionValues(dim: string, metric?: string): string[] {
    const key = String(dim || '').trim();
    if (!key) return [];
    const out = new Set<string>();
    if (metric) {
      for (const v of dimensionProbe.value[metric]?.[key] || []) out.add(v);
    }
    for (const c of Object.values(charts.value)) {
      for (const s of c.result?.series ?? []) {
        const v = s.tags?.[key];
        if (v) out.add(String(v));
      }
    }
    for (const n of detail.value?.nodes ?? []) {
      if (/^(nodeIP|node|nodeId)$/i.test(key)) {
        if (n.name) out.add(String(n.name));
        if (n.ip) out.add(String(n.ip));
      } else if (/^ip$/i.test(key) && n.ip) out.add(String(n.ip));
      else if (/^zone$/i.test(key) && n.zone) out.add(String(n.zone));
      else if (/^role$/i.test(key) && n.role) out.add(String(n.role));
    }
    if (/^(clusterId|uInstanceId)$/i.test(key)) {
      const id = selected.value?.instanceId;
      if (id) out.add(id);
    }
    if (/^appid$/i.test(key)) {
      const app = selected.value?.appId;
      if (app) out.add(String(app));
    }
    /* vip/vport 服务端已按实例事实自动补全，这里也把值列出来供用户核对/覆盖。 */
    if (/^vip$/i.test(key)) {
      const vip = selected.value?.vip;
      if (vip) out.add(String(vip));
    }
    if (/^vport$/i.test(key)) out.add('9200');
    /* 索引级指标（CES index_name 维度）直接复用「索引级时序」已拉到的全量索引名——
       527 个索引逐个手输不现实，这里给出可搜索候选。 */
    /* 腾讯 index_name 与阿里云引擎指标 index tag 共用同一份索引清单：
       两家都由连接侧 /_stats 采集提供真实索引名，用户不用手输。 */
    if (/^(index_name|indexName|index)$/.test(key)) {
      for (const s of indexSeries.value) {
        if (s?.index) out.add(String(s.index));
      }
    }
    return [...out].sort();
  }

  function clearLocal() {
    localSeq += 1;
    localCluster.value = [];
    localNodes.value = [];
    localLoading.value = false;
    localError.value = '';
    localUpdatedAt.value = 0;
    localKey = '';
  }

  let localKey = '';

  /** 同窗对照：服务端已落库的连接采集（cluster/node 两档），本地历史不足时明确留空。 */
  async function loadLocalCompare(force = false): Promise<void> {
    if (serverOnly || !compareLocal.value) return;
    const inst = selected.value;
    const link = inst?.link;
    if (!inst || !link) { clearLocal(); return; }
    const hours = Number(rangeHours.value) || 1;
    const node = selectedNode.value;
    const key = `${link.connId}|${hours}|${String(stat.value || 'avg')}|${node}`;
    if (!force && key === localKey && Date.now() - localUpdatedAt.value < 15_000) return;
    const seq = ++localSeq;
    localKey = key;
    localLoading.value = true;
    localError.value = '';
    const to = Date.now();
    const from = to - hours * 3600_000;
    const interval = hours <= 1 ? '60s' : hours <= 6 ? '5m' : '10m';
    const base = {
      connId: link.connId, fromMs: from, toMs: to,
      interval, agg: 'avg', size: 2000,
    };
    try {
      const clusterReq = api.monitorMetrics({ ...base, scope: 'cluster' });
      const nodeReq = node
        ? api.monitorMetrics({ ...base, scope: 'node' })
        : Promise.resolve({ records: [] as MonitorMetricsRecord[] });
      const [cluster, nodes] = await Promise.all([clusterReq, nodeReq]);
      if (seq !== localSeq) return;
      localCluster.value = cluster.records ?? [];
      localNodes.value = nodes.records ?? [];
      localUpdatedAt.value = Date.now();
    } catch (e: any) {
      if (seq !== localSeq) return;
      localCluster.value = [];
      localNodes.value = [];
      localError.value = String(e?.message || e);
    } finally {
      if (seq === localSeq) localLoading.value = false;
    }
  }

  /** 云图上的“本地对照”序列：同指标语义同窗历史；节点指标选中节点时按节点对照。 */
  function localSeriesFor(metric: string) {
    if (!compareLocal.value || !selected.value?.link) return [];
    const map = LOCAL_FIELDS[metric];
    if (!map) return [];
    const useNode = !!map.node && !!selectedNode.value;
    const records = useNode ? localNodes.value : localCluster.value;
    const node = selectedNode.value;
    const points: { t: number; v: number }[] = [];
    for (const r of records) {
      if (useNode && String(r.nodeName || '') !== node) continue;
      const v = localValue(r, map.field, stat.value);
      if (v == null) continue;
      const t = Number(r.timestamp);
      if (!Number.isFinite(t)) continue;
      points.push({ t, v });
    }
    if (!points.length) return [];
    points.sort((a, b) => a.t - b.t);
    const name = useNode ? `本地 · ${node}` : (map.node ? '本地集群均值' : '本地采集');
    return [{ name, points, dashed: true }];
  }

  watch(compareLocal, v => {
    if (v) void loadLocalCompare(true);
  });
  watch(selectedNode, () => {
    if (compareLocal.value && selected.value?.link) void loadLocalCompare(true);
  });

  function resetSelection() {
    selectedKey.value = '';
    detail.value = null;
    detailError.value = '';
    catalog.value = [];
    catalogError.value = '';
    charts.value = {};
    selectedNode.value = '';
    dimensionProbe.value = {};
    alarms.value = null;
    alarmsError.value = '';
    alarmsLoading.value = false;
    alarmUpdatedAt.value = 0;
    clearLocal();
  }

  /**
   * 宿主 iframe 握手期（token 还没下发）不发云请求：否则会先吃一个 401 再重试，
   * 页面闪一次「加载失败」。独立开页没有握手，直接返回。
   */
  async function whenIdentityReady(maxMs = 2000): Promise<void> {
    if (typeof window === 'undefined' || window.parent === window) return;
    const auth = useAuthStore();
    if (auth.probed) return;
    await new Promise<void>(resolve => {
      let stop: () => void = () => {};
      stop = watch(() => auth.probed, v => { if (v) { stop(); resolve(); } });
      window.setTimeout(() => { stop(); resolve(); }, maxMs);
    });
  }

  async function loadInventory(refresh = false): Promise<void> {
    if (serverOnly) return;
    await whenIdentityReady();
    if (inflight) return inflight;
    loading.value = true;
    error.value = '';
    inflight = (async () => {
      try {
        inventory.value = await api.cloudInstances(refresh);
        loadedAt.value = Date.now();
        if (!selectedKey.value) selectDefault();
      } catch (e: any) {
        error.value = String(e?.message || e);
        if (!inventory.value) inventory.value = null;
      } finally {
        loading.value = false;
        inflight = null;
      }
    })();
    return inflight;
  }

  /** 自动选中的实例键（用户手动改选后清空语义：目标晚到不再抢走用户的选择）。 */
  let autoSelectedKey = '';

  function selectDefault() {
    if (selectedKey.value) return;
    const byTarget = targetLinkedInstance.value;
    if (byTarget) {
      autoSelectedKey = `${byTarget.provider}/${byTarget.instanceId}`;
      void select(byTarget);
      return;
    }
    const linked = matchedInstance.value;
    if (linked) {
      autoSelectedKey = `${linked.provider}/${linked.instanceId}`;
      void select(linked);
      return;
    }
    const first = readyProviders.value[0]?.instances?.[0];
    if (first) {
      autoSelectedKey = `${first.provider}/${first.instanceId}`;
      void select(first);
    }
  }
  /* 顶栏切集群（含登录后目标晚于实例盘点才落位）：自动落位跟随目标连接；
     用户已手动选过其它实例则不抢。 */
  watch(() => useAppStore().target, (tid) => {
    const desired = linkedInstanceForTarget(tid);
    if (!desired) return;
    const key = `${desired.provider}/${desired.instanceId}`;
    if (!selectedKey.value || selectedKey.value === autoSelectedKey) {
      autoSelectedKey = key;
      if (selectedKey.value !== key) void select(desired);
    }
  });

  /** 把当前实例的观测现场收进快照（切走时调用）。 */
  function saveSnapshot(key: string) {
    if (!key) return;
    snapshots.set(key, {
      detail: detail.value,
      catalog: catalog.value.slice(),
      capabilities: { ...capabilities.value },
      charts: { ...charts.value },
      alarms: alarms.value,
      insights: insights.value,
      chartLimits: { ...chartLimits.value },
      at: Date.now(),
    });
    if (snapshots.size > SNAPSHOT_MAX) {
      /* 只留最近 8 台：云监控页的实例横条通常也就这么长，超出的按最早淘汰。 */
      const oldest = [...snapshots.entries()].sort((a, b) => a[1].at - b[1].at)[0];
      if (oldest) snapshots.delete(oldest[0]);
    }
  }

  async function select(instance: CloudInstance): Promise<void> {
    if (serverOnly) return;
    const key = `${instance.provider}/${instance.instanceId}`;
    if (selectedKey.value === key && detail.value) return;
    saveSnapshot(selectedKey.value);
    selectedKey.value = key;
    selectedNode.value = '';
    dimensionProbe.value = {};
    clearLocal();
    const hit = snapshots.get(key);
    if (hit && hit.detail) {
      /* 切回已看过的实例：先用现场立即出图，再静默刷新一轮（失败不回滚已显示的数据）。 */
      detail.value = hit.detail;
      detailError.value = '';
      detailLoading.value = false;
      catalog.value = hit.catalog;
      capabilities.value = hit.capabilities ?? {};
      catalogError.value = '';
      catalogLoading.value = false;
      charts.value = hit.charts;
      chartLimits.value = hit.chartLimits;
      alarms.value = hit.alarms;
      alarmsError.value = '';
      alarmUpdatedAt.value = hit.at;
      insights.value = hit.insights;
      insightsError.value = '';
      insightsUpdatedAt.value = hit.at;
      chartUpdatedAt.value = hit.at;
      void refreshSilently();
      return;
    }
    detail.value = null;
    detailError.value = '';
    catalog.value = [];
    catalogError.value = '';
    charts.value = {};
    alarms.value = null;
    alarmsError.value = '';
    alarmsLoading.value = false;
    alarmUpdatedAt.value = 0;
    insights.value = null;
    insightsError.value = '';
    insightsUpdatedAt.value = 0;
    await loadDetail();
  }

  /** 后台静默刷新：详情 / 告警 / 观测面 / 可见图各取一轮，期间不改加载态、不清屏。 */
  async function refreshSilently(): Promise<void> {
    const inst = selected.value;
    if (!inst) return;
    const stamp = selectedKey.value;
    const done = () => selectedKey.value === stamp;
    if (done()) {
      void api.cloudInstance(inst.provider, inst.instanceId)
        .then(out => { if (done()) detail.value = out.detail; })
        .catch(() => { /* 保留已显示数据 */ });
    }
    void loadAlarms(true);
    void loadInsights(true);
    await reloadCharts(false);
  }

  async function loadDetail(): Promise<void> {
    const inst = selected.value;
    if (!inst) return;
    detailLoading.value = true;
    detailError.value = '';
    try {
      const out = await api.cloudInstance(inst.provider, inst.instanceId);
      detail.value = out.detail;
    } catch (e: any) {
      detailError.value = String(e?.message || e);
    } finally {
      detailLoading.value = false;
    }
    void loadAlarms(true);
    void loadInsights(true);
    await loadCatalog();
    await loadCurated();
    saveSnapshot(selectedKey.value);
  }

  /** 全量体检：目录里每个指标真实查一次（几十秒），产出可用性盘点。 */
  async function loadCoverage(): Promise<void> {
    const inst = selected.value;
    if (!inst || serverOnly) return;
    coverageLoading.value = true;
    coverageError.value = '';
    try {
      coverage.value = await api.cloudMetricCoverage(inst.provider, inst.instanceId, Number(rangeHours.value) || 1);
    } catch (e: any) {
      coverageError.value = String(e?.message || e);
    } finally {
      coverageLoading.value = false;
    }
  }

  async function loadCatalog(): Promise<void> {
    const inst = selected.value;
    if (!inst) return;
    coverage.value = null;
    coverageError.value = '';
    catalogLoading.value = true;
    catalogError.value = '';
    try {
      const out = await api.cloudMetricCatalog(inst.provider, inst.instanceId);
      capabilities.value = (out as any).capabilities ?? {};
      catalog.value = out.metrics ?? [];
      const opts = statOptions.value;
      if (opts.length && !opts.includes(String(stat.value))) stat.value = opts[0];
    } catch (e: any) {
      catalogError.value = String(e?.message || e);
      catalog.value = [];
    } finally {
      catalogLoading.value = false;
    }
  }

  /**
   * 拉索引级时序：每个索引的查询 QPS / 写入 TPS / 延迟 / 存储。
   *
   * <p>这条路建在连接自身的 /_stats 上，因为三家云厂商都不提供 per-index 时序
   * （CMS `IndexQueryQPS` 需 Serverless appId；CES `IndexDocsLast` 实测 series=1/pts=0；
   * E-Mon 传具体 indexName 也 0 行）。服务端由采集器按索引差分落库，浏览器模式只给当前快照。</p>
   */
  async function loadIndexSeries(fresh = false, q = ''): Promise<void> {
    const inst = selected.value;
    if (!inst || serverOnly) return;
    indexSeriesLoading.value = true;
    indexSeriesError.value = '';
    try {
      const hours = Number(rangeHours.value) || 1;
      /* connId 比 coshName 稳定（实名可改）。limit 取 800：生产集群 567 个索引，
         一次拉全才叫「明细」；搜索框只做前端过滤，不重新请求（避免每敲一个字都打服务端）。 */
      const out = await api.monitorIndexSeries({
        connId: inst.link?.connId || undefined,
        /* 阿里云要用 E-Mon 引擎指标按索引补齐——直接带云实例 ID，服务端不必再反查连接映射。 */
        instanceId: inst.instanceId || undefined,
        provider: inst.provider || undefined,
        fromMs: Date.now() - hours * 3600_000,
        toMs: Date.now(),
        interval: hours <= 6 ? '1m' : hours <= 48 ? '10m' : '1h',
        agg: 'avg',
        limit: 800,
        ...(q ? { q } : {}),
      });
      indexSeries.value = out.series ?? [];
      indexSeriesDegraded.value = out.degraded || '';
      void fresh;
    } catch (e: any) {
      indexSeriesError.value = String(e?.message || e);
      indexSeries.value = [];
    } finally {
      indexSeriesLoading.value = false;
    }
  }

  /** 并发限流：一次最多 6 个云指标请求（两家 API 都有 QPS 限制）。 */
  async function limited<T>(tasks: Array<() => Promise<T>>, width = 6): Promise<void> {
    let i = 0;
    const workers = Array.from({ length: Math.min(width, tasks.length) }, async () => {
      while (i < tasks.length) {
        const idx = i++;
        try { await tasks[idx](); } catch { /* 单图失败不影响整组 */ }
      }
    });
    await Promise.all(workers);
  }

  /** 只加载当前页可见图表（首屏 12 张/组），全量目录分批展开。 */
  async function loadCurated(): Promise<void> {
    for (const g of curatedGroups.value) {
      await loadGroupFor(g.key);
    }
    if (!Object.keys(charts.value).length && catalog.value.length) {
      const tasks: Array<() => Promise<void>> = [];
      for (const d of catalog.value.filter(d => d.instanceScoped).slice(0, 6)) {
        tasks.push(() => loadMetric(d.name));
      }
      await limited(tasks);
    }
    if (compareLocal.value) void loadLocalCompare(true);
  }

  /** 展开更多时按需加载该组新页（已加载的跳过）。 */
  async function loadGroupFor(kind: string): Promise<void> {
    /* 两遍：首遍拉完可见窗口后可能又有指标补进窗口（状态变化导致），
       第二遍把它们也拉起来，否则模板会误显示「该时间窗无数据」。 */
    for (let pass = 0; pass < 2; pass++) {
      const tasks: Array<() => Promise<void>> = [];
      for (const name of visibleMetrics(kind)) {
        if (!charts.value[name] || (!charts.value[name].result && !charts.value[name].loading && !charts.value[name].error)) {
          tasks.push(() => loadMetric(name));
        }
      }
      if (!tasks.length) break;
      await limited(tasks);
    }
    chartUpdatedAt.value = Date.now();
  }

  /* ── E-Mon 三张引擎指标卡（集群状态 / 索引数 / 分片数）的重试—降级 ──
     真实取数：loadMetric → api.cloudMetric → CloudMonitorService.metric（20s 指标缓存，
     失败结果也缓存）→ AliyunEsCloudProvider.queryEmonMetric（HTTP 失败以 message 回传）。
     代码里没有游标/采集会话对象：等价物是服务端指标缓存与厂商地域/UID 探测缓存——
     重试时 fresh=true 跳过服务端指标缓存，等于丢掉旧采集结果、重建一次取数会话。
     仅「cursor does not exist / InstanceNotFound / 实例不存在」类特征重试一次；
     鉴权、参数错误不重试。连续两次都失败才降级：正文按数据源命名，原文只进 errorDetail。 */
  const EMON_CARDS: Record<string, string> = {
    'emon:aliyunes.elasticsearch.cluster.stats.status': '集群状态',
    'emon:aliyunes.elasticsearch.cluster.stats.indices.total': '索引数',
    'emon:aliyunes.elasticsearch.cluster.stats.indices.shards.count': '分片数',
  };
  const EMON_REVIVABLE = /(cursor does not exist|instancenotfound|instance not found|实例不存在|project id not found)/i;
  const EMON_NO_RETRY = /(invalidaccesskeyid|signaturedoesnotmatch|forbidden|unauthorized|accessdenied|invalidparameter|missingparameter|参数错误|鉴权)/i;
  /** 服务端把 E-Mon HTTP 失败装进 message；「该时间窗无数据」是正常空窗，不算失败。 */
  const EMON_FAILED_MESSAGE = /^E-Mon (触发|查询失败)/;

  function emonDegradeText(label: string, raw: string, instanceId: string): string {
    const cause = /cursor does not exist/i.test(raw) ? '采集会话失效'
      : /(instancenotfound|instance not found|实例不存在)/i.test(raw) ? `实例 ${instanceId || '-'} 不存在`
        : /project id not found/i.test(raw) ? '监控项目不存在'
          : '';
    return cause ? `E-Mon 数据源未就绪（${label}：${cause}）` : `E-Mon 数据源未就绪（${label}）`;
  }

  /** 三卡共用：失败收尾——可重试类先重建会话重试一次，仍失败才降级。 */
  async function settleEmonFailure(key: string, metric: string, dims: Record<string, string> | undefined,
                                   label: string, failure: string,
                                   refetch: () => Promise<CloudMetricResult>): Promise<void> {
    let raw = failure;
    if (EMON_REVIVABLE.test(raw) && !EMON_NO_RETRY.test(raw)) {
      try {
        const retried = await refetch();
        if (retried.series?.length || !EMON_FAILED_MESSAGE.test(String(retried.message || ''))) {
          charts.value[key] = { metric, dimensions: dims, loading: false, error: '', result: retried };
          return;
        }
        raw = String(retried.message || '') || raw;
      } catch (e: any) {
        raw = String(e?.message || e) || raw;
      }
    }
    charts.value[key] = {
      metric, dimensions: dims, loading: false, result: null,
      error: emonDegradeText(label, raw, selected.value?.instanceId || ''),
      errorDetail: raw,
    };
  }

  async function loadMetric(metric: string, dimensions?: Record<string, string>, chartKey?: string,
                            fresh = false): Promise<void> {
    const inst = selected.value;
    if (!inst) return;
    const key = chartKey || metric;
    const dims = dimensions && Object.keys(dimensions).length ? { ...dimensions } : undefined;
    charts.value[key] = { metric, dimensions: dims, loading: true, error: '', result: charts.value[key]?.result ?? null };
    const periodSec = Number(period.value) || 60;
    const requestedStat = String(stat.value || 'avg');
    /* 先按目录口径预判统计类型：命中就一次请求出图，不再「先取平均值、发现是快照/累计量再重取」。 */
    const pre = preselectStat(metricDefs.value.get(metric), metric, periodSec, requestedStat);
    const fetchOnce = (freshReq: boolean) => api.cloudMetric({
      provider: inst.provider, instanceId: inst.instanceId, metric,
      hours: Number(rangeHours.value) || 1,
      stat: pre ?? requestedStat,
      period: Number(period.value) || undefined,
      dimensions: dims,
      fresh: freshReq,
    });
    /* 浏览器/演示模式的云指标由服务端专属边界托管：不套 E-Mon 重试—降级，避免掩盖能力边界。 */
    const emonLabel = serverOnly ? '' : EMON_CARDS[metric] || '';
    try {
      const result = await fetchOnce(fresh);
      if (emonLabel && !result.series?.length && EMON_FAILED_MESSAGE.test(String(result.message || ''))) {
        await settleEmonFailure(key, metric, dims, emonLabel, String(result.message || ''), () => fetchOnce(true));
        return;
      }
      /* 语义口径校正：快照/累计量被「求和」画成平线时，自动按首选口径重取一次（只做一次）。 */
      const pref = preferredStatFor(metric, result.availableStats ?? []);
      if (!pre && pref && pref !== result.stat && result.availableStats?.includes(pref)
          && !charts.value[key]?.statAdjusted) {
        try {
          const fixed = await api.cloudMetric({
            provider: inst.provider, instanceId: inst.instanceId, metric,
            hours: Number(rangeHours.value) || 1, stat: pref,
            period: Number(period.value) || undefined, dimensions: dims, fresh,
          });
          charts.value[key] = { metric, dimensions: dims, loading: false, error: '', result: fixed, statAdjusted: true };
          return;
        } catch { /* 校正失败保留原结果 */ }
      }
      charts.value[key] = { metric, dimensions: dims, loading: false, error: '', result };
    } catch (e: any) {
      if (emonLabel) {
        await settleEmonFailure(key, metric, dims, emonLabel, String(e?.message || e), () => fetchOnce(true));
        return;
      }
      charts.value[key] = { metric, dimensions: dims, loading: false, error: String(e?.message || e), result: null };
    }
  }

  /**
   * `fresh=true` 强制回源（用户点刷新、60s 轮询）。
   * 切回实例的静默刷新走 fresh=false，让服务端 20s 短缓存接住——同一采样桶内的数据本来就一样，
   * 没必要因为「切了个实例」再打一遍云 API。
   */
  async function reloadCharts(fresh = true): Promise<void> {
    const entries = Object.entries(charts.value).map(([key, state]) =>
      [key, state.metric, state.dimensions] as [string, string, Record<string, string> | undefined]);
    await Promise.all(entries.map(([key, metric, dims]) => loadMetric(metric, dims, key, fresh)));
    chartUpdatedAt.value = Date.now();
    /* 强制刷新后把新现场写回快照，避免随后切回又看到刷新前的旧数据。 */
    if (fresh) saveSnapshot(selectedKey.value);
    if (compareLocal.value) void loadLocalCompare(true);
    void loadAlarms(true);
  }

  function dropChart(key: string) {
    if (!charts.value[key]) return;
    delete charts.value[key];
  }

  function setRange(hours: number) {
    rangeHours.value = hours;
    void reloadCharts();
  }

  function setStat(next: string) {
    stat.value = next;
    void reloadCharts();
  }

  function setPeriod(next: number) {
    period.value = next;
    void reloadCharts();
  }

  async function loadAlarms(force = false): Promise<void> {
    if (serverOnly) return;
    const inst = selected.value;
    if (!inst) { alarms.value = null; return; }
    const key = `${inst.provider}/${inst.instanceId}`;
    if (!force && alarms.value && Date.now() - alarmUpdatedAt.value < 15_000) return;
    alarmsLoading.value = true;
    alarmsError.value = '';
    try {
      const snap = await api.cloudAlarms(inst.provider, inst.instanceId, Number(alarmHours.value) || 24);
      if (selectedKey.value !== key) return;
      alarms.value = snap;
      alarmUpdatedAt.value = Date.now();
    } catch (e: any) {
      if (selectedKey.value !== key) return;
      alarms.value = null;
      alarmsError.value = String(e?.message || e);
    } finally {
      alarmsLoading.value = false;
    }
  }

  async function loadInsights(force = false): Promise<void> {
    if (serverOnly) return;
    const inst = selected.value;
    if (!inst) { insights.value = null; return; }
    const key = `${inst.provider}/${inst.instanceId}`;
    if (!force && insights.value && Date.now() - insightsUpdatedAt.value < 30_000) return;
    insightsLoading.value = true;
    insightsError.value = '';
    try {
      const snap = await api.cloudInsights(inst.provider, inst.instanceId);
      if (selectedKey.value !== key) return;
      insights.value = snap;
      insightsUpdatedAt.value = Date.now();
    } catch (e: any) {
      if (selectedKey.value !== key) return;
      insights.value = null;
      insightsError.value = String(e?.message || e);
    } finally {
      insightsLoading.value = false;
    }
  }

  /** 扩展观测单面翻页：把服务端下一页追加到该面（只对该 section 生效）。 */
  async function loadInsightMore(section: string, limit = 100): Promise<void> {
    const inst = selected.value;
    const snap = insights.value;
    if (!inst || !snap) return;
    const idx = (snap.sections || []).findIndex(s => s.key === section);
    if (idx < 0) return;
    const cur = snap.sections[idx]!;
    const offset = (cur.offset ?? 0) + cur.rows.length;
    const page = await api.cloudInsightsPage({
      provider: inst.provider, instanceId: inst.instanceId, section, offset, limit,
    });
    if (selectedKey.value !== `${inst.provider}/${inst.instanceId}`) return;
    const sections = snap.sections.slice();
    sections[idx] = { ...page, rows: [...cur.rows, ...(page.rows || [])] };
    insights.value = { ...snap, sections };
  }

  function setAlarmHours(hours: number) {
    alarmHours.value = hours;
    void loadAlarms(true);
  }

  function seriesFor(chartKey: string) {
    const state = charts.value[chartKey];
    const result = state?.result;
    if (!result) return [];
    const metric = state.metric;
    const all = result.series ?? [];
    const node = selectedNode.value;
    /* 节点筛选只作用于带节点标签的序列；集群级序列（无标签）保持可见。 */
    const filtered = node
      ? all.filter(s => {
          const tag = nodeTagOf(s.tags);
          return !tag || tag === node;
        })
      : all;
    return filtered.map((s, idx) => {
      const label = tagLabelOf(s.tags);
      return {
        name: label || (all.length === 1 ? (SHORT_LABELS[metric] || result.label || result.metric) : `序列 ${idx + 1}`),
        points: (s.points ?? []).map(p => ({ t: p.ts, v: p.value })),
      };
    }).filter(s => s.points.length > 0);
  }

  function chartMeta(chartKey: string) {
    const state = charts.value[chartKey];
    const metric = state?.metric || chartKey;
    const def = metricDefs.value.get(metric);
    const result = state?.result;
    const requestedStat = result?.requestedStat ?? null;
    const requestedPeriod = result?.requestedPeriod ?? null;
    const demanded = shortLabel(def?.label);
    /* 官方说明是枚举/语义解释时 shortLabel 返回空串——这句解释必须留在卡上（限长），
       否则「集群状态 0」「快照状态 -1」这类枚举值会被误读成异常或空数据。 */
    const official = String(def?.label || '').trim();
    const droppedOfficial = !demanded && official
      ? (official.length > 140 ? official.slice(0, 140) + '…' : official) : '';
    return {
      /* 短名表只覆盖常用名词；其余一律用厂商目录里的官方中文说明（截断到可扫读长度）。
         官方说明是枚举/语义解释时 shortLabel 返回空串 → 用指标名兜底，不把解释句当标题。 */
      title: SHORT_LABELS[metric] || demanded || metric,
      unit: displayUnit(def?.unit || state?.result?.unit || ''),
      metricName: metric,
      dimensions: state?.dimensions,
      note: [METRIC_NOTES[metric], droppedOfficial, result?.caliberNote, result?.message].filter(Boolean).join('；'),
      stat: result?.stat || String(stat.value || 'avg'),
      period: result?.period || (Number(period.value) || 60),
      requestedStat,
      requestedPeriod,
      availableStats: result?.availableStats ?? [],
      caliberAligned: !!result && ((!!requestedStat && requestedStat !== result.stat)
        || (!!requestedPeriod && requestedPeriod !== result.period)),
    };
  }

  function reset() {
    inventory.value = null;
    loadedAt.value = 0;
    error.value = '';
    resetSelection();
  }

  return {
    serverOnly, inventory, providers, readyProviders, loading, error, loadedAt,
    selectedKey, selected, selectedProvider, detail, detailLoading, detailError,
    catalog, capabilities, catalogLoading, catalogError, metricDefs,
    indexSeries, indexSeriesLoading, indexSeriesError, indexSeriesDegraded, loadIndexSeries, curatedGroups, charts, chartUpdatedAt, nodeOptions,
    rangeHours, stat, period, statOptions, selectedNode,
    compareLocal, localCluster, localNodes, localLoading, localError, localUpdatedAt, localPointCount,
    alarms, alarmsLoading, alarmsError, alarmHours, alarmUpdatedAt,
    insights, insightsLoading, insightsError, insightsUpdatedAt, loadInsights, loadInsightMore,
    coverage, coverageLoading, coverageError, loadCoverage,
    nodeNames, matchedInstance, dimensionValues, probeDimensionValues,
    loadInventory, whenIdentityReady, select, selectDefault, loadDetail, loadCatalog, loadMetric, reloadCharts, loadLocalCompare,
    loadAlarms, setAlarmHours, setRange, setStat, setPeriod, seriesFor, localSeriesFor, chartMeta, dropChart, reset,
    kindTitles: KIND_TITLES, chartLimit, moreCharts, allCharts, visibleMetrics, indexDimMetrics, loadGroup: loadGroupFor, CHART_PAGE,
  };
});

/** 厂商原生统计口径 → 中文短名（图卡口径条与目录提示共用）。 */
export function cloudStatLabel(stat: string): string {
  switch (String(stat || '').toLowerCase()) {
    case 'avg': return '平均';
    case 'max': return '峰值';
    case 'min': return '最小';
    case 'last': return '最新';
    case 'sum': return '求和';
    case 'value': return '原始值';
    default: return String(stat || '—');
  }
}
