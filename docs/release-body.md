## ESQueryStudio 查询工作台 · 初版（滚动更新）

**为 Spring Boot 而生的 Elasticsearch 查询工作台。** 一套原生 Vue 控制台（54 页 / 11 个功能包）覆盖 **Elasticsearch 6.7 → 9.x**：请求形态、SQL 端点、模板与 mapping type 由集群版本驱动，未知版本走 6.x / 7.x+ 双兼容形态。同一套共享核心支持 **Boot 2.3–4.2 任意宿主**嵌入，并内建 **18 组 MCP / 179 个 action**（服务端 / 宿主 / 浏览器 / 本地 stdio），另有 Chrome MV3 扩展浏览器模式。

**本版 1.0.122 把独立部署形态收敛为通用宿主模式**：`esquerystudio-server` 作为独立进程运行，登录复用宿主 JWT、授权读写宿主用户/角色/菜单表；宿主密钥、授权库、连接中心同步与表名全部走 `host.*` 配置，不绑定具体宿主实现。控制集群固定、无 Setup 向导与内置登录；`apps/server` 从宿主专用适配改写为 `server/host` 参考实现（`ConsoleAuthDelegate` 与 `ClusterConnContributor` 两类 SPI），日志异常栈、README 与发布说明同步修正。云监控深度集成继续包含——扩展观测 9 个面由串行改 8 线程有界并发，E-Mon 官方 7 分组、入口默认绑定顶栏集群、叠加图 TopN 与系统索引开关、飞书/委托授权 403 修复、E-Mon 流控退避重试与稳定选中链接（`?conn=` / `?instance=`）。

**上版 1.0.119 补上阿里云 E-Mon 高级监控（引擎指标）——控制台「集群监控」大盘的真实数据源**。上一版把 appId 族指标取不到数归因为 Serverless 应用维度，这个结论不完整：复查官方 OpenAPI 目录（2017-06-13 共 214 个 API）后确认漏了 `GetEmonMonitorData`，本地 SDK 5.0.14 其实也带这个方法。现在 12 个 `aliyunes.elasticsearch.*` 指标（集群写入/查询 QPS、索引存储、Segments、集群状态、索引数/分片数、节点堆内存）已并入指标目录（153 → 165），云监控页首屏前三张图就是「E-Mon 集群状态 / 索引数 / 分片数」，各 58–60 个真实数据点。同时「扩展观测」补上折叠：标题即按钮、`aria-expanded` 同步、折叠后只留一行状态 chip，状态持久化。

**上几版（继续有效）**：1.0.107 统一在身份就绪后再拉云清单（不再闪一次 401）；1.0.106 图卡标题不再外露 `Count`/`个`/`次`；1.0.105 阿里云地域记忆 + 详情短缓存；1.0.104 目录预选口径 + 20s 时序缓存 + KPI/图表排版；1.0.103 首屏按厂商概览顺序出图、KPI 条自身取数、空图口径复核。

### 本版修复(1.0.122·宿主模式)

- **独立服务收敛为通用宿主模式（破坏性变更）**：`apps/server` 新增 `server/host` 参考实现——JWT HS256 验签、宿主用户/角色/菜单 JDBC 仓库、连接中心内部同步、连接菜单供给、`host-health`；宿主表名/黑名单前缀/同步路径全部可配置（`host.*`），不引入任何宿主实现 jar。
- **形态文档如实**：README 与发布说明从「java -jar 即用 + Setup 向导」改为「宿主模式（共享 JWT/授权库/控制集群）」，并说明需要独立 Setup 形态时改用 console 嵌入或旧版 server 产物。
- **日志栈保真**：新增宿主适配类的 warn/error 日志统一把 Throwable 作为最后一个参数，满足仓内日志契约。

### 上版修复(1.0.121·云监控)

- **扩展观测 11s → 冷 4.2s / 热 1.4s**：9 面并发 + 单面失败隔离；九面 state/total 与改造前一致，前端不再触发慢请求提示。
- **E-Mon 官方 7 分组**：目录 `group` 字段 + 带计数筛选；每组 ≥3 项实测可出图（覆盖率数据 25/12/3/5/11/9/6）。
- **默认绑定顶栏集群**：进入云监控自动选中当前目标连接对应实例；未手选时随顶栏切换。
- **选中即稳定链接**：地址随选中实例同步（已接入连接 `?conn=<connId>`、未接入 `?instance=<provider>:<instanceId>`）；首次身份落地保留深链、只有换人/登出才清 query；`?conn=` / `?instance=` 优先于目标默认落位，刷新与分享可复现同一实例。
- **飞书授权 403**：云监控读授权按 `X-Es-Target` 判定；临时委托账号实测「有目标 200 / 无目标 403」。
- **抗流控**：`Throttling.User` 自动退避重试 2 次并给可操作提示；状态/枚举指标回填官方口径备注。

