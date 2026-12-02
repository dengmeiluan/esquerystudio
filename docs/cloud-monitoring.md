# 云监控接入（阿里云 / 腾讯云 ES）

实时监控大屏新增「云监控」区：用两家官方 SDK 盘点云上 ES 实例，**按实例连接把云实例与本地集群连接匹配**，匹配后直接展示云监控的原生指标目录与时序。集群本身的观测仍走已保存的连接（`_nodes/stats` / `_cluster/health` 等），云监控是匹配后的第二数据面。

## 配置

云账号只在**服务端**配置；AK/SK 不写仓库、不下发浏览器、不出现在 MCP 响应里。

| 配置键 | 环境变量（推荐） | 说明 |
|---|---|---|
| `esquerystudio.cloud.enabled` | — | 总开关，缺省 true；关闭后端点返回明确未启用状态，不发起任何云调用 |
| `esquerystudio.cloud.aliyun.enabled` | — | 阿里云子开关 |
| `esquerystudio.cloud.aliyun.access-key-id` | `ALIBABA_CLOUD_ACCESS_KEY_ID`（兼容 `ALIYUN_AK`） | 阿里云 AccessKeyId |
| `esquerystudio.cloud.aliyun.access-key-secret` | `ALIBABA_CLOUD_ACCESS_KEY_SECRET`（兼容 `ALIYUN_SK`） | 阿里云 AccessKeySecret |
| `esquerystudio.cloud.aliyun.regions` | `ALIYUN_ES_REGIONS`（逗号分隔） | 扫描地域；缺省 `cn-hangzhou,cn-shanghai,cn-beijing,cn-shenzhen` |
| `esquerystudio.cloud.tencent.enabled` | — | 腾讯云子开关 |
| `esquerystudio.cloud.aliyun-intl.enabled` | — | 阿里云**国际站**第二账号子开关（与国内账号并存） |
| `esquerystudio.cloud.aliyun-intl.access-key-id` | `ALIYUN_INTL_ACCESS_KEY_ID`（兼容 `ALIYUN_INTL_AK`） | 国际站 AccessKeyId |
| `esquerystudio.cloud.aliyun-intl.access-key-secret` | `ALIYUN_INTL_ACCESS_KEY_SECRET`（兼容 `ALIYUN_INTL_SK`） | 国际站 AccessKeySecret |
| `esquerystudio.cloud.aliyun-intl.regions` | `ALIYUN_INTL_REGIONS`（逗号分隔） | 国际站监控地域；缺省 `ap-southeast-1,cn-hongkong` |
| `esquerystudio.cloud.tencent.secret-id` | `TENCENTCLOUD_SECRET_ID`（兼容 `TENCENT_SECRET_ID`） | 腾讯云 SecretId |
| `esquerystudio.cloud.tencent.secret-key` | `TENCENTCLOUD_SECRET_KEY`（兼容 `TENCENT_SECRET_KEY`） | 腾讯云 SecretKey |
| `esquerystudio.cloud.tencent.regions` | `TENCENT_ES_REGIONS`（逗号分隔） | 扫描地域；缺省 `ap-guangzhou,ap-shanghai,ap-beijing` |
| `esquerystudio.cloud.cache-ttl-ms` | — | 实例清单缓存，缺省 30000ms；手动刷新可绕过 |
| `esquerystudio.cloud.metric-cache-ms` | — | 指标时序短缓存，缺省 20000ms；切台/轮询/MCP 复用同一采样桶结果，页面「刷新」与 60s 轮询走 `fresh=true` 绕过，`0` 关闭 |

### 时延与渲染口径(1.0.115)

- **一次请求出图**:发请求前先按目录声明的「周期 → 统计类型」预选口径(`preselectStat`),命中就不再走「先取平均值、发现是快照/累计量再重取」的第二次往返;目录没声明时才回退到响应后校正。
- **时序短缓存**:同实例/指标/周期/统计/维度/时间窗在 `metric-cache-ms`(缺省 20s)内复用;窗口端点对齐到整分钟,同一次渲染与重试不会因毫秒差变成新键。页面「刷新」与 60s 轮询带 `fresh=true` 强制回源,避免看到旧点。
- **实例详情不再重复探测**:阿里云老式域名(es-cn-x.elasticsearch.aliyuncs.com)不含地域段,原先每台详情要逐地域 describe/health 探测再在详情内重探一次,生产实测单台 3.7–9.9s。现按实例记住地域(探明一次复用),详情按 `metric-cache-ms` 短缓存;缓存只存厂商事实,响应拷贝挂本次调用者的 `link`,权限判定不吃缓存。
- **KPI 条自身取数**:切实例/时间窗/统计口径后按需预取(已加载或加载中跳过),跨分组也能出卡,不再依赖某张图恰好翻到可见窗口。
- **排版门禁**:KPI 数值 `nowrap + ellipsis`(曾把「分片数 1136」折成 113/6)、副标签过滤 `Count`/`%` 等无信息量单位、KPI 条按 7/6/5/4/3/2/1 显式分栏(14 卡不留 1~2 卡残行)、走势图卡 `height:100%` 等高;网格刻度保留小数(曾把 0.75/0.5/0.25 印成 1/1/0)。像素验收:1600/1280/1024/768/390 五档,`scrollWidth-clientWidth=0`、KPI 无裁切。

示例（只放环境变量，不要把密钥写进 yml）：

```bash
export ALIBABA_CLOUD_ACCESS_KEY_ID=...
export ALIBABA_CLOUD_ACCESS_KEY_SECRET=...
export ALIYUN_ES_REGIONS=cn-shanghai
export TENCENTCLOUD_SECRET_ID=...
export TENCENTCLOUD_SECRET_KEY=...
export TENCENT_ES_REGIONS=ap-shanghai
```

AK/SK 需要的只读权限：

- 阿里云：Elasticsearch `ListInstance` / `DescribeInstance` / `ListAllNode` / `DescribeElasticsearchHealth`；云监控 `DescribeMetricMetaList` / `DescribeMetricList`（命名空间 `acs_elasticsearch`）。
- 阿里云国际站：**ES 控制面 API 未开放公网入口**，实例清单由云监控
  `DescribeMetricLast` 的 `clusterId` 维度自动枚举；因此国际账号只需要云监控只读权限
  （`DescribeMetricMetaList` / `DescribeMetricList` / `DescribeMetricLast` / `DescribeMetricRuleList`）。
  实例名与连接匹配按 `<clusterId>.elasticsearch.aliyuncs.com` 端点比对，与国内一致。
- 腾讯云：ES `DescribeInstances` / `DescribeViews`；云监控 `DescribeBaseMetrics` / `GetMonitorData`（命名空间 `qce/ces`）。

> 该面板装配在完整控制台（独立 jar / Boot 2.7 console / Chrome 浏览器扩展的服务端模式）；薄宿主 `boot-support`（Boot 2.3–4.2）只承载查询工作台与 MCP，不装配云 SDK Bean。

## 匹配规则

每个云实例按以下优先级匹配一条**当前用户可见**的连接档案：

1. **端点精确**：连接 `host` 等于实例域名（阿里云 `domain`、腾讯云 `EsDomain`）或腾讯云内网 VIP；`matchedBy=endpoint`。
2. **实例 ID**：连接 `host` 包含实例 ID（专有域名/私网域名常见）；`matchedBy=instanceId`。
3. **名称**：连接名与实例名（阿里云 `description`、腾讯云 `instanceName`）完全相同；`matchedBy=name`。

未匹配的实例仍可查看云侧快照与云监控指标，但不会切换连接；卡上提供「复制连接地址」。匹配到的卡提供「切到连接」，点击即切目标连接，大屏其余部分继续用该连接观测。

节点联动：阿里云 `ListAllNode.host` 与 ES `_nodes/stats` 的 `name` 同名（CMS 节点指标的 `nodeIP` 标签也是该名字），因此云侧节点行可直接定位本页节点卡并按实例过滤节点视图。腾讯云 `NodeView` 只有节点 ID/IP，本地连接未暴露 host 时只展示云侧节点，不做假匹配。

## 云监控指标

### 阿里云

- 命名空间：`acs_elasticsearch`，目录 153 项（集群级 + 节点级 + 历史 Serverless/Logstash 指标）。
- 实例维：`clusterId` 在指标声明该维度时自动注入；节点维 `nodeIP` 以标签返回（值即节点名）。
- **实测可达面（2026-11-29，实例 `es-cn-cfn402duf0003fmmv`）**：153 项中 **65 项有真实数据**（cluster 19 + node 46，节点族一次返回全部 9 个节点序列）。其余 88 项是 `appId`/`action`/`appType`/`hotwarm`/`logstash` 维度族：`appId` 是 CMS 账号侧的应用枚举值，`DescribeMetricList`/`DescribeMetricLast`/`DescribeMetricTop` 在省略 `Dimensions` 时均返回 0 行，CMS 也没有提供枚举接口——实例信息推不出，属于厂商侧边界，页面按维度缺口如实标注而不是留空白。
- **分组按可达性**：声明 `clusterId`/`uInstanceId` 的按名字进集群 / 节点 / **索引**三组——`IndexSearchQPS`、`IndexSearchDelayMax`（阿里 `userId+clusterId`）与 `IndexDocs`、`IndexSpeed`、`IndexLatency*`（腾讯 `uInstanceId`）实测都出数，正是控制台「索引」页的主看板；只有账号侧维度（`appId`/`appType`/`action`/`hotwarm`/`datastream_name`）的才进「应用/索引维度指标」。此前 `IndexQueryQPS` 一类按名字被归进「索引指标」，产线上该组 10 张图全空。
- 常用：`ClusterQueryQPS`、`ClusterIndexQPS`、`ClusterSearchLatency`、`ClusterStatus`、`ClusterNodeCount`、`ClusterShardCount`、`NodeCPUUtilization`、`NodeHeapMemoryUtilization`、`NodeDiskUtilization`、`NodeLoad_1m`、`JVMGCOldCollectionDuration`、`SearchThreadpoolQueue`、`NodeStatsDataDiskUtil` 等。
- 周期：目录 `Periods` 声明 30/60/300s（153 项全部含 60/300s，39 项含 30s）。请求不支持的周期自动向上对齐并在 `caliberNote` 说明。
- **长区间**：目录虽只声明到 300s，`DescribeMetricList` 实测接受 900/1800/3600/21600/86400s。窗口超过 1440 点时先按阶梯放大周期（7 天用 900s、回 672 点覆盖 167.8h；14 天用 900s、回 1344 点覆盖 335.8h）；仍超限再按「1440 ÷ 预估序列数」个时间点分段拉取（节点指标 9 节点时每段 160 点），`caliberNote` 写明已分几段。
- 统计类型：CMS 目录不声明，按实际数据点回传校准（实测 `ClusterQueryQPS` 只回 `Average`，`NodeCPUUtilization` 回 `Average+Maximum`）。请求不支持的统计类型时按「均值 → 峰值 → 最小 → 求和 → 原始」顺序对齐并明示，**绝不把 `Average` 冒充峰值**。
- 不需要开通 E-Mon；E-Mon 不可用不影响本接入。
- **控制台「概览」分组对齐**：控制台基础监控「概览」的 26 张图（集群 12 + 节点 14）与 SDK 目录 1:1 对应，顺序已写入首选表；实测 25/26 有真实数据、26 项并发拉取总耗时 1.09s（p50 180ms / p95 239ms / max 319ms），最新点距当前 26–86s，连续 4 分钟轮询每次都有新采样桶。唯一空图 `ClusterSlowSearchingCount` 在控制台同为空白，三个实例、三种时间窗均无数据（不是接入缺陷）。
- **页面时间窗**：与控制台一致为 1h / 3h / 6h / 12h / 1d / 3d / 7d / 14d（页面实测 7 天 x 轴 11-21 → 11-28、14 天 11-14 → 11-28）。MCP `cloud_metrics` / `cloud_metrics_batch` 同样支持 `hours` 1..336 或显式 `fromMs`/`toMs`，`period` 上限 86400。