### 上版修复(1.0.119·E-Mon)

- **把「为什么没有数据」查实**:阿里 52 个 appId 族指标属 Serverless 应用(官方文档三口径:应用/索引/URI),`appId` 只能来自 `es-serverless:ListApps`;实测四地域 totalCount=0。腾讯 hotwarm 族需冷热分离(`EnableHotWarmMode=false`、ColdNodeNum=0,DescribeViews 亦证无冷节点)。两家事实随目录返回,空图直接说明原因。

### 上版修复(1.0.119)

- **VIP 流量指标在生产上空图**:详情页先缓存了地域,事实查询就跳过了实例信息,`vport` 恒缺;现由事实查询自己拉 `DescribeInstances`,并在 `detail`/`listInstances` 顺手落值。实测「先 detail 再查 VipInByte」返回 59 点。
- **版本对齐 CITATION.cff**:上一版漏改,CI backend 红。

- **云监控维度自动补全**:腾讯 `appid`/`vip`/`vport` 从实例清单事实补齐,`VipInByte` 等不填任何维度即出曲线,`caliberNote` 写明补了哪些维度;显式传参优先于事实。
- **分组按可达性而非名字**:只有 `clusterId`/`uInstanceId` 声明可用的进集群/节点组;`hotwarm`/`nodeId+setid`/`datastream_name`/`appId`/`appType` 族进「应用/索引维度指标」,不再让「索引指标」整组空白。
- **多节点指标只回 2 个节点**:CMS 的 `Length` 限的是返回行数(上限 1440),9 节点实例取 24h 只回 2 个节点;现按「1440 ÷ 序列数」切窗口,24h 拿满 9 节点 × 1439 点。
- **空图说明为什么空**:按指标声明维度给出缺口清单并指明补齐入口,不再笼统写「该时间窗无数据」;目录类型徽标改中文,可自动补全的维度名后带「自动」角标。
- **KPI 迷你走势**:每张 KPI 卡按已取到的采样点画 sparkline,零额外请求;少于 3 点或全常量不画,激活卡转品牌色。
- **观测面表格不再丢字段**:索引清单列预设写的是服务端从不产出的 `docs`,又漏了 `phase`/`managed`;现与回包对齐、表头全中文、按首末列加宽自适应。
- **开屏三连 401 根治**:iframe 宿主凭证未到时先挂起业务请求,到达即放行、1.2s 兜底按内置鉴权走;身份/登录/setup 端点豁免以免死锁。

### 上版修复(1.0.113)

- **工具栏「分组」不再单独悬挂**:分组选择器缺显式布局,标签与下拉按块级流各占一行——1366 下工具栏被撑到 87px 且「分组」孤零零挂在最下方,与时间窗视觉割裂。现按 `inline-flex + nowrap + flex:0 0 auto` 收成整体,工具栏回到单行 36px。

### 上版修复(1.0.112)

- **连接管理弹窗里的云标识排版**:标识此前直接挂在连接行的 grid 顶层,被挤进下方格子、竖排成「阿/里」并裁切;现移入名称行,与顶部切换器同构(横向 18px 高、与名称同基线)。加了一条源码守卫:标识的 DOM 位置必须在 `.cm-row-main` 内。

### 上版修复(1.0.111)

- **云标识在宿主首探 401 后不再永久消失**:反向索引把失败当成"没有数据"缓存了 60s(实际是宿主 token 晚于挂载),导致带鉴权的生产环境里连接侧永远看不到云标识。现在失败不落缓存时间戳,并额外在打开切换器/连接管理时补探一次——首次 401 之后能自愈。

### 上版新增(1.0.110)

- **连接 ↔ 云实例 双向跳转**:任何列出连接的地方(顶部集群切换器、连接管理列表)都会显示云标识(阿里/腾讯),点它直接跳到 `/cloud?conn=<connId>` 看该云实例;云监控侧在目标已是该连接时给出「在实时大屏查看」,一键切目标并落到实时大屏。反向索引只取自服务端 `/cloud/instances` 的 `link`,无权限或未配置云凭据时安静隐藏,不影响连接界面。
- **图表栅格对称**:固定 4/3/2/1 列(按断点),默认 12 张图恰好 3×4;修掉宽屏下 5+5+2 那种「末行只剩两张、右侧一大块空」的残缺排布。