### 腾讯云

- 命名空间：`qce/ces`（Elasticsearch 集群/索引/推理），目录 349 项。
- 实例维：`uInstanceId` 在指标声明时自动注入；`appid`/`vip`/`vport` 由实例清单事实自动补全（见下）。
- **实例事实自动补维度（2026-11-29）**：`appid` 取自 `InstanceInfo.AppId`、`vip` 取自 `EsVip`、`vport` 取自域名端口（缺省 9200）。此前只注入 `uInstanceId`，凡带 `appid+...` 组的指标一律停在「需补充维度」——厂商控制台能画图是因为它本来就知道这些值。补全后 `VipInByte`/`VipOutByte` 等无需任何手填即出曲线，`caliberNote` 写明「已按实例信息自动补维度：AppId、vip、vport」。显式传参优先于事实。
- **实测可达面（2026-11-29，实例 `es-i7g8fi59` / `es-ohgp58xr`）**：349 项中 **142 项有真实数据**（cluster 67 + node 75），其余 207 项为 `hotwarm`/`nodeId+setid`/`datastream_name`/`device+env+ip` 维度族——要求冷热分离部署或逐数据流枚举，实例信息给不出这些值，纯 SSD 实例上厂商侧本就是空图。
- **分组按可达性，不按名字语义**：`uInstanceId` 与 `appid+vip` 组进集群/节点/索引（`Index*` 名字的进索引组，实测全部出数）；`hotwarm`/`nodeId`/`index_name`/`datastream_name` 组进「应用/索引维度指标」。此前 `IndexStatus` 一类按名字被归进「索引指标」，导致该组整组空白。
- 周期/统计：目录 `PeriodsSt` 逐周期声明。实测 349 项全部含 300/3600/86400s、324 项含 60s；统计类型分布 avg 161 / max 157 / last 63 / sum 13（**没有 min**）。请求 60s 但指标只有 300s 时自动上移；超过 1440 点也自动放大周期或截断并在 `caliberNote` 说明。
- 常用：`CpuUsageAvg`、`CpuLoad1minAvg`、`ClusterNodeSearchSpeedSum`、`ClusterNodeIndexSpeedSum`、`ClusterNodeSingleOldGcDurationMax`、`ClusterNodeDiskWriteIopsRateMax` 等。
- 周期/统计：目录 `PeriodsSt` 逐周期声明。实测 349 项全部含 300/3600/86400s、324 项含 60s；统计类型分布 avg 161 / max 157 / last 63 / sum 13（**没有 min**）。请求 60s 但指标只有 300s 时自动上移；超过 1440 点也自动放大周期或截断并在 `caliberNote` 说明。
- 维度组合：例如 `appid+cluster_name+datastream_name+index_name`、`appid+hotwarm+uinstanceid`。实例维度只在指标声明 `uInstanceId` 时自动注入；不按实例维度采集的指标必须手填维度，否则返回明确提示而不是空图。
- `GetMonitorData` 返回 `Values`/`AvgValues`/`MaxValues`/`MinValues`；按所选口径取数组，缺失时回退 `Values`（不伪造）。
- **控制台「集群概览」同序**:腾讯控制台基础监控首屏是健康状态 / 分片 / 自动快照 / 资源(CPU·JVM·磁盘),再是 HTTP 连接、慢查询、待处理任务;页面集群组首选表按同一顺序排列(`Status`、`ShardNum`、`ShardNumLimitPercen`、`AutoSnapshotStatus`、`CpuUsageAvg`、`JvmMemUsageAvg`、`DiskUsageAvg`、`ClusterHttpCurrentOpen`、`ClusterSlowSearchCount1min`、`ClusterSlowIndexingCount1min`、`ClusterNumberOfPendingTasks`、`CpuLoad1minAvg`),默认 12 张图不再被字母序里的空指标占位;节点组首选查询/写入速率与 GC/IOPS 峰值。
- **KPI 条自身取数**:切实例 / 时间窗 / 统计口径后按需预取 KPI 指标,跨分组也能出卡(索引组文档数、节点组查询 QPS);健康状态按控制台语义显示绿/黄/红。
- **无样本指标如实为空**:「共享存储总用量」(`ClusterCosBucketStorageSize`,声明维度仅有 `uInstanceId`)与 3 个 hotwarm forceMerge 队列(`appid+hotwarm+uinstanceid`)——补齐 `appid`、`hotwarm=hot/warm/all` 并放宽到 7/14/30 天后仍无数据点,与控制台展示的「该指标不支持1分钟粒度」/空图一致;页面标注口径与提示,不伪造 0。

## 云告警

### 阿里云

- 规则：`DescribeMetricRuleList`（`acs_elasticsearch`）读取全部规则；critical/warn/info 三级阈值逐项转成可读条件（如「均值 ≥ 90（连续 3 次）」），保留规则状态与启停。
- 当前触发：逐规则 `DescribeAlertingMetricRuleResources` 读取资源级告警（维度含 `clusterId` 才归属该实例），展示等级、当前值、阈值、开始/最近告警时间。
- 历史：`DescribeAlertLogList`（≤7 天）按实例 ID/维度过滤；读不到时只给 warning，不伪造「无告警」。
- 规则列表 60s 缓存；规则接口失败时明确报错，不返回假空态。

### 腾讯云