### 上版修复(1.0.109)

- **1.0.109 起因**：1.0.108 在 GitHub Packages 是一次中断的发布（只留了 POM），而 Packages 版本不可覆盖，`mvn deploy` 必 409。本轮把仓库 Actions 默认权限改为 `write`、发布步骤加「同版本已存在则跳过」的幂等预检，并递增到 1.0.109 完成干净上架。

- **Maven 包恢复上架**：仓库 Actions 默认权限此前是只读，把 workflow 里声明的 `packages: write` 压成了只读，发布到 GitHub Packages 恒 401；现在宿主可直接从 `https://maven.pkg.github.com/dengmeiluan/esquerystudio` 解析依赖。
- **四条宿主车道回归**：`boot23`(JDK 8)/`boot2`(17)/`boot3`(17)/`boot4`(21) 在本地与 CI 同命令复现通过(10/15/21/9)，发布说明补了 JDK 对照表。

### 上版新增（1.0.106，继续有效）

- **握手期静默**：等宿主下发 token（最多 2s）后再拉云清单；独立开页立即加载。
- **单位去噪**：`displayUnit` 过滤 `count`/`个`/`次`，保留 `Count/s`/`%`/`ms`/`MiB`。

### 上版新增（1.0.105，继续有效）

- **地域记忆**：实例 → 地域探明一次即复用，详情与指标共用同一地域，不再每台逐地域试。
- **详情短缓存**：与指标同 TTL（默认 20s），响应里拷贝挂本次调用者的 `link`；新增用例锁「A 的连接不会被 B 读到」。
- **验证**：Java 全量 2,266 例 0 失败 0 跳过；UI 全量 1,637 文件 0 失败；`CloudMonitorServiceTest` 15/15。

### 本版新增（1.0.104）

- **少一半往返**：发请求前按目录声明的「周期 → 统计类型」预选口径，命中即一次出图；不再「先取平均值、发现是快照/累计量再重取」。
- **时序短缓存**：`esquerystudio.cloud.metric-cache-ms`（缺省 20s），窗口端点对齐整分钟，同一次渲染与重试不产生新键；页面「刷新」/60s 轮询带 `fresh=true` 绕过，不会看到旧点。
- **排版**：KPI 数值 `nowrap+ellipsis`（曾把「分片数 1136」折成 `113`/`6`）、副标签过滤 `Count`/`%`、走势图卡 `height:100%`、网格刻度 `fmtTick` 保留小数（曾把 0.75/0.5/0.25 印成 1/1/0）。
- **验证**：UI 全量 1,637 文件 / 13,412 例 0 失败；`CloudMonitorServiceTest` 14/14；1600/1280/1024/768/390 五档像素量测无裁切、无横向溢出。

### 上版修复（1.0.103，继续有效）

- **首屏顺序对齐厂商概览**：腾讯集群组首选表补入 `Status` / `ShardNum` / `ShardNumLimitPercen` / `AutoSnapshotStatus` / `ClusterHttpCurrentOpen` / `ClusterSlowSearchCount1min` / `ClusterSlowIndexingCount1min` / `ClusterNumberOfPendingTasks`，默认 12 张图与厂商控制台「集群概览」同序；节点组首选 `ClusterNodeSearchSpeedSum` / `ClusterNodeIndexSpeedSum` / `ClusterNodeSingleOldGcDurationMax` / `ClusterNodeDisk*IopsRateMax`。此前字母序会把 Cluster 开头的空指标排在前面，首屏出现 4 张空图。
- **KPI 条自身取数**：切实例 / 时间窗 / 统计口径时按需预取 KPI 指标，跨分组（索引组文档数、节点组查询 QPS）也能出卡，不再等对应图表进入可见窗口；健康状态以「绿/黄/红」呈现而不是裸 0/1/2。
- **短标题补全**：`Status`→集群健康状态、`ShardNum`→集群分片数、`ShardNumLimitPercen`→集群分片使用率、`AutoSnapshotStatus`→自动快照备份状态、`JvmMemUsageAvg`→集群 JVM 内存、`DiskUsageAvg`→集群磁盘使用率。
- **空图口径复核**：阿里云「集群慢查询条数 / 慢查询耗时分布」、`ClusterRequest2xx–5xxQPS`、`ClusterEleasticSearchRequestsQPS`、`ClusterIndexWritesBlocked`，腾讯「共享存储总用量」与 3 个 hotwarm forceMerge 队列——按官方声明维度补齐（`userId`、`appid`、`hotwarm`）并拉宽到 7/14/30 天后仍无样本，与厂商控制台自身的 `No data` / 「该指标不支持1分钟粒度」一致，页面按空态如实标注。
- **验证**:Java 全量 2,264 例 0 失败 0 跳过;UI 全量 1,636 文件 / 13,405 例 0 失败 0 跳过;五条门禁 + `tsc` 全绿;QuoteHub 生产 1.0.103 逐实例实机验证——7 台(阿里 5 / 腾讯 2)全部 12 张图,KPI 条阿里 9 卡 / 腾讯 14 卡(健康状态=绿色),腾讯首屏 0 张空图且顺位为「健康状态 → 分片 → 自动快照 → CPU/JVM/磁盘 → HTTP 连接 → 慢查询/慢索引 → 待处理任务」;扩展观测面 9 个逐面状态正常、索引分页 50 → 100 / 525;7 天时间轴 11-21 → 11-28;云接口 0 个 4xx/5xx、页面 0 错误、横向溢出 0。