- 策略：`DescribeAlarmPolicies` 命名空间 `CES`（注意与指标命名空间 `qce/ces` 不同）；逐条件展开为规则（指标/周期/操作符/阈值/连续周期）。
- 事件：`DescribeAlarmHistories`（`MT_QCE` + `CES`）失败时回退 `DescribeBasicAlarmList`（`ViewNames=["CES"]`、时间单位为秒；厂商标记废弃），回退原因写入 `warnings`；仍失败则返回策略面 + warning，不伪造事件。
- 事件按 `AlarmObject`/维度中的实例 ID 过滤；活跃事件进 `active`，并同时叠加到走势图事件条。

## HTTP 端点

全部只读，挂在 `/api/cloud`（页面读键 `live` / `overview`）：

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/cloud/accounts` | 账户配置面（是否配置、地域、提示；**仅 ADMIN**，不回显密钥） |
| GET | `/cloud/instances?refresh=` | 双云实例盘点（跨地域、跨页拉全）+ 连接匹配 + 总数/已接入数 |
| GET | `/cloud/instances/{provider}/{id}` | 实例详情：云侧健康、节点快照、匹配连接 |
| GET | `/cloud/instances/{provider}/{id}/metrics/catalog` | 厂商原生指标目录（名称/中文说明/单位/维度组合/周期/统计类型/类型） |
| GET | `/cloud/instances/{provider}/{id}/metrics?metric=&fromMs=&toMs=&period=&stat=&dimensions=` | 任意指标时序；`dimensions` 为 JSON 对象；响应含生效的 `period`/`stat`/`availableStats`/`caliberNote` |
| GET | `/cloud/instances/{provider}/{id}/alarms?hours=` | 云告警规则 + 当前触发 + 时间窗历史（1..168h；部分接口失败进 `warnings`） |

缺口语义：某地域失败不拖垮另一地域（`warnings`），另一家厂商失败不拖垮本家（`ok=false + error`）；刷新失败保留上次成功快照并标 `stale=true`；未配置时返回明确提示而不是空列表。

## MCP

新增第 18 组 `cloud`（6 个只读 action）：

| action | 工具名 | 说明 |
|---|---|---|
| `instances` | `cloud_instances` | 实例盘点 + 匹配连接；API key 只看到匹配到自己可读连接的实例 |
| `instance` | `cloud_instance` | 实例详情与节点快照 |
| `metric_catalog` | `cloud_metrics_catalog` | 指标目录全量（默认 500 = 一整份；可按 kind / 关键词过滤，`offset`/`limit` 分页，响应含 `filtered`/`nextOffset`；每项含 `periodOptions`/`stats`/`dimensionGroups`） |
| `metrics` | `cloud_metrics` | 任意指标时序（`hours` 1..336 / `fromMs`+`toMs` / `period` 30..86400 / `stat` / `dimensions`；返回生效口径与实际可用统计类型） |
| `metric_batch` | `cloud_metrics_batch` | ≤12 个指标一次查（同一时间窗/周期/维度，同样支持 `hours` 到 336 或显式 `fromMs`/`toMs`；逐指标 `ok`/`error`，口径逐项对齐） |
| `alarms` | `cloud_alarms` | 规则 + 当前触发 + 历史（1..168h；腾讯历史接口不可用时回退并在 `warnings` 明示） |

资源 `esquerystudio://cloud/instances` 返回同一盘点结果。API key 形态必须能把目标实例匹配到一条有 `read` 权限的连接，否则返回 `MCP_CLOUD_FORBIDDEN`——云实例不能成为绕开连接边界的旁路。

浏览器扩展与本地 stdio **不提供**云监控：两组都是服务端专属，会返回明确原因（官方 SDK 与 AK/SK 不下发客户端），不伪造数据。

## 页面（专属云监控页 `/cloud`）

云监控是**独立工作台页面**（健康与诊断组），不再硬塞进实时大屏：

- 深链 `#/cloud?conn=<connId>`：只决定先看哪个云实例，**不改全局观测目标**（切目标会连带其它页面数据面换端点）；要切换时点实例卡「切到此连接」显式执行。
- **选中即稳定链接**：地址随选中实例同步——已接入连接写 `?conn=<connId>`，未接入连接写 `?instance=<provider>:<instanceId>`；复制地址或刷新后落回同一实例。深链优先于顶栏目标的默认落位；首次身份落地（新浏览器/清缓存）不再清 URL 深链，只有真正换人/登出才清 query。
- 厂商页签（全部 / 阿里云 / 腾讯云，带实例计数）：只换展示面；切到某厂商时若当前选中不在该厂商，自动落到该厂商第一个实例，详情区不会残留上一家实例。
- 页头汇总（实例数 / 已接入连接）+ 两家云控制台出口；页面契约 `cloud`（54 页），端点 `/api/cloud` 归 `cloud` 页读键，MCP 工具页归属同为 `cloud`。
- 实时大屏只保留一条「云监控」入口卡（携带当前连接跳转），不再内嵌图表。

布局：**KPI 总览条**（云实例 / 已接入连接 / 云告警 / 指标目录四卡）+ **左实例导航栏（264px，已匹配连接排前、限高内滚）+ 右观测工作区**；≤1100px 上下列堆叠。选实例即切换整个右区（健康、节点快照、告警、图表、目录），不再把实例卡铺满整页。

页面内：

- 左栏实例项：状态点、名称、厂商、匹配标识、地域与节点数；点击即切换观测对象。
- 双云实例卡（非 split 布局时）：状态、版本、地域、节点数、匹配连接/正在观测标识；点击选中。
- 详情：云侧健康、节点快照（可定位本地节点）、时间窗（30m/1h/6h/24h）、聚合（按厂商目录给出平均/峰值/最小/最新/求和）、采样周期（自动/30s/1m/5m/1h，越界自动对齐）。
- 云告警条：规则数、当前活跃事件、24h/7d 时间窗切换、手动刷新与云控制台出口；无触发时显示「当前时间窗无触发 · N 条规则在值守」；规则 chip 展示阈值/状态/作用域，历史可展开；接口限制以「限制」提示如实展示。
- 扩展观测（两家云厂商同构的只读面，每个面独立状态 `data` / `empty` / `unavailable` / `unsupported`）：
  - 阿里云：`ListInstanceIndices` 索引清单、`ListShardRecoveries` 分片恢复、`ListInstanceHistoryEvents` 运维事件、`ListSearchLog` 运行日志、`ListDiagnoseReport` 诊断报告、`DescribeDynamicSettings` 动态配置、`ListSnapshotReposByInstanceId` 快照仓库、`GetEmonGrafanaDashboards` / `GetEmonGrafanaAlerts` E-Mon 大盘与告警。实测：索引 143、动态配置 1、E-Mon 两面 `1501 project id not found`（未开通）。
  - 腾讯云：`DescribeViews` 集群/节点/Kibana 视图、`DescribeIndexList`、`DescribeInstancePluginList`、`DescribeInstanceLogs`、`DescribeInstanceOperations`、`DescribeForceMergeTask`、`DescribeClusterSnapshot`、`DescribeEsInstanceEventLists`、`DescribeDiagnose`。实测：视图 5（563 索引 / 1.85 亿文档 / 1136 分片）、索引 525、插件 15、日志 220 万+、运维事件 27、诊断 `DiagnoseNotOpen`（未开启）。
  - 接口存在不等于实例可用：未开通/未授权一律标 `unavailable` 并带厂商错误码，不把「拿不到」写成「无数据」。
  - 列表分页：索引 / 日志 / 运维事件 / 操作记录 / 插件 / 诊断走服务端翻页（`GET …/insights/{section}?offset&limit`，MCP 用 `section+offset+limit`）。腾讯单页硬上限 100 条（实测 Limit=200 仍回 100），必须按 `Offset` 翻；阿里云索引清单不返回总数，用「满页即还有更多」判断。响应带 `offset` / `hasMore`，页面「加载更多」按此持续取页（实测 525 个索引：50 → 200 条，请求 `offset=100`）。

- 图卡口径：卡头显示实际生效的「统计口径 · 采样周期」，被厂商对齐时以琥珀色提示并在 tooltip 说明；告警事件按指标叠加到对应走势图的事件条。
- 核心指标卡分「集群指标 / 节点指标」两组，自动过滤目录中不存在的项；图卡可展开（Esc 还原），多节点序列可点图例显隐。
- 「全部指标」目录浏览器：搜索、类型过滤（集群/节点/索引/应用维度）、仅实例级开关、分页浏览全量目录（阿里云 153 / 腾讯云 349）；类型徽标显示中文；指标有维度时进入行内维度编辑器，展示厂商维度组合/周期/统计口径；能由服务端按实例事实补全的维度名后带「自动」角标，留空即可。
- **KPI 卡内嵌迷你走势**（2026-11-29）：每张 KPI 卡底部按该指标已取到的采样点画一条 sparkline，数据零额外请求；少于 3 个点或全常量时不画（无形状可看，画直线反而误导），激活卡（对应当前分组）转品牌色。
- **空图归因**（2026-11-29）：图卡为空时按指标声明的维度给出缺口清单——「该指标需要维度 appId、indexName——厂商仅在账号侧提供这些取值，可在指标行的维度编辑器补齐后查询」，不再笼统显示「该时间窗无数据」。
- 序列图例按**任意标签维度**命名（节点名、`index_name`、`device`、`appid` 等），不再把多维度序列退化成「序列 1/2」；节点筛选只作用于节点标签序列。
- 高级附加维度 JSON 仍保留，并与行内维度合并（JSON 优先），用于目录未声明的特殊维度。
- 维度值来源：已加载序列的真实标签、打开编辑器时的一次标签探测、云侧节点快照（`nodeIP`/`ip`/`zone`/`role`）、腾讯云实例 `AppID`；其余值可手输。
- 「对照本地」默认开启：匹配到连接后，同一时间窗把服务端已落库的连接采集以**虚线**叠加到云指标图上（QPS/写入/搜索延迟/节点数/分片数，以及节点 CPU/Heap/Disk 等语义一致项），图例与 tooltip 双读数；节点指标选中节点时按节点对照，未选节点时用「本地集群均值」。卡头最大/均值只统计云侧实线，避免对照值污染云口径；本地无采样/无权限时明确显示「本地无采样/本地对照失败」。
- 实时刷新：云监控最小采样周期 60s，面板默认每 60s 自动刷新并在卡头显示「实时 · 更新 HH:mm:ss」；可暂停/恢复，也可手动刷新。
- 「切到连接」「只看该实例节点」「定位本地节点」「云控制台」「复制实例 ID」等联动/出口；从大屏入口进入时按同一连接匹配云实例。
- 浏览器/演示站显示「需要服务端模式」边界说明，不发请求。

## 官方 SDK / OpenAPI 核查（2026-11-29）

结论先行：**两家“看不到”的指标都不是我们漏接，而是产品维度或部署形态上本就不存在**。逐项证据：

### 阿里云：`appId` 族属于 Serverless 应用（这部分成立），但**还漏了一整层 E-Mon**

> 更正（2026-11-29 晚）：下面 Serverless 的结论本身没错，但它不是「阿里云监控不够用」的原因。
> 真正缺的是 **E-Mon 高级监控（引擎指标）**，已接入，见「E-Mon 高级监控」一节。

#### （原结论）`appId` 族属于 Serverless 应用，不是集群实例