### 1.0.102 基线（继续有效）

- **云监控专属页**：`/cloud` 从「左栏 + 两列大卡」改为与阿里云/腾讯云控制台一致的结构 —— 顶部实例横条、官方同款 KPI 数字条、`分组` 下拉（组名带指标数）、三列自适应紧凑图表栅格、1h/3h/6h/12h/1d/3d/7d/14d 时间窗。卡头统一为「指标名（单位）+ 口径 · 周期 + 最大/均值 + 当前大数」，空图原地保留不跳动。
- **指标全量与口径对齐**：阿里云 `acs_elasticsearch` 153 项、腾讯云 `qce/ces` 349 项全量目录；目录未声明但实测可用的更大周期（900/1800/3600/21600/86400s）用于长窗单次覆盖，超过 1440 点再按「1440 ÷ 预估序列数」分段；腾讯按维度组重新分层（集群 104 / 节点 204 / 索引 36 / 其他 5）。修复腾讯时间戳秒/毫秒混用导致时间轴落在 1970。
- **实例侧扩展观测面**：阿里云 `ListInstanceIndices` / `ListShardRecoveries` / `ListInstanceHistoryEvents` / `ListSearchLog` / `ListDiagnoseReport` / `DescribeDynamicSettings` / `ListSnapshotReposByInstanceId` / E-Mon 大盘与告警；腾讯 `DescribeViews` / `DescribeIndexList` / `DescribeInstancePluginList` / `DescribeInstanceLogs` / `DescribeInstanceOperations` / `DescribeForceMergeTask` / `DescribeClusterSnapshot` / `DescribeEsInstanceEventLists` / `DescribeDiagnose`。每个面按 `data` / `empty` / `unavailable` / `unsupported` 如实标注（例如 E-Mon `1501 project id not found`、腾讯 `DiagnoseNotOpen`）。
- **列表分页**：索引 / 日志 / 事件 / 操作 / 插件 / 诊断走服务端翻页（`GET …/insights/{section}?offset&limit`）；腾讯单页硬上限 100 条按 `Offset` 翻，阿里云索引清单无总数时按「满页即还有更多」判断；响应带 `offset` / `hasMore`，页面「加载更多」持续取页。
- **MCP**：新增 `cloud_insights`（第 18 组第 7 个 action，共 179 action），支持 `section+offset+limit` 分页；`cloud_metrics` / `cloud_metrics_batch` 时间窗上限扩到 336h 并支持显式 `fromMs`/`toMs`。
- **验证**：Java 全量 2,311 例 0 失败 0 跳过；UI 全量 1,636 文件 / 13,403 例 0 失败；五条门禁（browser-parity / mcp-parity / native-controls / doc-links / zero-skipped）与 `tsc` 全绿；QuoteHub 生产逐实例实机验证（见下）。

### 1.0.99 基线（继续有效）

- **MCP 未启用状态如实显示**：`setup/status` 暴露 `mcpEnabled`；未启用时不显示「服务端在线 / 签发密钥」，也不再抢跑 `/mcp/keys`；开启但未绑定控制集群时给出可读的密钥存储提示。
- **AI 接入默认端点修正**：standalone 从服务根生成端点（`/esmcp`），不再落 `/esquerystudio/mcp`。
- **MCP 端点可配置**：默认 `/esmcp`，`esquerystudio.mcp.path` 可改；非法值启动即失败。

### 1.0.98 基线（继续有效）