- 官方文档《监控指标与告警配置》原文：“阿里云 Elasticsearch Serverless 检索增强型应用（8.17 版）的监控指标分为**应用维度、索引维度和 URL 维度**”。文档列出的 `AppRequestQPS` / `AppReadCU` / `AppStorageBytes` / `IndexQueryQPS` / `UriRequestQPS` 等，正是 CMS 目录里 52 个 `userId+appId+...` 指标。
- `appId` 的官方来源是 **es-serverless OpenAPI（2023-06-27）**：`GET /openapi/es-serverless/instances`（ROA 风格），返回 `result[].appId / appName / ownerId / regionId / appType / instanceId`。
- 实测（真凭据，Node 与 Java 双路验证，签名用 ISO8601 `x-acs-date` 作为 string-to-sign 第 5 段）：
  `cn-shanghai` / `cn-hangzhou` / `cn-beijing` / `cn-shenzhen` 全部 `totalCount=0`。
- 因此 `DescribeMetricList/Datapoint` 对这批指标要么报“缺维度”，要么在接受维度后返回 0 行——**账号里没有 Serverless 应用，就没有这些维度值**。
- 已接入：`AliyunEsCloudProvider#capabilityFacts` 会调用 ListApps 并把 `serverlessApps` 数量与结论透出给面板，空图据此说明原因。

### 腾讯云：`hotwarm` 族需要冷热分离部署，`nodeId+setid` 的 setid 不在台账

- `InstanceInfo` 直接给出事实字段：`EnableHotWarmMode`、`ColdNodeNum`、`FrozenNodeNum`、`DeployMode`、`FrozenDiskSize` 等。
- 实测两台实例（`es-i7g8fi59` / `es-ohgp58xr`）：`EnableHotWarmMode=false`、`ColdNodeNum=0`、`FrozenNodeNum=0`。
- `DescribeViews` 交叉印证：`NodeNum=3 / TotalNodeNum=3 / DataNodeNum=3`，没有任何冷/冻结节点。
- `nodeId+setid`：`InstanceInfo` 与 `NodeInfo` 都没有 `setid` 字段（`NodeInfo` 只有 `NodeType/NodeNum/DiskType/DiskSize/...`），该维度值不可得。
- 索引族：`DescribeIndexList(IndexType=normal)` 能枚举真实索引（该账号 `TotalCount=527`，`IndexMetaFields[].IndexName/AppId/ClusterName`）；但 CES 侧 `IndexDocsLast` / `IndexIndexSpeedAvg` / `IndexIsReadOnly` 用真实索引名请求后仍是 `series=1, pts=0`（1h 与 7d 都一样）——**服务端接受该维度组合但没有样本**，属厂商未上报。
- 已接入：`TencentEsCloudProvider#capabilityFacts` 返回 `enableHotWarmMode / coldNodeNum / frozenNodeNum / deployMode / appid / vip / vport`，面板据此归因。

### E-Mon 高级监控（引擎指标）——控制台「集群监控」大盘的真实数据源

官方 OpenAPI（版本 2017-06-13）共 **214 个 API**，与监控直接相关的有三个，本地 SDK 5.0.14 均带：

| API | 用途 |
|---|---|
| `GetEmonMonitorData` | 查询实例的 Grafana 指标监控数据（**我们缺的就是这个**） |
| `GetEmonGrafanaDashboards` | Grafana 大盘列表 |
| `GetEmonGrafanaAlerts` | Grafana 报警列表 |

指标名（官方《基础指标》，前缀均为 `aliyunes.`）：

| 类别 | metric | 含义 |
|---|---|---|
| cluster | `elasticsearch.index.summary.total.indexing.index_total_qps` | 集群总体写入 QPS |
| cluster | `elasticsearch.index.summary.total.search.query_total_qps` | 集群总体查询 QPS |
| cluster | `elasticsearch.cluster.stats.status` | 集群状态（0 绿 / 1 黄 / 2 红） |
| cluster | `elasticsearch.cluster.stats.indices.total` / `.shards.count` / `.shards.primaries` | 索引数 / 分片数 / 主分片数 |
| cluster | `elasticsearch.cluster.stats.nodes.count` | 节点数 |
| index | `elasticsearch.index.store.size.bytes` | 索引存储大小 |
| index | `elasticsearch.index.segments.count` / `.segments.memory.bytes` | Segments 数 / 内存 |
| node | `elasticsearch.node.stats.jvm.mem.heap_used_percent` | 节点堆内存使用率 |

三个实操要点（真凭据实测，缺一个都拿不到数）：

1. **ProjectId = `es-<账号UID>`**（如 `es-1689731940877382`）。传实例 ID 会得到 `project id not found`。
2. **`tags` 传空对象 `{}`** 才返回全部序列；传 `{clusterId:'*'}` 这类具体 key 且值不匹配时返回 **0 行**——很容易被误判成「厂商无数据」。
3. 签名用 **ACS3-HMAC-SHA256，结果是 hex**（base64 会被拒）；canonical request 是 `METHOD/path/query/headers/signedHeaders/bodyHash` 五段。SDK 的 `body` 字段会被当 query 发（服务端报 `Required request body is missing`），所以采用签名直连。

实测（`es-cn-cfn402duf0003fmmv`，1 小时 / 60s）：写入 QPS 296–499、查询 QPS 347–356、索引数 314–552、分片 2360、索引存储 975 GB–1.08 TB、Segments 8468–12214，各 58–60 个点。

接入方式：目录里以 `emon:` 前缀下发这 12 个指标（云监控页目录 153 → 165），`CloudMonitorService#metric` 按前缀路由到 `AliyunEsCloudProvider#queryEmonMetric`；MCP 的 `cloud_metrics` 同样可用（同一个 service）。

### SDK 层面确认「没有维度枚举接口」

逐个枚举了四套官方 SDK 的全部 Action（`javap` 读 client 方法表）：

| SDK | Action 数 | 与维度值相关的接口 | 结论 |
|---|---|---|---|
| `alibabacloud-cms20190101` | 60+ | `DescribeMetricMetaList`（只给维度名，不给值）、`DescribeMetricList/Last/Top`（均要求完整 Dimensions） | 无枚举接口；`DescribeMetricList` 省略 Dimensions 恒 0 行 |
| `alibabacloud-elasticsearch20170613` | 90+ | 无任何 app / 应用接口 | `appId` 只能走 es-serverless |
| `tencentcloud-sdk-java-monitor` | 100+ | **grep `dimension` 零命中**；`DescribeBaseMetrics` 只是指标元数据（Namespace+MetricName+Dimensions 过滤） | 无维度枚举接口 |
| `tencentcloud-sdk-java-es` | 80+ | `DescribeInstances`（台账）、`DescribeIndexList`（索引清单）、`DescribeViews`（实时视图）、`DescribeServerlessInstances/Spaces/Metrics` | 维度值只能从台账/索引清单来 |

### 反复验证过、确实不存在的捷径

| 尝试 | 结果 |
|---|---|
| CMS 省略 `Dimensions` 取全维度 | 0 行（`DescribeMetricList` / `Last` / `Top` 三者一致） |
| `DescribeMonitorGroups` 找应用分组 | 该账号无分组（`AlarmList=0`、`AlertLogList=0`） |
| 猜测 `appId` 为实例 ID / `default` / `kibana` | 均 0 行 |
| 腾讯 index 指标用 `*` / `.*` / `_all` 通配 | 0 行（通配被当字面值） |
| 腾讯 `hotwarm=hot/warm/all` × 7 天 | 0 行 |
| 腾讯 Serverless（`DescribeServerlessInstances` / `Spaces`） | `TotalCount=0` |
| 阿里 `ClusterRequest*QPS` / `ClusterEleasticSearchRequestsQPS` / `ClusterIndexWritesBlocked` 8 项 | 维度只有 `userId+clusterId`（可解析），但 1h 与 7d 均 0 行——厂商未上报 |

## 验证

- **QuoteHub 生产实测（2026-11-29，v1.0.116，`http://139.196.51.46:7788/quotehub`）**：
  - 阿里云实例 `prd-general-es`：分组「集群指标（25）/ 节点指标（74）/ 索引指标（2）/ 应用-索引维度（52）」；默认 12 张图 **1 张空**（`ClusterSlowSearchingCount`，厂商控制台同为空）；KPI 9 张中 **3 张带迷你走势**（待清理文档/查询 QPS/写入速率）；页面控制台 **0 错误**（修复前有 3 个 401）。
  - 腾讯云实例：集群指标（74），默认 12 张图 **0 张空**（修复前 VIP 入/出流量两张空，因 `vport` 未补）；KPI 14 张中 **7 张带走势**。
  - 索引指标组从产线上的「10 张全空」变为「2 张全部出数」（索引检索 QPS / 索引检索最大延时），并标注「该指标仅返回峰值，已按峰值展示」。
- **可达面普查（2026-11-29，官方 SDK 直连真凭据）**：
  - 阿里云 `es-cn-cfn402duf0003fmmv`：153 项 → **65 项有真实数据**（cluster 19 / node 46），节点族一次返回全部 9 个节点序列。`NodeCPUUtilization` 不传 `nodeIP` 得 9 条序列、传具体节点得 1 条；`ClusterIndexQPS` 自动带回 `userId` 并返回 59 点。
  - **`Length` 按行截断的坑（本次修复）**：CMS 的 `Length` 限制的是返回**行数**而非时间点数，上限 1440——9 节点实例取 24h/60s 时，`Length=1440` 只回 2 个节点（其余 7 个被静默截掉），1h 窗口给 `Length=200` 只回 4 个节点。服务端按「1440 ÷ 序列数」切窗口后实测：1h → 9 节点 × 59 点、24h → 9 节点 × 1439 点（10 段）、7d → 9 节点 × 672 点（5 段）。
  - 腾讯云 `es-i7g8fi59`：349 项 → **142 项有真实数据**（cluster 67 / node 75）。`VipInByte` 在**不传任何维度**时由实例事实补齐 `AppId/vip/vport` 并返回 59 点，`caliberNote` 写明「已按实例信息自动补维度：AppId、vip、vport」。
  - 不可达族：阿里 `appId`/`action`/`appType`（88 项）、腾讯 `hotwarm`/`nodeId+setid`/`datastream_name`/`device+env+ip`（207 项）。`DescribeMetricList`/`DescribeMetricLast`/`DescribeMetricTop` 省略 `Dimensions` 全部返回 0 行，CMS 无枚举接口——属厂商侧边界。
  - 首选表审计（`scripts/verify-cloud-census.mjs`，并发降到 3 以免 CMS 限流造成假阴性）：阿里 **52/52 全部出数**；腾讯 **47/47 全部出数**。