- 宿主形态 MCP 与完整控制台对等（服务 token）；修复 `es_sql` 在 7.10+ 的 400；四条 Boot 车道与全自动化发布；供应链收敛（Jackson / CodeQL `security` / Scorecard）；初版规范：单一提交 / 标签 / Release。

### 全版本 × 全形态

| 形态 | 入口 | ES 6.7–9.x | Spring Boot | MCP |
|---|---|---|---|---|
| 独立服务（宿主模式） | `esquerystudio-server-1.0.122.jar` | ✅ | 2.7 | 18 组 `/esmcp` |
| 宿主嵌入 | `esquerystudio-boot-support` + 共享核心 jar | ✅ | 2.3 / 2.7 / 3.5 / 4.2 | 18 组（服务 token） |
| 完整控制台嵌入 | `esquerystudio-console` | ✅ | 2.7 | 18 组 + key 治理 |
| Chrome MV3 | `esquerystudio-chrome-1.0.122.zip` | ✅ | — | 页面内桥 |
| 本地 stdio | `esquerystudio-mcp.exe` / Node | ✅ | — | 18 组 + 资源/提示词 |

### 发行资产怎么选

| 你想要的 | 下载 |
|---|---|
| 独立进程跑控制台（宿主模式，`host.*` 配置宿主 JWT/授权库/连接同步） | `esquerystudio-server-1.0.122.jar`（`java -jar`） |
| 嵌入现有 Boot 2.3–4.2 宿主 | `esquerystudio-boot-support-1.0.122.jar` + `es-rest` / `es-engine` / `mcp-core` / `mcp-server` jar |
| 跑三个 Boot 基线演示 | `esquerystudio-console-boot2/3/4-1.0.122.jar`（默认端口 5602 / 5603 / 5604） |
| Chrome 扩展 | `esquerystudio-chrome-1.0.122.zip` |
| 离线静态演示 | `esquerystudio-static-1.0.122.zip` |
| Agent 本地接入 | `esquerystudio-mcp.exe` + `esquerystudio-mcp.json` |
| 源码 / 依赖清单 / 校验 | `*-sources.jar` / `esquerystudio-sbom.json` / `SHA256SUMS` |

### 诚实边界

- **云监控凭据只走服务端**：AK/SK 通过标准环境变量（`ALIBABA_CLOUD_ACCESS_KEY_ID` / `ALIBABA_CLOUD_ACCESS_KEY_SECRET`、`TENCENTCLOUD_SECRET_ID` / `TENCENTCLOUD_SECRET_KEY`）注入，不落仓库、不下发浏览器；未配置时页面显示明确边界，不伪造数据。
- **未开通的能力如实标注**：E-Mon 大盘/告警、腾讯智能诊断等在实例未开通时返回厂商错误码并标 `unavailable`，开通后无需改代码即可显示数据。
- 腾讯索引列表接口单页硬上限 100 条、阿里云索引清单不返回总数——分页按各厂商能力实现，`hasMore` 不猜测。
- 宿主形态默认服务 token 认证；按用户签发的 API key 与依赖 console 存储的动作由完整控制台提供，宿主对这类动作返回明确的不可用错误，不静默降级。
- **MCP 可观测性**：每次 JSON-RPC 调用（含 `tools/list`、`server/discover`、资源与提示词读取）都写一条持久化审计（`method` / `tool` / `requestId` / IP / UA / 耗时），服务端输出 `[mcp-call]` / `[mcp-denied]` 日志；`X-Request-Id` 可由客户端传入，未传时服务端生成并通过同名响应头返回，可与审计、`tasks/cancel` 关联。
- Windows 单文件 exe 未配置代码签名证书时如实标记 `unsigned`；当前未发布到 Maven Central。

### 快速链接

- 在线演示（合成数据，点开即玩）：<https://dengmeiluan.github.io/esquerystudio/demo/>
- 5 分钟接入 / 全版本 × 全形态：<https://github.com/dengmeiluan/esquerystudio#-5-分钟接入>
- MCP 快速开始与 30 秒验收：<https://github.com/dengmeiluan/esquerystudio/blob/main/docs/mcp.md#快速开始>
- 云监控接入与验证：<https://github.com/dengmeiluan/esquerystudio/blob/main/docs/cloud-monitoring.md>
- 宿主集成：<https://github.com/dengmeiluan/esquerystudio/blob/main/docs/integration/README.md>
- 文档索引：<https://github.com/dengmeiluan/esquerystudio/blob/main/docs/README.md>

> 发布线约定：「初版（滚动更新）」是唯一 Release；版本号递增，但仓库只保留一个提交、一个标签、一个 Release，资产直接覆盖更新。