- 2026-11-27 真凭据探针（官方 SDK）：阿里云上海 5 实例、腾讯云上海 2 实例；`prd-general-es` 详情返回 GREEN / 10 节点；阿里云目录 153（97 项实例级），`NodeCPUUtilization` 返回 9 条按节点名分组的序列；腾讯云目录 349（313 项实例级），`ClusterNodeSearchSpeedSum` / `CpuUsageAvg` 返回真实时序。
- 口径/告警真凭据探针（2026-11-27）：阿里云 `ClusterQueryQPS` 请求峰值时数据点只有 `Average`，结果如实回 `stat=avg / availableStats=[avg]` 并给出对齐说明；`NodeCPUUtilization` 请求最小对齐到均值、`availableStats=[avg,max]`；阿里云告警规则 3 条（warn ≥90 / info ≥85，状态 OK、资源告警 0）。腾讯 `ClusterNodeSearchSpeedSum` 请求最小对齐到峰值；`BackingIndexIndexLatencyAvg` 从 60s 对齐到 300s；`BackingMergesTotal` 对齐到最新；索引类指标未填维度时明确返回「需要 appid+cluster_name+datastream_name」。腾讯 CES 策略 1 条（5 个条件），`DescribeAlarmHistories` 返回 INTERNAL 后回退基础告警列表并写入 warning（当前实例 0 条事件）。
- 服务层真凭据端到端：盘点 7 实例 / 3 已匹配；两家详情、目录、集群指标与节点指标全部落到真实数据。
- 单测：`CloudMonitorServiceTest` 10/10（匹配优先级、跨厂商合并、部分失败、陈旧快照、未配置不调用、缓存 TTL、缓存不污染连接可见性、指标透传、未知厂商、告警透传）；`CloudMonitorControllerTest` 3/3（权限面 + ADMIN 空快照仍回读连接目录，云实例匹配不为 0）；`CloudMetricFidelityTest` 6/6（厂商周期/统计对齐、1440 点预算、阿里云按数据点校准不伪造、腾讯数组回退、维度组合覆盖）；`CloudTools1127Test` 5/5（组面/只读标注/资源同口径/目录过滤/时序参数/批量与告警/key 连接范围门禁）。
- UI：`cloudMonitorPanel1127.spec.ts` 13/13（默认匹配实例、节点序列过滤、任意维度标签命名、时间窗/聚合/采样/维度透传、目录回退、切连接、节点过滤复位、图卡展开遮罩、120 条分页访问全量、同指标多维度并存、本地虚线对照开关、告警条/时间窗重查/历史展开、腾讯口径按钮与自动对齐标注、告警事件叠加图卡）；UI 全量 13,380 例、console 2,203 例（全仓 Java 2,300 例，zero-skipped 0 跳过）。
- 真 Chromium（standalone jar + 真凭据 + 本地连接桩），专属页 `#/cloud?conn=conn-prd`：页头显示 7 实例 / 1 已接入连接；厂商页签 `全部 7 / 阿里云 5 / 腾讯云 2`；默认选中 `prd-general-es`，6 张核心图出图，3 张显示「峰值 · 1分」口径对齐标注；云告警条读到 3 条规则（warn≥90 / info≥85，0 触发）。切腾讯云页签后仅剩腾讯实例（`qa2-es-tx` / `uat2-es-tx`），5 条 CES 条件与「限制」提示如实展示，无阿里残留。深链不改全局目标（`localStorage['esquerystudio.target']` 保持空），数据面零 401/404，浏览器控制台 0 错误。1024/390 无任何横向溢出（`.cm` 与 `.page` scrollWidth=clientWidth）。大屏侧仅剩「云监控」入口卡（无 `.cm` 内嵌），点击进入 `/cloud`。
- 页面布局（真 Chromium 实测）：`#/cloud` 四张 KPI（云实例 7「阿里 5 · 腾讯 2」/ 已接入 1 / 云告警无触发 3 条规则 / 指标目录 153「97 项可直接按实例查询」）；左实例栏 264px、右工作区 860px 双栏；点左栏 `uat2-es-tx` 后右区整体切到腾讯（5 条 CES 条件、3 节点快照、目录 349）；1440/1024/390 三种宽度 `.page` 与文档均零横向溢出；浏览器控制台 0 错误。
- 页面契约：`cloud` 页（健康与诊断组）纳入 54 页；`/api/cloud` 与 MCP 的 `cloud_instances`/`cloud_instance`/`cloud_metrics_catalog`/`cloud_metrics`/`cloud_metrics_batch`/`cloud_alarms` 页面归属统一为 `cloud`。`CloudMonitorView` 规格 6/6（契约/入口、页签计数、切厂商只留本家、目标连接选中、页头汇总与告警、split 双栏与左栏切换）。
- 真 MCP（standalone `/mcp`）：`initialize` 正常；`cloud_alarms`（阿里云）返回 3 条规则；`cloud_metrics_batch` 两个指标 2/2 成功；腾讯云 `cloud_alarms` 返回 5 个 CES 条件、0 活跃/历史，并按预期带 `DescribeAlarmHistories` 不可用回退 warning。MCP 工具目录截图已按 18 组 / 179 action 重拍。
- 维度裁切：`CloudMetricDimensionsTest` 6/6（节点/多维度联筛、userId、自动实例维度、未知标签保留、零匹配明示）。
- 真 Chromium 目录：阿里云目录 153（120+33 两页）、腾讯云目录 349（120+120+109 三页）；`NodeCPUUtilization` 行内维度暴露 `userId`/`nodeIP` 并给出 10 个节点值，按 `nodeIP` 建图只返回 1 条节点序列；腾讯 `ClusterForceMergeQueueHotwarmAvg` 暴露 `appid`/`hotwarm`；本地对照默认出现 5 条虚线、关闭后全部移除。
- 门禁：`check-mcp-parity`（18 组 / 179 action / 15 资源）、`check-browser-parity`（`/cloud` 已登记服务端专属且原因明确）、`check-native-controls`、`check-doc-links`、zero-skipped、UI typecheck 与全量测试。

## 边界

- 不接云厂商控制台的写操作（扩容、重启、改白名单、改告警规则等）；只读盘点 + 监控 + 告警读取。
- 不把云实例连接地址/名称泄露给无权用户：匹配只使用当前用户可见的连接；缓存只存云侧事实，`link` 每次按调用者重算。
- 云监控依赖账号权限与实例所在地域；无权限/未开通时如实显示错误，不回退成假数据。
- 腾讯云告警事件当前使用 `DescribeAlarmHistories`，该接口在本账号实测返回 INTERNAL；面板/MCP 会回退 `DescribeBasicAlarmList` 并在 `warnings` 明示，厂商恢复后自动回到主接口（无需改代码）。
- 腾讯云没有 `min` 统计类型、25 项指标没有 60s 周期；请求越界会被对齐而不是报假数据。索引/推理级指标不按 `uInstanceId` 采集，必须填写目录声明的维度组合。
- 阿里云 CMS 目录不声明统计类型；面板/MCP 以实际数据点回传的可用统计类型为准，未回传的类型不会出现在口径选择里，也不会被静默顶替。
