# Changelog

ESQueryStudio 采用「初版（滚动更新）」发布线：版本号可以递增，但仓库只保留一个初版提交、一个标签和一个滚动更新的 Release；每次发布直接覆盖，不追加历史版本。

## 1.0.150 — 2026-12-08

- **全站表格非表态（JSON / Tree / 卡片）与详情抽屉交互彻底统一 + 云监控叠加图越界修复（5 张产线截图逐项根治）**：
  - **云监控索引级叠加图彻底不越界**（`HistoryChart.vue` / `CloudMonitorPanel.vue`）：将 `HistoryChart` 的 `height: 100%` 从裸 `.hc` 收敛至 `.hc.hc-card`（并在 `.cm-chart > :deep(.hc)` 补 `flex: 1 1 auto`），消除 `.cm-ov-card` 内图区下方约 250px 的空白拉伸断层；`.cm-ov-card` 升级 `flex` 纵向容器并为 `.cm-ov-legend` 叠加图例 `DataGrid(mode="mini")` 加上 `body-max-height="260px" dense`，图例表严密收敛在卡片边界内，彻底消除压盖底部 `.cm-foot` 免责说明与 MCP 提示条的越界问题。
  - **Lucene 查询结果页彻底重构进单源四视图**（`LuceneQueryView.vue`）：移除冗余双层结果头 `.lc-card-hd`、重复分页器与旧三列 `LC_JSON_COLS` 专制表；将 `表格 / JSON / Tree / 卡片` 全部纳入 `<DataGrid>` 默认插槽与 `AltHitsViews` 单源渲染，修复 `.dg-fs-body-hidden` 导致 `Tree` / `卡片` 视图整片白屏塌陷的问题，并打通 `搜索结果…` 实时过滤、`[单条 | 全部]` 切换与右侧详情抽屉。
  - **全站 `DataGrid` 非表态交互闭环（数据浏览器 / ES-SQL / PIT / 沙盒 / 概览 / 云监控等全线生效）**（`DataGrid.vue` / `TableShell.vue` / `AltHitsViews.vue`）：
    - 识别并剔除纯插槽操作列（`操作` / `actions` / `ops`），JSON / Tree / 卡片与行详情抽屉彻底不再泄漏 `"操作": ""`。
    - 智能行主标识优先级扩展至 `_id` / `id` / `index` / `索引` / `name` / `名称` / `集群` / `节点` / `模板` / `用户名` / `角色` / `jobId` / `key`，`.ah-docnav` 下拉与右侧抽屉标题直显真实名称（如 `announcement_unmatched_data`、`行详情 · announcement_unmatched_data`），不再千篇一律回落「第 1 行」。
    - 派生 JSON / Tree / 卡片与 `打开文档` 全部改为消费经快筛/列筛/排序后的 `sortedRows`，在 `JSON` / `Tree` / `卡片` 下输入 `搜索结果…` 实时联动筛选结果集（0 命中给出空态与一键清筛）；并仅在表格态展示表专属控件（`视图 ⋯`、`列选`、`布局`、`X/Y 列`），非表态零死控件。
    - `AltHitsViews` 工具条统一内置 **`[单条 | 全部]`** 范围切换与一键 **`复制`** 按钮，同时移除 `.json-view :deep(.j-doc-block)` 负左边距并补齐水平内边距，根治 JSON 左侧文字裁切；`openAltDocAt` 按宿主是否监听 `@open-doc` 诚实分流，确保无 `@open-doc` 的 `rowDrawer` 宿主（ES-SQL / PIT / 沙盒 / 数据浏览器等）点「打开文档」必开右侧详情抽屉。
  - **全站文档详情交互形态统一为右侧滑出抽屉（默认「字段表」）**（`DslQueryView.vue` / `IndexHubView.vue`）：将 DSL 与索引工作区文档详情从居中 `<n-modal>` 全部统一升级为右侧 `<n-drawer>`（宽度钳制 `min(720, 94vw)`）+ `RowInspectorBody(default-mode="kv")`，彻底结束「居中弹窗 vs 右侧抽屉」「默认 Tree vs 默认字段表」的交互割裂；同步在 `demoApi.ts` 补齐 `/cluster/lucene-search` 演示通道并新增 `interactionUnification150.spec.ts` 回归锁。
  - **全量验证**：`vue-tsc` 0 错误、Java **303 报告 / 2,314 例** + UI **1,668 文件 / 13,593 例**（共 **15,907 例，0 失败 / 0 跳过**），全仓门禁全绿，并经浅色/深色双主题真机浏览器全链路 QA 验证通过。

## 1.0.149 — 2026-12-08

- **全链路表格能力统一与可视化闭环（6 项产线实报痛点一次根治）**：
  - **单引擎 `DataGrid` 全三档能力贯穿（`doc` / `matrix` / `miniDbx`）**：工具栏直出 1-click **`列筛`**（`/`）与 **`检视`**（`I`）快捷开关（含激活列数徽标 `.dg-dbx-badge`，不再深埋 `视图 ⋯` 二级菜单）；数据驱动型 `mini` 表格（开 `searchable`/`sortable`/`exportName`/`tableBar`/`rowDrawer`）自动激活 `miniDbxOn`，零成本获得 `列筛`、底部实时值检视器、`导出 ▾`、二维活动格、活动格状态栏与统一行详情抽屉，同时裸 `mini` 纯展示表保持零干扰。
  - **全站统一单源行/文档详情检视体 `RowInspectorBody.vue`**：统一 `DataGrid` 行详情抽屉、`DslQueryView` 文档弹窗、`IndexHubView` 文档弹窗（`[检视器 | 源码 Monaco]` 双态）与 `LuceneQueryView` 抽屉，全部具备 **`[字段表 | Tree | JSON]`** 三视图、字段名/值即时过滤、`隐藏空值`、13 位 Epoch 毫秒时间戳自动解码芯片、对象/数组结构徽标、`‹ 上一条 / 下一条 ›` 步进与一键复制 JSON/MD/TSV。
  - **ES-SQL 零假 `_id` 与 `AltHitsViews` 游标定位**：`derivedRowDocs` 彻底停止注入伪造的 `"_id": "1"`，文档下拉优先展示真实 `id`/`name`/`index` 列并显示 `1/N` 位置计数；非 `perDoc` 模式下切文档下拉自动滚动定位并闪烁高亮目标文档块（`.ah-doc-flash`）。
  - **查询工作台 6 通道与核心业务视图全贯通**：`DataGrid` `pagerBottomOn` 新增 `!props.hideBody` 门控彻底消除 `LuceneQueryView` 文档 JSON 模式的双分页器堆叠；Lucene 升级四视图（`表格` / `文档 JSON` / `Tree` / `卡片`）与 `pager-in-head` + `export-ndjson`；`PitScrollView` 补齐 `view-seg` / `selectable` / `export-ndjson`；`SearchSandboxView` hits 结果区新增 `[卡片 | 表格]` 切换并挂载完整 `table-bar` `DataGrid`；`BrowserView`、`OverviewView`、`SecurityView`、`DiagView`、`HealthReportView`、`SearchTemplatesView` 全员接入 `row-drawer` 与四视图。
  - **云监控与实时大屏表格及图表治理**：`CloudMonitorPanel` 扩展观测表升级完整 `DataGrid`（`table-bar` + `view-seg` + `row-drawer` + `selectable` + `StatusPill` + `TimeCell` + 原始字节数值排序 + 索引直达工作区），空图卡补齐统一标题头，底部「索引级时序」新增完整 `DataGrid`「表格」视图；`monitorSeries.fmtTick` 对计数与高量级 Y 轴刻度去小数噪声（消除 `191.4/95.7`、`9.9/4.95`、`1028.5/514.3`）；`HistoryChart` 常规口径说明改平静灰（仅真实预警/预测触阈染暖橙），flex 列布局 + 紧凑图例拉齐多图卡 X 轴基线；`LiveDashboardView` 五张明细表全部接入 DBX 导出与行详情抽屉。
  - **全量验证**：`vue-tsc` 0 错误、Java **303 报告 / 2,314 例** + UI **1,667 文件 / 13,591 例**（共 **15,905 例，0 失败 / 0 跳过**），全仓库门禁与双主题真机浏览器 QA 全绿。

## 1.0.148 — 2026-12-08

- **修复 ES 7.10 SQL 控制台数组字段报错误判为「`_sql 接口不可用`」**：
  - 后端 [EsIndexAdmin.java](modules/es-engine/src/main/java/io/github/dengmeiluan/esquerystudio/console/core/EsIndexAdmin.java) `isSqlQueryLevelFailure()` 扩展覆盖 HTTP 429 与 ES 7.x 运行时查询级 HTTP 500（典型如 ES 7.10.0 严格模式命中数组字段返回的 `HTTP 500 ql_illegal_argument_exception: Arrays (returned by [comUniCodeArray]) are not supported` 及 `verification_exception` / `parsing_exception` / `search_phase_execution_exception` / `circuit_breaking_exception` 等），`sqlQuery` / `sqlLenient` / `sqlTranslate` 统一直传错误通道，真不可用形态（403/404/405/`invalid_index_name`/`sql_disabled`/`license`）仍保留降级；浏览器直连 `browserApi.ts` 同步对齐。
  - 前端 `SqlConsoleView.vue` 的 `arrayLenientFix` 兼容 ES 7.x 的 `Arrays (returned by [xxx]) are not supported` 形态并自动提取触发字段名，在错误面板高亮 **`开启宽容模式并重试`** 主按钮并提供 **`去 Lucene 面板`** 备选通道；`doRun` / `doTranslate` 补充防御兜底，防止代理/旧服务端把查询级错误误包成 `available: false`；`esError.ts` 在 `illegal_argument_exception` 之前新增 `ql_illegal_argument_exception` 中文行动指引。
  - 顺带补齐 `InternalEsIndexRebuildController.sqlLenient` 的 `rememberSqlCursor` 归属登记（避免非 ADMIN 宽容分页 403）、`api.sqlLenient` 的 `timeoutMs: LONG_OP_MS` 对齐以及工具栏 `ES|QL 8.11+` 徽标间距。
  - 回归验证：Java **303 报告 / 2,314 用例** + UI **1,666 文件 / 13,574 用例**（共 **15,888 例，0 失败 / 0 跳过**），全仓库门禁全绿。

## 1.0.147 — 2026-12-08

- **DBX 级单源表格引擎（`DataGrid` + `gridDbxOps.ts`）**：全站唯一表格内核升级二维单元格光标（`←↑↓→` 跨列移格 / `F2` 编格 / `Ctrl+Shift+C` 复制格值 / `Esc` 清场与状态栏 `R#·C#` 坐标预览）、表头内联列筛行（支持 `>` / `>=` / `<` / `<=` / `a..b` / `!=` / `=` / `~正则` / `null` / `!null`，快捷键 `/`）、底部实时值检视器（自动解码 JSON / ISO & Epoch 时间戳 / 千分位数值，快捷键 `I`）、勾选 2 行一键双行并排 Diff 对比弹窗（CSS Grid 渲染零新增 `<table>`，支持 `仅看差异` 与 `复制 MD`）以及 `SQL IN (...)` / `ES _bulk NDJSON` 智能复制。同步补齐 `1260px` / `1020px` 容器响应断点与暗色主题「视图 ⋯」浮层全不透明化，1440px 下工具行零重叠、零透底。
- **查询工作台与索引工作区双旗舰升级**：
  - 查询工作台（`QueryHubView` + `DslQueryView` + `dslWorksheets.ts`）：新增 DBX 多草稿页签条（最多 8 个独立草稿、一键新建与克隆做 A/B 调参对比、自动沉淀各页签命中/耗时徽标）、全状态一键 JSON/JSONC 纠错（复用 `jsonc.ts repairJson`）、`Alt+1~6` 六通道快捷切换与 1440px 单行顶栏 + 一键带参跳转 MCP 工具台。
  - 索引工作区（`IndexHubView` + `MappingFieldTree` + `indexHubInsights.ts`）：文档页新增低基数离散字段一键下钻/排除分面（`Alt+点击` 排除）与行内无遮挡 Lucene 一键修复（`luceneAdvisor`）；就地查询页接入 JSON 修复与 `dslAdvisor` 性能/版本一键优化；`MappingFieldTree` 单源内置 0–100 Mapping 健康评分与告警分面（同时覆盖 Mapping 页与索引工作区）；分片页新增 `全部 / 主分片 P / 副本 R / 异常` 分面与 `≥2x` 主分片存储倾斜预警；索引抽屉新增 5 维（业务/系统/别名/空索引）实时计数快筛与批量 Refresh/Flush/导出 CSV。
- **人机统一风暴审计底座（控制台 + MCP AI + 宿主 SPI 三源合一）**：后端新增 `AuditSummaryAggregator`、`McpAuditContributor` 并增强 `HostAuditMergeStore` / `ConsoleAuthController`（聚合 KPI / 分桶时序 / `source`·`ip` 筛选 / 高危与慢操作判定）；前端抽象单源 `auditTelemetry.ts` + `AuditObservabilityBar.vue` + `AuditTraceModal.vue`（收口 `ModalShell` 实底壳），安全中心与 MCP 面板共享 6 维 KPI、12 桶时序柱图、交互式风险雷达、Top 操作人/来源 IP 热点、5 秒实时刷新、跨源链路时间线与一键导出 Markdown 法证报告。
- **ES 6.7–9.x 全生态能力矩阵 & Page ↔ MCP 18 组 / 184 动作双向互通**：后端 `EsVersionCaps` + `EsIndexAdmin` + `BootSqlController` 与前端 `version.ts` 自动探测并支持 ES|QL（8.11+ 方言切换/补全/格式化/5 套模板）、Async Search（7.7+）、kNN（8.0+）、RRF（8.8+）与 ES 9.x 语义兼容；新增单源 `mcpBridge.ts` 连通 18 个 MCP 工具组 / 184 动作与全站工作台（接入 ⌘K 命令面板及查询/大屏/云监控/索引/浏览器/迁移/治理等全线页面双向跳转）；Bulk 编辑器复用 `jsonc.repairJson` 一键修复多行 JSON/注释/尾逗号/废弃 `_type`。
- **实时大屏、云监控与全站治理体验统一**：`HistoryChart` + `useChartSync` 升级跨图同步十字线、点击锁定对比、阈值警示带、图例独奏与一键导出 CSV；修复磁盘水位浮点微噪线性外推、无拒绝卡标题、Top 索引指标映射与双轴零重叠；数据浏览器接入 `DataGrid #batch-actions` 批量运维；健康体检、插件、SLM、Watcher、Painless、搜索模板、模板与数据流、ILM、别名、快照、任务与拓扑全面接入统一 `.facet-bar` 分面与 MCP 互通；消除全站最后一处 Naive UI `@change` 弃用告警与 `CurrentIdxChip` 负边距遮挡。
- **依赖安全**：同步纳入 Dependabot PR #27（`ui/package-lock.json` 的 `minimatch` 由 `11.0.9` 升至 `11.0.10`）。
- **验证与门禁**：`vue-tsc` 0 错误、UI **1,666 文件 / 13,571 用例** + Java **299 报告 / 2,294 用例**（共 **15,865 例，0 失败 / 0 跳过**）、八大门禁与四条 Boot 宿主车道（JDK 8/17/21）全绿，五轮双主题真机浏览器走查 0 报错 0 告警。

## 1.0.146 — 2026-12-03

- **最后一套自绘设置网格并入唯一表格件**：`SettingsGrid`（MappingView / IndexHub / AnalyzeView 三宿主）此前仍是自绘行网格，现收编为**零表格标记**的 `DataGrid(mode=mini)` 适配器——行 DOM、列宽、快筛、键盘行导航、右键/菜单键入口全部归内核；本件只保留 settings 专属单元格（DotKey 断点、静态/默认徽标、分析器联动「试」与可点名字、点击复制）与行右键菜单语义。全站渲染 `<table>` 的文件仍只有 `DataGrid.vue` 一个。
- **DataGrid mini 两项内核能力（opt-in，既有宿主零漂移）**：① `rowMenu`——行可聚焦、↑↓/Home/End 行导航、右键与 ContextMenu/Shift+F10 统一 `emit('row-context-menu')`（判据/锚点仍走 `utils/menuKey` 单源）；② `bodyMaxHeight`——只给表体限高滚动，检索/分页条常驻表体之外，空串=不设上限（Mapping 高度四档语义原样保留）。设置清单因此获得内核快筛（输入即过滤 + 命中/总数），不再自绘过滤框。
- **交互语义保留**：563 的宽容器值列左对齐由容器查询继续覆盖（窄容器保持列语义右对齐）；1380 行右键四项动作（复制键值 / PUT 片段 / 键名 / 值 / term）文案与产物逐字不变，仅触发路径改为内核事件。
- **审计结论（非表格面不动）**：其余未直接引用 `DataGrid` 的视图经逐页核对均为卡片 / 树 / 双栏编辑器 / 画布等非表格呈现（MCP 控制台与云监控经共享面板使用 `DataGrid`），不存在第二套表格实现可合并。
- **门禁**：`check-table-kernel` 通过（全站仅统一件渲染表格骨架）；9 例旧源码/行为锁按「委托内核」新结构更新（行导航、菜单键、右键菜单、快筛、上限透传、Enter/Space 成对），无产品行为回退。

## 1.0.145 — 2026-12-03

- **数据浏览器表格并入统一填充契约**：`BrowserView` 结果表此前用 `max-height: calc(100vh…)` 单打独斗——行少时页脚前留白缝。现与索引工作区同一契约：宿主 `.bw-res` flex 定高 + 内核 `fill` + `max-height="100%"`；真实浏览器 1688×1100 实测滚动区 865.5px、与状态行 gap **0**。
- **查询工作台同款补齐**：结果表开 `fill` 却漏 `max-height="100%"`（420 默认上限截断滚动区 → 同款白缝），已补。
- **宿主契约门禁（防回潮）**：新增 `tableFillParity145.spec.ts`——① 任何 `fill` 表必须同带 `max-height="100%"`；② 任何非 mini 结果表必须带快筛能力（`searchable` 或宿主 `quick-filter`），数据多必须能就地定位。三例含负控。
- 说明：全站仍只有唯一表格组件 `DataGrid`（doc/matrix 共用同一模板，mini 独立小表档）；`SettingsGrid` 为键值定义列表（无表头/列语义），不属于表格组件族。

## 1.0.144 — 2026-12-03

- **修正 1.0.143 的方向（表格白缝的真正根因）**：产线截图红框圈的是**滚动区与底部状态行之间的白缝**——表体 `max-height` 默认 420px 把滚动区截住，而 `.rt-wrap-shell` 仍撑满面板，壳内余高（实测 ~95px）落在状态行上方。1.0.143 的「卡片贴合内容」把白缝移到页面背景，问题仍在。本版改为：内核恢复撑满面板（`flex:1 + 240px` 地板），索引工作区文档/查询两处结果表显式 `max-height="100%"`，滚动区吃掉壳体余高、状态行紧贴滚动区。真实浏览器 1688×856 实测：`wrap` 底 = 状态行顶（gap **0**），卡片与面板同高，页面无空白；5 行数据下方是表体底纹延续（非白块）。
- **守卫**：`ihTableFill143.spec.ts`（两表 `max-height="100%"` + 负控）；`rtFill1365` 负控补行尾归一（CRLF 下不再静默失配）。SQL「填满」档恢复高度地板（1354 口径）。

## 1.0.143 — 2026-12-03

- **表格「空画布」清零（产线截图实报「这么多页面空白」）**：此前结果表在定高面板里强制伸展（`flex:1` + 240px 地板 / fill 档拉伸），行少时表体下方画出一大片空表格画布。现改为**贴合内容、超过可用高度才收缩滚动**（`flex:0 1 auto` + `min-height:0` + `max-height:100%`，fill 语义从「强制伸展」改为「封顶可用高度」）；SQL 默认「填满」档同步从高度地板改为高度上限。真实浏览器 1688×856 文档表 5 行实测：表内空白 **202.5px → 1.5px**，状态行紧跟表体。契约锁 6 处同步（rtAutoFit562 / rtFill1365 / dqFillCollapse1439 / dqTableFill1355 / qrFill1401 / rtFix552，含负控）。
- **宿主登录死循环修复（QuoteHub 前端）**：宿主登录页对残留 token 盲信、`tokenAtMount` 即秒回控制台，过期会话形成「控制台 401 → 去宿主登录 → 秒回 → 401」死循环（实报「点击还是不行」）。现以 `optionalAuthProbe` 先验活再回跳，失败清态重载走真实登录/可信设备；已按前端-only 发布（未重启后端）。生产实测：过期伪 token 不再回跳，登录页原地清态并保留表单。

## 1.0.142 — 2026-12-03

- **路由切换焦点管理（a11y）**：键盘触发导航且焦点随旧视图卸载悬空（`activeElement` 掉回 body）时，焦点自动送回主内容容器（`#main-content`，`preventScroll`）；鼠标/触摸导航不抢焦点，焦点仍在侧栏/顶栏等持久元素时不动，query 内切换（tab/筛选）不触发。补齐「切页后键盘/读屏用户无处可去」的最后一环（skip-link 是入口侧，本条是切页侧）。
- **守卫**：`routeFocus142.spec.ts` 4 例（键盘悬空接管 / 鼠标不抢 / 持久焦点不打断 / App 接线只用 `route.path`）。

## 1.0.141 — 2026-12-03

- **「未选索引」空态出口收口（续 1.0.140）**：索引设置「请选择要热更的索引」新增「选择索引」按钮（顶栏选择器事件）；优化向导空态此前文案写「在右上角选择目标索引」但页面根本没有该入口——改为与真实动线一致的引导，并给出动态 CTA：未选索引→「选择索引」，已选→「扫描当前索引」一步回填 `target` 并显式扫描（不改本页「不跟随」的写类口径）。
- **守卫**：`emptyCta141.spec.ts`（3）；`indexOptimizerFirstCut751` 空态挂载断言按新文案/CTA 更新（含负锚：不再出现「右上角」）。

## 1.0.140 — 2026-12-03

- **公网演示站可进入（修复）**：`ui/index.html` 的宿主令牌门卫会把没有 QuoteHub 令牌的访客 `location.replace` 到私有 SSO——公开演示站（GitHub Pages「点开即玩」）因此永远进不去。演示构建（`vite.demo.config.ts`）新增构建期剥离插件，只删含 `quotehub-auth` 的那一个内联 `<script>`；服务端/宿主构建保持原样（宿主菜单 `window.name` 交接不变）。
- **无索引空态给出可点击出口**：查询工作台 DSL、Lucene、Mapping 三处「先在顶栏选择一个索引」新增「选择索引」按钮——经 `store.emit('focus-index-picker')` 直达顶栏选择器并受控展开候选（naive `focus()` 只聚焦不展开，补 `show` 受控）；索引工作区空态新增「打开索引列表」。不再只有一句提示、无路可走。
- **守卫**：`demoHostGate139.spec.ts`（3）、`pickIndexCta140.spec.ts`（3）；实机 CDP 复核：演示站 6 条路由 0 异常，CTA 点击后选择器展开（5 项）、索引抽屉打开并列出全量索引。

## 1.0.139 — 2026-12-03

- **页面滚动生命周期**：`.page` 是跨路由常驻的滚动容器，此前切页会带着上一页的滚动位置（从长页切到短页直接落在中段/底部）。新增 `composables/pageScroll.ts`：push/replace 归顶、浏览器前进/后退恢复离开位置、长页滚过 600px 出现页面级「回顶」；回顶复用表格同源 `TableBacktop` 组件与 600px 阈值，长配置/集成页不再只能手动拖回顶部。KeepAlive 的查询结果/筛选现场不受影响。
- **守卫**：`pageScroll139.spec.ts` 4 例（push 归顶 / popstate 恢复 / 回顶 smooth 归顶 / App 接线源码锚）。

## 1.0.138 — 2026-12-03

- **渲染错误边界（交互韧性）**：路由级新增 `ViewErrorBoundary`——页面组件 render/setup/生命周期抛错时不再整页空白：`role=alert` 恢复面板提供「重试渲染 / 返回概览 / 复制错误详情」，错误进通知历史、面板接管焦点、换页自动清错；重试经 key 递增真实重挂载子树。事件处理器/watcher 异常不接管（页面保留可用），仍交全局 errorHandler。同批修复三次线上白屏根因——hits 包装体 `{total,hits:[…]}` 被当数组迭代：`DataGrid`（23 处）、`AltHitsViews` 卡片、`histField` 直方图、`IndexHub` 响应入口统一走 `asList` 形状归一，并加 `dataGridHitsShape` 守卫。
- **E-Mon 三卡重试—降级**：仅 `cursor does not exist` / `InstanceNotFound` 类特征丢旧采集会话重试一次（`fresh=true` 绕过服务端指标缓存），连续两次失败才降级；AK/Signature/forbidden/参数错误不重试；降级文案按数据源命名（`E-Mon 数据源未就绪（实例 xxx 不存在 / 采集会话失效 / 监控项目不存在）`），原文只进 title/详情。
- **阿里云国际站数据面**：索引清单改国际账号 ACS3 直连（控制面在 `cn-hongkong`，逐地域探测缓存）；E-Mon `projectId = es-<国际账号 UID>` 且 `accountUid` 对国际实例绝不回落国内 UID；E-Mon/CMS 签名凭据与 host 按实例站点配对；`isIntlInstance` 冷缓存改用 `intlClusterIds` 枚举判定。
- **检索与快速定位**：实时大屏节点水位伪表格并入 `DataGrid` mini，Top 索引/告警表接内建检索与「无匹配」提示；命令面板列表超出前 14 条时如实提示「还有 N 条匹配未显示」，不再静默截断；主布局新增键盘「跳到主内容」（`.page` 设 `tabindex=-1`，跳过侧栏 60+ 可聚焦项）。
- **守卫**：`viewErrorBoundary.spec.ts`（4）、`cmdPalette.spec.ts` 截断 2 例、`cloudMonitorEmonRevive.spec.ts`（6）、`dataGridHitsShape.spec.ts`（4）、`aggBarChartShape.spec.ts`、`aggChartDownsample.spec.ts`、`liveTblSwap784.spec.ts` 检索行；`AliyunIntlAccountTest`（5）。

## 1.0.137 — 2026-12-01

- **表格统一批（全站唯一表格实现）**：`ResultTable` / `QueryResultTable` / `MiniTable` 与全部调用点一次性合并进 `DataGrid.vue`（doc 文档网格 / matrix 结果矩阵 / mini 语义小表三档），宿主只经 `#rows` 行自治槽提供行内容；工具行、列头、筛选弹层、检索、排序、分页、列宽、导出、空态/骨架、回弹、聚合行、行详情统一由同一套壳渲染。同批修复：doc 档复制行 JSON 丢失 `_id`、Enter 打开文档键链、行内双展开钮、Esc 不清行勾选、JSON 导出按列名映射、doc 数值列区间筛选缺失、视图菜单贴视口底被裁切、RT 行高档底纹行距不跟随、右键二级分组超限（拆出「改写查询…」组）、选区复制表头口径。大数据量三档均有快速定位（工具行检索 / Ctrl+F 表内查找 / 列漏斗值内搜索与分布条 / mini 检索条）。验证：UI 13489 例 0 失败 0 跳过、Java 2308 例 0 跳过、typecheck 与全部门禁绿，静态演示真浏览器截图复核。

- **登录过期后直达宿主登录**：委托部署（`builtinLogin=false`）此前登录过期后遮罩只有「重新检测」，没有任何去宿主（飞书 SSO）的出口。新增 `esquerystudio.elasticsearch.console.host-login-url`（`ES_CONSOLE_HOST_LOGIN_URL`），`setup/status` 在委托部署且配置了该值时下发；遮罩据此渲染「去宿主登录」按钮，支持 `{redirect}` 占位符（前端用当前页 URL 编码替换），未配置则不伪造按钮。
- **跨域窗口交接**：宿主工具域菜单以 `window.name = 'quotehub-auth:<JWT>'` 打开控制台（同窗口跳转，JWT 不进 URL），控制台启动即消费、清空并落内存态 `hostToken`——此前从不读取，直接打开 `es.innodealing.com` 永远没有宿主凭证。iframe 嵌入走 postMessage、独立开页走 window.name，两条通道不混用。
- **发版卫生**：修正 `extensions/chrome/manifest.json` 版本与 UI 不一致（曾停 1.0.134，致 CI `verify-extension` 与 Release tag 校验双红）。
- **守卫**：`loginOverlayHostDelegation.spec.ts` 增 hostLoginUrl 下发、`{redirect}` 替换、window.name 交接三组断言；`ConsoleSetupTokenController985Test` 锁住「宿主登录入口只在委托部署且有配置时下发」。

## 1.0.136 — 2026-12-01

- **阿里云国际站接入云监控**：新增第二个阿里云账号（`ALIYUN_INTL_ACCESS_KEY_ID/SECRET` + `ALIYUN_INTL_REGIONS`），与国内账号同属 `aliyun` provider。国际站 ES 控制面 API 未开放公网入口，实例发现改由国际 CMS `DescribeMetricLast` 的 `clusterId` 维度自动枚举，指标/目录/告警/节点详情全部走国际 CMS（`metrics.<region>.aliyuncs.com` 签名 RPC）。实测国际生产集群 `es-cn-gh64agi3l0002w6kp`：7 节点、153 项指标目录、真实 QPS 数据点、3 条告警规则。
- **实例 ↔ 连接双向映射**：国际实例域名按 `<clusterId>.elasticsearch.aliyuncs.com` 生成，与连接档案主机同形，`CloudMonitorService.match` 的端点/instanceId 规则直接命中；实例卡片显示连接名，连接侧 `cloudInstanceIdOfConn` 可反查实例。
- **修复登录遮罩不跳宿主鉴权**：`builtinLogin` 此前只在身份探测的 401/404 分支拉取，任何其它请求先触发 401 或探测撞上瞬时 5xx 时，遮罩会停在「admin / esquerystudio」本地表单上。现在 `requireLogin()` 一出现就补拉 `setup/status`，遮罩只在 `builtinLogin === true` 时渲染本地表单，`null` 显示「正在确认登录方式…」，`false` 明确指引飞书 SSO。
- **新增守卫**：`loginOverlayHostDelegation.spec.ts`、`AliyunIntlAccountTest`（5 项，含双向映射与非 JSON 语义）。

## 1.0.135 — 2026-12-01

- **MCP 面板不再把非 JSON 当成功**：生产 `es.innodealing.com` 以根路径部署时 nginx 没有 `/mcp` 路由，请求落静态页 302→HTML；此前 `res.json().catch(() => null)` 把 HTML 当空对象，自检显示「通过 · 协议 ? · 0 工具 / 0 资源 / 0 模板 / 0 提示词」、试运行显示「成功」但右栏为空。自检 `rpcServer`、试跑 `callServerTool`、凭证校验 `validateServerToken` 一律先读 text 再解析，非 JSON 显式报错并打印实际端点与 Content-Type；POST 增加 `Accept: application/json, text/event-stream` 协商。
- **新增源码守卫**：`mcpNonJsonGuard1201.spec.ts` 锁住三处解析路径与 Accept 头。
- **生产 nginx（已在线生效）**：`es.innodealing.com` 的 server 块补 `location = /mcp` 与 `location ^~ /mcp/` → `127.0.0.1:7792/quotehub/es/mcp`（`nginx -t` 通过后 reload，备份 `.bak-mcp-20261201181740`）；公网 `/mcp` 从 302→HTML 变为 401 JSON。仓库发布产物与部署无关，此项记录部署侧变更。

## 1.0.134 — 2026-12-01

- **监控历史可分页**：`/api/monitor-history` 改为 `track_total_hits` 精确总数并回 `{records,total}`；Overview「集群监控历史」接 QRT 内建分页器（100/页、页码/页大小/跳页、加载中禁用翻页），筛选变化回到第 1 页，旧页慢包不再覆盖新页。受限身份看不到全量连接时不回 `total`（避免泄露不可见连接的条数）。
- **腾讯云 UAT 探活 401 修复**：连接中心同一节点集常有多条 dataId（UAT 的 `es_innodealing_conn` 无凭据、`es_general_conn`/`es_onshore_conn` 有凭据），源内判重按 sourceId 字典序保留时可能留下无凭据那条 → 档案无密码探活恒 401。判重改为「保留条目无密码则从相交条目补全凭据（用户名/密码/authType 成套搬）」，保留条目身份不变。
- **环境别名归一**：`HostConnectionRules` 的环境规则按控制台枚举（PROD/QA/STAGING/DEV）书写，连接中心却交付原始值（prod/qa/uat）；`uat` 与 `STAGING` 不归一曾致 STAGING 规则永不命中。现统一归一（`uat`→`STAGING`）。
- **腾讯云 QA/UAT 连接恢复旧名**：`es_excel_conn@QA` → 腾讯云QA、`es_innodealing_conn@STAGING` → 腾讯云UAT，顶部切换器/角色菜单与历史菜单一致；同集群其它 dataId 不受影响。
- **浏览器模式对齐**：本地 IndexedDB 监控历史同样回 `total`；演示站数据补齐。

## 1.0.133 — 2026-12-01

- **侧栏折叠卡顿修复**：`SideNav` 不再对 `width` 做 240ms 布局动画（移除 `transition: width` 与 `will-change: width`），折叠/展开改为瞬时档位切换，避免 528 索引 Overview 主区在动画期间逐帧 reflow；本地 Chromium 基准中 layout 次数 67–114 → 1。新增源码守卫防回退。
- **实时大屏历史趋势修复**：存量监控索引的 `nodeName` / `index` 是 text+keyword 子字段，节点聚合打在 text 主字段会 400，索引聚合会返回分词碎片；查询改走 `nodeName.keyword` / `index.keyword`，两个写入器的显式 mapping 同步为 text+keyword。
- **MCP 取消竞态修复**：`McpTaskRegistry.cancel` 先捕获 `httpCancel` 再中断工作线程，避免 `execute.finally` 抢先清空导致已登记 HTTP 连接未 abort（CI `McpTaskHttpCancel1127Test` 实锤）。
- **boot-support 能力迁移**：新增 `BootMappingAutoRegistrar`（扫描 `@Document`、反射推导常用 `@Field` mapping、缺失字段安全登记、冲突转 `USE_ADHOC_REBUILD`）与 `BootAdhocRebuildService`/控制器（prepare/start/status/abort/confirm-switch/retry/jobs/throttle/events，内存作业台账；写操作受 `boot.allow-writes` 门控）。
- **集成验证**：Boot 3.5 测试覆盖实体→建索引、prepare→建新索引→reindex→确认→别名切换→COMPLETED；README/EN 的 C 节与端点表已改为宿主形态可用。
- **README 清理**：移除版本更新清单，只保留能力文档与 CHANGELOG 入口。

## 1.0.131 — 2026-12-01

- **文档与扩展产物版本统一**：MCP 工具目录截图去掉版本角标（内容仍为 18 组 / 179 action / 16 资源含 1 App）；`extensions/chrome/app` 重建为 1.0.131，与 manifest / Release zip 一致。
- **无运行时变更**：与 1.0.130 一致。

## 1.0.130 — 2026-12-01

- **前端依赖安全**：`ui/package-lock.json` 的 `cross-spawn` 7.0.6 → 7.1.2，修复 CVE-2026-137199 / GHSA-ghv9-86vm-4v8m（critical，Windows 批处理参数注入，eslint dev 链）；`npm update cross-spawn` 后实测 7.1.2，Dependabot 告警关闭。
- **无运行时变更**：与 1.0.129 行为一致。

## 1.0.129 — 2026-12-01

- **服务端 MCP 冒烟纳入 CI**：`ServerBootSmokeTest` 新增宿主 context-path 下的 `console.html`、匿名 `/mcp` 401、service token `/mcp` 200（18 组 tools）；CI backend 在 release 构建后执行 `verify-server-mcp.mjs` 与 `verify-server-mcp-cancel.mjs`（含慢 ES stub 真取消）。
- **控制台无功能变更**：与 1.0.128 一致。

## 1.0.128 — 2026-12-01

- **服务端 MCP 冒烟脚本修复**：两个 `verify-server-mcp*.mjs` 从 `/internal/es/index` 迁到 `/api`、显式清空 context-path、按根 pom 版本选 jar（字典序此前会启动 1.0.94 旧 jar）；`spring.elasticsearch.uris` → Boot 2.3 生效的 `spring.elasticsearch.rest.uris`。取消冒烟恢复 11/11：异步提交、短轮询、真 `_tasks/{id}/_cancel`、终态 cancelled/CLIENT。
- **文档与扩展产物刷新**：MCP 工具目录截图按当前控制台重拍（18 组 / 179 action / 16 资源含 1 App）；`extensions/chrome/app` 用当前 Vue 源码重建，仓库内不再保留过期的 53 页 / 旧提示词 bundle。
- **控制台无功能变更**：与 1.0.127 行为一致。

## 1.0.127 — 2026-12-01

- **依赖安全**：`apps/server` 的 `mysql-connector-j` 8.0.33 → 8.4.0，修复 CVE-2023-22102 / GHSA-m6vm-37g8-gqvh（受影响 `< 8.2.0`，高危）；server 重建通过，Dependabot 告警随默认分支关闭。

## 1.0.126 — 2026-12-01

- **boot-support 宿主认证修复**：`/api/cluster/health|indices|aliases|shards`、`/api/monitor-history`、`/api/adhoc-rebuild/jobs` 改为与 `/api/clusters` 相同地接受 `ConsoleAuthProvider` 或 `dev-bootstrap-auth`；此前只认 bootstrap，真实宿主身份下这些读面会 401。
- **回归**：Boot 3.5 host-auth 测试覆盖 monitor-history、adhoc jobs 与四个 cluster 读面，不再只测 `/api/clusters`。

## 1.0.125 — 2026-12-01

- **全仓文档校准**：README / README_EN 仓库与演示站链接、MCP App URI、页面与工具计数（54 页 / 18 组 / 179 action / 15 只读资源 + 1 App）、独立服务默认端点（7792 + `/quotehub/es`）与 stdio/CLI 示例统一。
- **`AGENT_SETUP` / `deploy_and_connect` 写实**：server 形态补充 `host.*` 共享 JWT/授权库/Redis/控制集群前置与无内置登录边界；Java / 浏览器 / 本地 Node 三端生成器与契约测试同批更新。
- **boot-support 能力边界校准**：README / README_EN 宿主端点表改为当前 `/api` 控制器映射；页面契约从旧「42 条」更新为 54 条 / 13 组；明确 `@Document` 自动登记与托管重建仅在完整控制台可用；清理模块 README / pom 的 53 页 / 17 组残留。
- **发布管线修复**：GitHub Packages 存在性探测改从临时空项目执行，避免 Maven reactor 把当前项目自身解析为「已发布」，导致 POM 假阳性并阻断首次发布（1.0.124 的误报已验证且未发布包；1.0.125 用修复后的探测成功发布）。
- **验证脚本**：`verify-server-mcp` / `verify-server-mcp-cancel` 默认路径回落 `/mcp`，工具组断言更新为 18；功能与 1.0.123 一致。

## 1.0.123 — 2026-12-01

- **独立部署统一 `/quotehub/es` 前缀**：控制台 `/console/**`、API `/api/**`、MCP `/mcp`、健康 `/health`；nginx 前缀转发 + 旧路径 rewrite 过渡。
- **全站 API 前缀 `/internal/es/index` → `/api`**：服务端、浏览器桥、本地 stdio MCP、宿主 iframe 代理与文档同步迁移。
- **监控索引映射修复**：`es_console_monitor-*` 的 `index/kind/scope` 显式 keyword，补齐 `idxRate/storeMb/docCount/latencyMs` 类型；修复 `index-series` terms 聚合因动态 text 映射报 400（生产控制集群实测恢复 200）。
- **回归测试**：监控映射契约测试，指标/快照两个写入器谁先建索引都保证字段类型一致。

## 1.0.122 — 2026-11-30

- **独立服务收敛为通用宿主模式（破坏性变更）**：`apps/server` 改为「宿主应用」形态——JWT HS256 共享验签、宿主用户/角色/菜单表 JDBC 授权、Redis 令牌黑名单、连接中心内部同步、连接菜单供给与 `host-health`；不引入任何宿主实现 jar。
- **配置去品牌化**：新增 `host.*`（jwt-secret、blacklist-prefix、sync-url/sync-token/sync-path、tables.*），环境变量统一 `HOST_*` / `ES_CONSOLE_*`；默认 context-path 留空，按前缀转发时显式设置。
- **SPI 参考实现**：`server/host` 包作为 `ConsoleAuthDelegate` 与 `ClusterConnContributor` 的参考实现；具体宿主适配留在各自私有部署仓库。
- **文档修正**：README 与发布说明不再声称「java -jar 即用 + Setup 向导」；独立服务明确为宿主模式、无内置登录。需要独立 Setup 形态请用 console 嵌入或旧版 server 产物。
- **日志栈保真**：新增宿主适配类的 warn/error 日志统一把 Throwable 作为最后一个参数，通过仓内日志契约。

## 1.0.121 — 2026-11-30

- **云监控选中即有稳定链接**（用户实报「没有稳定跳转选择的链接」）：地址随选中实例同步——已接入连接写 `?conn=<connId>`，未接入连接写 `?instance=<provider>:<instanceId>`；复制地址或刷新后落回同一实例，不再进站即被抹成 `#/cloud`。
- **首次身份落地不再清深链**：`identity-changed` 事件区分「首次认出身份」与「确实换人/登出」，只有后者清 URL query；新浏览器/清缓存打开 `?conn=`/`?dsl=` 等可分享链接不再被一进站抹掉。
- **深链优先于目标默认落位**：`?conn=` / `?instance=` 命中时优先于顶栏连接自动选中；目标跟随仍只在用户未手选时生效。

## 1.0.120 — 2026-11-30

- **扩展观测并发化**（`/insights`）：9 面串行 → 8 线程有界并发 + 单面异常隔离；E-Mon 未开通负结果缓存 10 分钟、索引清单/快照仓库 60s 复用。生产实测冷 4.2s（≤8s）、热 1.3–1.5s（<2s），九面 state/total 与改造前一致。
- **E-Mon 官方 7 分组**：目录新增 `group`（集群/索引/节点资源/节点网络/节点磁盘/节点JVM/线程池），指标目录带计数二级筛选；97 项全部落组，每组 ≥3 项可出图。
- **云监控入口默认绑定顶栏集群**：进入即按当前 `X-Es-Target` 连接选中对应云实例；顶栏切集群时仅在用户未手选时跟随。
- **叠加图增强**：TopN 6/12/20、`.` 系统索引默认隐藏可切换、20 色序列色板。
- **按目标授权修复**：云监控读端点按顶栏目标连接判定页面授权（修复飞书/委托授权用户 403）；写与非读仍按宿主裁决。
- **抗流控与可解释性**：E-Mon HTTP 400 `Throttling.User` 自动退避重试 2 次并给出可操作提示；状态/枚举类指标把官方口径回填到卡片备注（集群状态 `0=正常`）。
- **MCP**：`es_monitor_index_series` 支持可选 `provider`/`instanceId`（显式云实例优先于连接反查）。

## 1.0.119 — 2026-11-29

- **索引级 QPS / 写入 TPS 明细**（用户实报「仍然无法看起索引级别的 qps 和 tps 写入明细」）。先证伪了厂商侧三条路：CMS `IndexQueryQPS` 需 Serverless `appId`（本账号 0 个应用）；CES `IndexDocsLast` 用真实索引名请求仍 `series=1/pts=0`（1h 与 7d 一致）；E-Mon 传具体 `indexName` 通配也返回 **0 行**（实测 `{indexName:'*'}`、`{index:'*'}` 都不行）。三家都不提供 per-index 时序。
- 因此改在**连接自身**上取：`ClusterMetricsCollector` 新增 `buildIndexDocs`，用 `/_stats` 的 per-index 计数差分按索引各落一条 `scope=index` doc（qps / idxRate / latencyMs / storeMb / docCount），控制面索引排除、按存储降序保留前 300。
- 新增 `GET /monitor-metrics/index-series`（按 `index` 分组做 date_histogram，返回每索引的 qps/idxRate/latencyMs/storeMb/docCount 曲线），并补齐浏览器模式实现（`/_stats` 直连，标明「无历史库」降级）。
- 云监控页新增「索引级时序」区块：每索引一张卡（查询 QPS / 写入 TPS / 存储 / 延迟 + 迷你曲线），可折叠、可刷新，随实例与时间窗自动重拉。阿里/腾讯两侧实例走**同一条通路**（数据来自 ES 本身，与云厂商无关）。
- **扩展观测并发化**：`/insights` 9 个面由串行改 8 线程有界并发（单面异常隔离），E-Mon 未开通负结果缓存 10 分钟、索引清单/快照仓库 60s 复用。生产实测串行 6.7–7.7s → 冷 4.2s / 热 1.2s，前端不再触发慢请求提示。
- **E-Mon 官方 7 分组**：目录新增 `group` 字段（集群/索引/节点资源/节点网络/节点磁盘/节点JVM/线程池），指标目录提供带计数的二级筛选；每组实测 ≥3 个指标能出图。
- **云监控入口默认绑定顶栏集群**：进入云监控即按当前 `X-Es-Target` 连接自动选中对应云实例；顶栏切集群时仅在用户未手动改选时跟随。
- **叠加图增强**：TopN 档位 6/12/20；`.` 开头系统索引默认隐藏，可一键显示；20 色序列色板。
- **修复飞书授权用户云监控 403**：云监控读端点改为按顶栏目标连接判定页面授权（与 `/overview` 同范式），不再因授权键是连接维度而落到宿主空页集；写与非读请求仍按宿主裁决。
- `es_monitor_index_series` 增加可选 `provider` / `instanceId`：显式云实例优先于连接反查（MCP 三端声明与 docs 同步），连接档案关联过期时仍可取逐索引真值。
- **云监控可靠性**：E-Mon 遇阿里云用户级流控（HTTP 400 `Throttling.User`）自动退避重试 2 次（500ms/1000ms）并给出可操作提示，普通业务错误不重试；状态/枚举类指标把官方口径回填到卡片备注（如集群状态 `0=正常`），避免把正常值误读成故障。

## 1.0.118 — 2026-11-29

- **补上真正缺失的一层：阿里云 E-Mon 高级监控（引擎指标）**。上一版把「appId 族指标取不到数」归结为 Serverless 应用维度，这个结论不完整——用户指出阿里云不可能只开放一半监控，复查官方 API 目录后确认漏了一层：
  - 官方 OpenAPI 目录（`api.aliyun.com/meta/v1/products/elasticsearch/versions/2017-06-13/api-docs`，**214 个 API**）里有 `GetEmonMonitorData`（「查询实例的 Grafana 指标监控数据」）、`GetEmonGrafanaDashboards`、`GetEmonGrafanaAlerts`；本地 SDK 5.0.14 其实也带 `getEmonMonitorData`，**是我上一轮只 grep 了 `emon` 前缀的方法名就下了结论**。
  - 官方文档《基础指标》给出真实指标名：`aliyunes.elasticsearch.index.summary.total.indexing.index_total_qps`（集群写入 QPS）、`...search.query_total_qps`（查询 QPS）、`index.store.size.bytes`（索引存储）、`index.segments.count`、`cluster.stats.*`、`node.stats.jvm.mem.heap_used_percent` 等；并注明「仅引擎增强版实例支持 index 写入/查询 QPS 类指标」。
  - 两个坑（真凭据实测）：`ProjectId` 必须是 **`es-<账号UID>`**（传实例 ID 得 `project id not found`）；`tags` 传**空对象**才返回全部序列，传具体 key 且值不匹配会返回 0 行（会被误读成「无数据」）。
  - 签名：ACS3-HMAC-SHA256，**结果是 hex（base64 会被拒）**，canonical request 五段式；SDK 的 `body` 字段会被当 query 发导致 `Required request body is missing`，故改用签名直连。
  - 实测汇总（实例 `es-cn-cfn402duf0003fmmv`，1h/60s）：写入 QPS 296–499、查询 QPS 347–356、索引数 314–552、分片 2360、索引存储 975 GB–1.08 TB、Segments 8468–12214、节点堆内存使用率 900%（三节点合计口径），各 58–60 点。
- **产品化**：12 个 E-Mon 指标以 `emon:` 前缀并入指标目录（目录 153 → 165），按 index/node/cluster 归组，前端短名 `E-Mon · xxx`；云监控页首屏前三张图即「E-Mon 集群状态 / 索引数 / 分片数」。
- **扩展观测可折叠**（用户实报「这个都无法折叠」）：标题改为 `<button>` 触发器，`aria-expanded` 同步，折叠后只留一行状态 chip（索引清单/分片恢复/运维事件/日志），状态持久化 `cloud.insights.open`。生产实测：点击后 `aria-expanded=true→false`、表格移除、4 个 chip 出现。

## 1.0.117 — 2026-11-29

- **按官方 SDK 把「为什么没有数据」查实并落到产品里**：此前只用「试一下有没有点」来判断可达性，结论不可辩论。本轮逐个 API 核实：
  - **阿里 `appId` 族属 Serverless 应用**：官方文档明确「检索增强型应用（8.17 版）的监控指标分为应用维度、索引维度和 URL 维度」；`appId` 的唯一官方来源是 `es-serverless:ListApps`（`GET /openapi/es-serverless/instances`，ROA）。已接入该调用（签名第 5 段须用 ISO8601 `x-acs-date`，服务端回显过该要求），实测 cn-shanghai / cn-hangzhou / cn-beijing / cn-shenzhen **全部 totalCount=0**——账号里没有 Serverless 应用，所以这 52 个指标没有维度值。
  - **腾讯 `hotwarm` 族需冷热分离部署**：`InstanceInfo` 直接给出 `EnableHotWarmMode=false`、`ColdNodeNum=0`、`FrozenNodeNum=0`，`DescribeViews` 交叉印证 `NodeNum=TotalNodeNum=3` 无冷节点；`nodeId+setid` 的 `setid` 在 `InstanceInfo`/`NodeInfo` 中都不存在。
  - **腾讯索引族**：`DescribeIndexList(IndexType=normal)` 能枚举真实索引名（该账号 527 个），但 CES 侧 `IndexDocsLast` 等用真实索引名请求仍 `series=1/pts=0`（1h 与 7d 一致）——服务端接受维度但无样本，属厂商未上报。
- **新增 `capabilityFacts`**：两家 provider 把上述官方事实（`serverlessApps` / `enableHotWarmMode` / `coldNodeNum` …）随指标目录一起返回；面板据此回答空图原因（如「该实例未开启冷热分离（EnableHotWarmMode=false、冷节点 0 个）」），不再让用户猜或白填维度。
- 新增守卫：`CloudMetricPointBudgetTest` 4/4（含 ROA 取证路径、冷热分离字段来源）；`cloudMonitorPanel1127` 30/30（含 hotwarm 事实归因）。

## 1.0.116 — 2026-11-29

- **VIP 流量指标在生产上空图（时序缺陷）**：详情页先调 `detail()` 把 region 写进 `regionCache`，之后 `factsOf()` 调 `resolveRegion()` 直接命中缓存返回、永远不查 `InstanceInfo`，于是 `instanceFacts` 恒空——「VIP 入/出流量」在生产上一直显示「需要维度 vport」。单测首次调用就能拿到事实所以测不出来，只有部署后才暴露。现 `factsOf` 自行发起 `DescribeInstances`，`detail()`/`listInstances()` 也顺手落事实，空结果一并缓存避免重复打 API；实测「先 detail 再查 VipInByte」返回 59 点且注明补了 `AppId、vip、vport`。
- 版本对齐 `CITATION.cff`（上一版漏改导致 CI backend 红）。

## 1.0.115 — 2026-11-29

- **云监控可查看面翻倍（维度自动补全 + 可达性分组）**：此前只注入实例维（阿里 `clusterId`、腾讯 `uInstanceId`），凡带 `appid`/`vip` 组的指标一律停在「需补充维度」；而分组又按指标名字面语义把 `Index*` 塞进「索引指标」，产线上该组 10 张图全空。现在：
  - 腾讯按实例事实自动补 `appid`/`vip`/`vport`（来自 `InstanceInfo.AppId`、`EsVip`、域名端口），`VipInByte` 等不填任何维度即出曲线，`caliberNote` 写明补了哪些维度；显式传参优先。
  - 两家都按「实例信息能否自己补全维度」重新归组：可达的进集群/节点，`hotwarm`/`nodeId+setid`/`datastream_name`/`appId`/`appType` 族进「应用/索引维度指标」，不再污染「索引指标」。
  - 实测：阿里 153 项中 **65 项有数据**、腾讯 349 项中 **142 项有数据**；首选表阿里 51/52、腾讯 47/47 出数（唯一空的阿里慢查询指标在厂商控制台同为空白）。
- **多节点指标只回 2 个节点（严重可用性缺陷）**：CMS 的 `Length` 限的是返回**行数**（上限 1440）而非时间点数——9 节点实例取 24h/60s 时 `Length=1440` 只回 2 个节点，其余 7 个被静默截掉；1h 窗口给 `Length=200` 只回 4 个。现在按「1440 ÷ 预估序列数」切窗口，实测 1h → 9 节点 × 59 点、24h → 9 节点 × 1439 点（10 段）、7d → 9 节点 × 672 点（5 段）。
- **空图说明为什么空**：按指标声明的维度给出缺口清单（「需要 appId、indexName——厂商仅在账号侧提供，可在维度编辑器补齐后查询」），不再笼统写「该时间窗无数据」；目录行类型徽标改中文，可自动补全的维度名后带「自动」角标。
- **KPI 卡内嵌迷你走势**：每张 KPI 卡按该指标已取到的采样点画 sparkline，零额外请求；少于 3 点或全常量不画，激活卡转品牌色。
- **观测面表格不再丢字段**：索引清单列预设写的是服务端从不产出的 `docs`，又漏了 `phase`/`managed`，等于把云侧已返回的字段静默丢弃、表头还只剩英文键。现在列键与厂商回包对齐、表头全中文，7 列按首末列加宽自适应。
- **开屏三连 401 根治**：iframe 嵌入时宿主凭证到达前，`/clusters`、`/cluster/aliases`、`/cloud/instances` 会裸发吃 401（既刷控制台错误又白烧 RTT）。新增握手门：凭证未到先挂起、到达即放行、1.2s 兜底按内置鉴权走；身份/登录/setup 端点豁免，避免死锁。
- **验证**：`CloudMetricKindTest` 按新口径重写；`cloudMonitorPanel1127` 28/28（新增 KPI 走势、维度缺口归因、分组可达性三组断言）；`hostHandshakeGate1129` 7/7（未到凭证不发、兜底放行、豁免直通、三连全覆盖、门后不再等待）。

## 1.0.114 — 2026-11-29

- **CodeQL 编译步骤退避重试**:冷缓存首次解析 parent POM 时,公共 Maven Central 偶发 `429 Too Many Requests`,让 CodeQL 判定失败(与代码无关)。`Compile Java` 改为最多 3 次、每次间隔 20s 的重试,并把每次失败写进 job summary;三次仍失败才判红。

## 1.0.113 — 2026-11-29

- **修工具栏「分组」悬挂**:`cm-group-pick` 没有布局规则,标签与下拉按块级流拆行;1366 下工具栏高 87px、「分组」单独占一行。补 `inline-flex / nowrap / flex:0 0 auto` 与固定下拉宽度后回到单行 36px,并加源码守卫断言这三条属性。

## 1.0.112 — 2026-11-29

- **连接管理弹窗的云标识排版**:标识原挂在连接行 grid 顶层,被挤成竖排「阿/里」并被裁切(切换器里是正常的)。移入 `.cm-row-main` 与名称同行,高度 18px 同基线;新增守卫断言其 DOM 必须在名称行内。

## 1.0.111 — 2026-11-29

- **修「连接侧看不到云标识」**:`ensureCloudLinks` 把失败当成空结果缓存 60s——宿主 iframe 的 token 晚于挂载,首次请求 401 就被记成「没有映射」,生产上连接侧永远不出现标识(本地 stub 无鉴权所以测不出来)。现在失败不写缓存时间戳(下次可重试),并在打开集群切换器/连接管理时补探一次。

## 1.0.110 — 2026-11-29

- **连接 ↔ 云实例 双向跳转**:新增反向索引 `composables/cloudLinks.ts`(只取自 `/cloud/instances` 的 `link`,60s 复用,无权限/未配置时静默留空)。集群切换器与连接管理列表都为已匹配连接渲染云标识(阿里/腾讯),点它跳 `/cloud?conn=<connId>` 看该云实例;云监控侧在目标已是该连接时给出「在实时大屏查看」,切目标并落到实时大屏——两侧共用同一份 `link` 事实,标识/跳转不再单向。
- **修掉 `active-target` 从未接线**:面板的「已切到该连接」状态此前拿不到 props(page 模式未绑定),导致「切到此连接」点完没有任何反馈;现由云监控页绑定 `app.target`,按钮即时切换为「在实时大屏查看」、实例横条同步显示 active。
- **图表栅格对称**:`repeat(auto-fit, minmax(300px,1fr))` 在 1920 下排成 5+5+2,末行只剩两张、右侧一大块空档。改为固定 4/3/2/1 列(1280/960/620 断点),默认 12 张图恰好 3×4,任何档位都不留残缺末行。
- **验证**:`cloudTwoWayLink110` 7/7(反向索引命中/缺失/失败静默、连接侧标识与跳转、云侧出口);`cloudMonitorLayout103` 8/8(新增固定列数反控);`cloudMonitorPanel1127` 25/25(新增出口按钮 emit 断言);本地 1920 实测 4×393 三行等宽、标识点击落到 `#/cloud?conn=cc-1`、「切到此连接」→「在实时大屏查看」。

## 1.0.109 — 2026-11-29

- **修复「重跑必红」:GitHub Packages 版本不可覆盖**。1.0.108 第一次发布时在 Packages 只留下了 POM(中断),而同一版本不允许覆盖,`mvn deploy` 从此恒 `409 Conflict`;`GITHUB_TOKEN` 也无权删包。现发布步骤增加**幂等预检**:目标 POM 已存在(HEAD 200)即跳过,想重新发版请递增版本(滚动发布本来如此)。
- **仓库 Actions 默认权限改为 `write`**:此前为 `read`,把 workflow 里声明的 `packages: write` 上限压成只读,是「包发不出去」的第一层原因(本地 PAT 同样缺 `write:packages`,复现出的 401 与 CI 的 409 是两层问题)。
- **本地补齐 JDK 8/17/21**:`boot23`/`boot2`/`boot3`/`boot4` 四条宿主车道现在都能按 CI 同命令在本地复现(10/15/21/9 全绿);`docs/releasing.md` 增加 JDK 对照表,避免再出现「本地绿、CI 红」。
- **验证**:四车道本地全绿;`check-release-body` / `check-doc-links` / `check-mcp-parity` / `check-browser-parity` / `check-native-controls` 全绿。

## 1.0.108 — 2026-11-28

- **切回实例零加载**:此前每切一台都会清空详情/目录/图表/告警/观测面并全量重拉(实测切回仍发 25–39 个请求)。现在按实例保留观测现场(详情/目录/已出的图/告警/观测面/图表分页上限,最近 8 台),切回时**同步复用现场立即出图**,再静默刷新一轮;静默刷新走 `fresh=false` 让服务端 20s 短缓存接住,不重复打云 API。点「刷新」才 `fresh=true` 强制回源,并把新现场写回快照,不会切回又看到刷新前的旧值。
- **验证**:新增切回复用用例(切回时图已在场、目录 0 次重拉、静默刷新的指标请求不带 `fresh`);`cloudMonitorPanel1127` 24/24。
- **本地 MCP 门禁同步到 18 组 / 14 资源**:`scripts/verify-local-mcp.mjs` 的工具数(17→18)与资源清单(补 `esquerystudio://cloud/instances`)断言此前未随云监控组更新;该脚本是 `docs` CI job 的一步,会让整个 docs job 失败。
- **Package 发布权限打通 + 本地四车道可复现**:仓库 Actions 默认权限原为 `read`,把 job 里声明的 `packages: write` 上限压成只读,导致 `Publish Maven packages to GitHub Packages` 恒 401;已把仓库设置改为 `write`,该步骤恢复**严格**失败(不再静默吞掉)。同时补齐本地 JDK 8/17/21,四条宿主车道(`boot23`/`boot2`/`boot3`/`boot4`)现在都能在本地按 CI 同命令复现(10/15/21/9 全绿),`docs/releasing.md` 增加对照表。
- **Release 显式落定非草稿**:发布步骤补 `--draft=false`(创建分支同样补一次)。此前 gh 在某些事件组合下留下 draft,草稿对访客不可见;并新增「正文首段必须是当前版本」的自检脚本与本轮正文重写(1.0.103 曾被堆成首段)。
- **Release 链路不再被 Packages 阻断**:`release.yml` 的「Publish Maven packages to GitHub Packages」改为尽力而为——仓库未授予 `write:packages` 时 Maven 收到 401,原先会中断整条 release job,导致后续校验与清理全部 skipped;现在只告警,Release 资产与 `docs/release-body.md` 正文照常发布。
- **Release 正文指纹补回**:`docs/release-body.md` 的「诚实边界」补上 MCP `X-Request-Id` 说明——`release.yml` 用该串校验「Release 正文确实取自 docs/release-body.md」;重写正文时曾一并删掉,导致 release job 在元数据校验步骤失败(构建与产物本身正常)。
- **宿主基线测试同步到 18 组 / 54 页**:`Boot23/Boot2/Boot3/Boot4McpHostTest` 的 MCP 工具数断言 17→18(方法名 `SeventeenGroupSurface`→`EighteenGroupSurface`),`Boot3HealthSmokeTest` 页面契约 53→54;`McpServerCore` 两处用户可见文案「17 组」→「18 组」;`docs/boot3-migration.md` / `docs/integration/README.md` 同步。此前本地只在 JDK 17/21 下跑,而 Boot 2.3 lane 用 JDK 8、Boot 3 lane 用 JDK 17,CI 才暴露这两处漂移。

## 1.0.107 — 2026-11-28

- **云监控所有入口统一等身份**:「等宿主下发 token 再拉云清单」下沉到 store 的 `loadInventory`(视图与面板共用),此前 `CloudMonitorView` 绕过了面板的等待,仍会先发一次 401;现在 iframe 握手期一律静默,独立开页零等待。
- **验证**:UI 全量 1,637 文件 0 失败;定向 36/36。

## 1.0.106 — 2026-11-28

- **宿主握手期不再闪 401**:iframe 内等待宿主 `esquerystudio-host-token` 期间不再抢先拉云清单(此前会先 401 再重试,页面闪一次「加载失败」);独立开页无握手,立即加载。
- **图卡标题去噪**:`Count` / `个` / `次` 这类默认单位不再贴在卡头(`Count/s`、`%`、`ms`、`MiB` 等有量纲单位保留)。
- **验证**:UI 定向 30/30 + 门禁;生产 1.0.105 实测详情冷查 1.7–2.8s、命中 47ms。

## 1.0.105 — 2026-11-28

- **详情提速(最大瓶颈)**:生产实测单台云实例详情 3.7–9.9s(老式域名不含地域段,逐地域 describe + health 探测 + 详情内又重探一次)。现在阿里云按实例记住地域(探明一次即复用),详情内的地域判定直接命中记忆;服务端对实例详情加同 TTL 短缓存(默认 20s),切回同一台不再重付。
- **权限不因缓存让步**:详情缓存只存厂商事实,响应里用拷贝挂本次调用者的 `link`——新增 `detailCacheReusesFactsButNeverLeaksAnotherCallersLink` 用例:A 的连接不会被 B 读到,先前的响应对象也不会被后续调用改写。
- **KPI 预取限流**:KPI 与首屏图表共用并发预算,预取按 4 路推进(此前一次放 14 个请求会把图表挤到后面)。
- **验证**:Java 全量 2,266 例 0 失败 0 跳过;UI 全量 1,637 文件 0 失败;`CloudMonitorServiceTest` 15/15。

## 1.0.104 — 2026-11-28

- **一次请求出图**:发请求前按目录声明的「周期 → 统计类型」预选口径(`preselectStat`),不再「先取平均值、发现是快照/累计量再重取」;生产实测每台切换的指标请求数由 2×图表数收敛到 1×。
- **时序短缓存**:新增 `esquerystudio.cloud.metric-cache-ms`(缺省 20s),同实例/指标/周期/统计/维度/时间窗复用;窗口端点对齐整分钟,同一次渲染与重试不产生新键;页面「刷新」与 60s 轮询带 `fresh=true` 强制回源,不会看到旧点。
- **排版收口**:KPI 数值 `nowrap + ellipsis`(此前「分片数 1136」被折成 `113`/`6`、「CPU 0.7%」折成 `0.`/`7%`)、副标签过滤 `Count`/`%` 等无信息量单位、KPI 条按 7/6/5/4/3/2/1 显式分栏、走势图卡 `height:100%` 等高;网格刻度改走 `fmtTick` 保留小数(此前 0.75/0.5/0.25 被印成 1/1/0),实时大屏 `fmtUnit` 的既有整数契约不变。
- **像素验收**:1600/1280/1024/768/390 五档真浏览器量测,KPI 列数 7/5/4/3/1、无裁切、`scrollWidth-clientWidth=0`,走势图卡 12 张全渲染;新增 `cloudMonitorLayout103.spec.ts` 锁上述五条。
- **验证**:UI 全量 1,637 文件 / 13,412 例 0 失败 0 跳过;`CloudMonitorServiceTest` 14/14(新增缓存键隔离、TTL 复用、`fresh` 绕过);五条门禁 + `tsc` 全绿。

## 1.0.103 — 2026-11-28

- **云监控首屏与厂商概览同序(腾讯)**:集群组首选表补入 `Status` / `ShardNum` / `ShardNumLimitPercen` / `AutoSnapshotStatus` / `ClusterHttpCurrentOpen` / `ClusterSlowSearchCount1min` / `ClusterSlowIndexingCount1min` / `ClusterNumberOfPendingTasks`,默认 12 张图与腾讯控制台「集群概览」一致(健康状态 → 分片 → 自动快照 → CPU/JVM/磁盘 → HTTP 连接/慢查询/待处理任务 → 负载/分片使用率);节点组首选查询/写入速率与 GC/IOPS 峰值。此前字母序把 `ClusterCosBucketStorageSize`、`ClusterForceMergeQueueHotwarm*` 等无样本指标排在首屏,一进来就是 4 张空图。
- **KPI 条自身取数**:切实例 / 时间窗 / 统计口径后按需预取 KPI 指标(已加载或加载中跳过),跨分组(索引组文档数、节点组查询 QPS)也能出卡,不再依赖「那张图恰好翻到可见窗口」;健康状态按控制台语义显示绿/黄/红并着色,不再裸展示 0/1/2。
- **短标题补全**:`Status`→集群健康状态、`ShardNum`→集群分片数、`ShardNumLimitPercen`→集群分片使用率、`AutoSnapshotStatus`→自动快照备份状态、`JvmMemUsageAvg`→集群 JVM 内存、`DiskUsageAvg`→集群磁盘使用率。
- **空图口径复核(不伪造 0)**:阿里云「集群慢查询条数 / 慢查询耗时分布」「ClusterRequest2xx–5xxQPS」「ClusterEleasticSearchRequestsQPS」「ClusterIndexWritesBlocked」,腾讯「共享存储总用量」与 3 个 hotwarm forceMerge 队列——按官方声明维度补齐(`userId`、`appid`、`hotwarm=hot/warm/all`)并放宽到 7/14/30 天后仍无样本,与厂商控制台自身的 `No data` / 「该指标不支持1分钟粒度」一致;页面保留空态并标注口径。
- **文档口径**:README / README_EN 中的 MCP 组数同步为 18 组 / 178 actions;云监控文档补首屏顺序、KPI 取数与无样本指标结论。

- **云监控全量接入（阿里云 / 腾讯云）并完成 QuoteHub 生产实机验证**：专属 `/cloud` 页按原厂商控制台结构重做——顶部实例横条、官方 KPI 数字条、`分组` 下拉、三列自适应图表栅格、1h/3h/6h/12h/1d/3d/7d/14d 时间窗；阿里云 `acs_elasticsearch` 153 项与腾讯云 `qce/ces` 349 项全量目录落图，目录未声明但实测可用的大周期（900/1800/3600/21600/86400s）用于长窗单次覆盖，超 1440 点再按「1440 ÷ 预估序列数」分段；修复腾讯时间戳秒/毫秒混用导致时间轴落在 1970。腾讯维度组重新分层（集群 104 / 节点 204 / 索引 36 / 其他 5）。
- **实例侧扩展观测面**：阿里云索引清单 / 分片恢复 / 运维事件 / 运行日志 / 诊断报告 / 动态配置 / 快照仓库 / E-Mon 大盘与告警；腾讯集群与节点视图 / 索引 / 插件 / 运行日志 / 操作记录 / ForceMerge / 快照 / 运维事件 / 智能诊断。每个面按 `data` / `empty` / `unavailable` / `unsupported` 如实标注（E-Mon `1501`、腾讯 `DiagnoseNotOpen` 原样透出）。
- **列表分页**：新增 `GET …/insights/{section}?offset&limit`，腾讯单页硬上限 100 条按 `Offset` 翻、阿里云索引无总数按满页判断；响应带 `offset`/`hasMore`（`isHasMore` 才被 Jackson 输出，前端据此持续取页）。
- **MCP**：`cloud_insights` 支持 `section+offset+limit`；`cloud_metrics` / `cloud_metrics_batch` 时间窗上限扩到 336h 并支持显式 `fromMs`/`toMs`；工具面 178 actions。
- **验证**：Java 全量 2,311 例 0 失败 0 跳过；UI 全量 1,636 文件 / 13,403 例 0 失败；五条门禁 + `tsc` 全绿；standalone 与 QuoteHub 生产均以真实凭据逐实例验证（指标出图、告警、扩展观测、分页翻页、8 档时间窗）。
- **修复**：状态枚举大写序列化导致「0 个面有数据」；`hasMore()` 非 bean getter 导致前端永不翻页；腾讯 `DescribeIndexList` 单页 100 条被误认为全量。

## 1.0.99 — 2026-11-27

- **云监控全量走势图与官方控制台同构**：云监控页不再是「左侧实例栏 + 两列大卡」，改为与阿里云/腾讯云控制台一致的形态：顶部实例横条、官方同款 KPI 数字条（点卡跳到对应图表）、「分组」下拉（组名带指标数）、3 列自适应紧凑图表栅格；卡头统一为「指标名（单位）」+「口径 · 周期」+「最大/均值 + 当前大数」，空图原地保留（顺序固定不跳动）。阿里云「概览」26 张（集群 12 + 节点 14）按控制台原顺序写入首选表，短标题改用控制台中文名；腾讯云 349 项按维度组重新分层（集群 104 / 节点 204 / 索引 36 / 其他 5，原 249 项「其他」里实例级与 hotwarm/nodeId 指标归回语义组）。修两处真实缺陷：腾讯 `GetMonitorData` 回传秒级时间戳被前端按毫秒解读（时间轴落在 1970），现服务端统一归一到毫秒；`describeMetricList` 单次 1440 点上限导致长窗口只覆盖前 120 小时（节点多序列时只到 3 小时），现按「1440 ÷ 预估序列数」分段拉取，并放开 CMS 未声明但实测可用的更大周期（900/1800/3600/21600/86400s）——7 天窗 900s、672 点覆盖 167.8h，14 天窗 1344 点覆盖 335.8h。实测证据：概览 26 项 25 项有数据、并发拉取 1.09s（p95 239ms）、最新点距今 26–86s、4 分钟轮询每轮都有新采样桶；唯一空图 `ClusterSlowSearchingCount` 在控制台同为空白。
- **云 ES 资产与云监控接入（阿里云 / 腾讯云）**：云监控工作台（当时嵌在实时大屏，现已升级为专属页，见下条），用官方 SDK（`alibabacloud-elasticsearch20170613`、`alibabacloud-cms20190101`、`tencentcloud-sdk-java-es`、`tencentcloud-sdk-java-monitor`）跨地域、跨页拉全云实例，按「端点域名/VIP → 实例 ID → 名称」匹配当前用户可见的集群连接；点击即切连接，节点可按云侧节点名定位/过滤本地节点视图，观测仍由连接采集负责。匹配后直接展示两家云监控的原生指标目录与任意指标时序：阿里云 `acs_elasticsearch` 153 项（节点指标 `nodeIP` 标签即节点名）、腾讯云 `qce/ces` 349 项，支持按厂商支持的统计口径与采样周期、30m–24h、节点筛选、附加维度 JSON；图卡可展开为带遮罩的全屏视图（Esc / 点遮罩还原），展开态绘图域随视口填满；浏览器/演示站如实显示服务端专属边界。新增第 18 组 `cloud` MCP（`cloud_instances` / `cloud_instance` / `cloud_metrics_catalog` / `cloud_metrics` / `cloud_metrics_batch` / `cloud_alarms`）与 `esquerystudio://cloud/instances` 资源；API key 只有在实例匹配到自己可读连接时才可读云监控。凭据只走服务端属性/环境变量，响应不含 AK/SK；缓存只存云侧事实，连接匹配按调用者逐次重算。配置、权限与验证见 [云监控接入](docs/cloud-monitoring.md)。
- **云监控升级为专属页面**：新增健康与诊断组 `云监控` 页（`/cloud`，页面契约 54 页），把云实例盘点、连接匹配、原生指标目录/时序与云告警收进独立工作台；实时大屏只留一条入口卡（携带当前连接跳转），不再内嵌图表。厂商页签（全部/阿里云/腾讯云 + 实例计数）只换展示面，切厂商自动落到本家首个实例、详情不残留上一家；深链 `?conn=` 只决定先看哪个云实例、不改全局观测目标（避免其它页面数据面换端点）。`/internal/es/index/cloud` 与 6 个 `cloud_*` MCP 工具的页面归属统一到 `cloud` 页；页面按正式工作台绘制：KPI 总览四卡 + 左实例导航栏（已匹配连接排前、限高内滚）+ 右观测工作区（≤1100px 堆叠），选实例即切换右区；大屏原有的节点聚焦/过滤联动随之退役。`CloudMonitorView` 规格 6/6、`cloudMonitorPanel1127` 13/13。
- **云监控口径对齐与告警接入**：指标目录逐项暴露 `periodOptions`/`stats`/`dimensionGroups`；请求周期/统计类型越界时由服务端按厂商声明自动对齐并在 `caliberNote` 明示（腾讯云实测 avg 161 / max 157 / last 63 / sum 13、无 min；349 项全部含 300/3600/86400s，324 项含 60s；阿里云按实际数据点回传校准，`ClusterQueryQPS` 只有均值时不再把均值冒充峰值）。不按实例维度采集的索引/推理指标不再自动注入 `uInstanceId`，缺维度时明确提示而不是空图。新增云告警面：阿里云 `DescribeMetricRuleList` + 资源级 `DescribeAlertingMetricRuleResources` + `DescribeAlertLogList`（规则 3 条实测、warn≥90/info≥85）；腾讯云 `DescribeAlarmPolicies`（`CES` 命名空间，默认策略 5 个条件）+ `DescribeAlarmHistories`，历史接口 INTERNAL 时回退 `DescribeBasicAlarmList` 并在 `warnings` 明示。面板新增云告警条（活跃/规则/24h/7d/历史展开/云控制台出口）、采样周期选择、卡头「统计口径 · 周期」对齐标注，告警事件按指标叠加到走势图事件条。修复 ADMIN 云实例匹配恒为 0：可见性快照对 ADMIN 返回空行，控制器未回读连接目录；已加回归测试。
- **云监控全量指标与全量维度**：目录浏览器改分页浏览全量（阿里云 153 / 腾讯云 349，不再 80 条截断）；指标有维度时进入行内维度编辑器，所有维度可取已观测值或手输，同一指标的不同维度并存为独立图表；任意标签（`index_name`/`device`/`appid`/`nodeIP` 等）都进入图例命名，不再退化成「序列 N」。服务端 `CloudMetricDimensions` 按请求维度精确裁切结果（节点/多维度联筛、userId），厂商返回全量时也不会串维；腾讯云 `appid` 维度由实例元数据自动补全，其余值可手输或按指标探测。MCP `cloud_metrics_catalog` 默认返回 500（一整份目录），新增 `offset` 分页并提供 `filtered`/`nextOffset`。
- **本地/云双源对照**：匹配连接后，云指标图默认叠加同窗本地采集虚线（`/monitor-metrics` 历史；节点指标选中节点按节点、未选时用集群均值），图例/tooltip 双读数；卡头最大/均值只统计云侧实线；本地无采样或权限失败明示。`cloudMonitorPanel1127.spec.ts` 扩到 10/10。
- **MCP 未启用状态如实显示**：`setup/status` 新增 `mcpEnabled`（旧构造器默认 true，兼容旧后端与单测）。独立服务端默认未开 MCP 时，面板显示「MCP 未启用」、隐藏签发入口，并在状态返回前不发 key/audit 请求（此前会抢跑两次 `/mcp/keys` 得到 404）；开启但未绑定控制集群时，`/mcp/keys` 500 改为可读提示「MCP 密钥存储不可用…」。新增 `ConsoleSetupStatusMask999Test` 断言与 `mcpEnabledState` 行为锁。
- **AI 一键搭建默认端点修正**：standalone 控制台挂在 `/esquerystudio/` 静态目录，`aiSetupDefaultEndpoint` 之前取到 `/esquerystudio`，提示词会生成 `/esquerystudio/mcp`。现在按服务根生成（standalone `origin`、host `context-path`），默认提示词正确输出 `/esmcp`；新增 `serviceRootFromLocation` 纯函数 + 3 例测试。
- **验证**：UI typecheck；`ConsoleSetupStatusMask999Test` 3/3；standalone 实测 disabled 态 `/mcp/keys` 请求 0、enabled 态服务端在线且端点 `http://127.0.0.1:5611/esmcp`；云监控新增 `CloudMonitorServiceTest` 10/10、`CloudMonitorControllerTest` 3/3、`CloudMetricFidelityTest` 6/6、`CloudTools1127Test` 5/5、`CloudMetricDimensionsTest` 6/6、`cloudMonitorPanel1127.spec.ts` 13/13、`cloudMonitorPage1128.spec.ts` 5/5（专属页契约/页签/切厂商/目标选中/页头汇总）；UI 全量 13,395 例 0 失败、console 2,203 例 0 失败，全仓 Java 2,300 例 0 跳过；真 Chromium（standalone + 真凭据 + 本地连接桩）：7 实例 / 1 已接入连接、云告警 3 条规则 0 触发、6 图正常出图、3 图口径对齐标注、24h/7d 切换与目录 153 项可用、云监控区 1440/1024/390 无横向溢出；真 MCP `/esmcp`：`cloud_alarms` 阿里 3 规则、`cloud_metrics_batch` 2/2 成功、腾讯 CES 5 条件（历史接口回退 warning），工具目录截图按 177 action 重拍；MCP parity 18 组 / 177 action / 15 资源；1.0.98 的 `es_sql` 修复保持不变。

## 1.0.98 — 2026-11-26

- **初版规范收口**：远端只保留 `main` 分支 + 单个 `v1.0.98` 标签 + 单个 Release；Pages 改为自动部署并在每次发布后清理旧 deployment（只留最新一条）；一次性关闭历史 deployment。
- **GitHub Packages**：Release 自动把 `platform` / `console` / `es-rest` / `es-engine` / `mcp-core` / `mcp-server` / `boot-support` 发布到 GitHub Packages（Maven），宿主可直接从 `https://maven.pkg.github.com/dengmeiluan/esquerystudio` 解析。
- **CodeQL 降噪**：查询套件从 `security-and-quality` 切到 `security`，不再把 missing-override/unused-parameter 等质量提示计入安全告警；保留安全类告警并逐项处置。
- 版本号同步：pom / ui / mcp / Chrome manifest / CITATION 一致为 1.0.98。

## 1.0.95 — 2026-11-26

- **宿主形态 MCP 对等**：MCP 控制器拆入 `modules/mcp-server` 共享核心（console 的 `McpController` 成为薄子类，servlet 请求视图改反射适配，跨 javax/jakarta）。Boot 2.3 / 2.7 / 3.5 / 4.2 宿主（`boot-support`）设置 `esquerystudio.mcp.enabled=true` + `esquerystudio.mcp.token` 即挂载同一 17 组 `/esmcp`（服务 token）；四条车道各 4/4 冒烟（401 / discovery / tools-list / 真实 `es_search` / console-only 动作如实报错）。按用户签发的 key 与 console 存储动作仍由完整控制台提供。
- **修复 `es_sql` 在 7.10+ 全部 400**：MCP 的 `es_sql` 此前给 `/_sql?format=json&timeout=180s` 拼了非法 query 参数（ES SQL 只接受 `format`/`fetch_size` 等），所有集群返回 400 `unrecognized parameter: [timeout]`，且被误报为「当前集群未启用 _sql 接口（OSS/未授权）」。现已移除该参数（止损依赖连接 abort + 3 分钟预算），并把 400 请求级错误从能力降级中剥离——仅保留 `invalid_index_name`（6.x legacy 探测）与显式禁用 SQL 两类的降级语义；新增 2 例回归（URI 不含 timeout、`unrecognized parameter` 直传错误通道）。
- **MCP 端点默认 `/esmcp` 且可配置**：默认项目作用域路径（避免与宿主或其他集成的 `/mcp` 冲突），`esquerystudio.mcp.path=/mcp` 或其他合法路径即可修改；非法值启动即失败。控制台面板、提示词、文档、CLI 与本地 Node 提示词统一跟随 `setup/status.mcpPath`，验收脚本改为从服务端读取真实挂载路径（不再硬编码）。真实 jar 冒烟：无 token 401、token 200、17 组 / 7 prompts / 11 资源模板；取消链真中断（ES `_tasks/_cancel`）。
- **全自动化发布**：Pages 演示站随 `main` 自动部署；Boot 2.3/2.7/3.5/4.2 车道路径过滤覆盖共享核心（mcp-server / mcp-core / es-engine / es-rest）；Release 附宿主 jar（boot-support + 共享核心）与 Boot 2.7/3.5/4.2 可运行适配器 app。
- **供应链治理**：Boot 4 适配器内置 Jackson 2.18.11（Boot 4 不再自带 Jackson 2）；共享模块的 Jackson 为 provided，按最老宿主 API（2.13.5 / Boot 2.3 的 2.11）编译并在 SECURITY.md 说明；UI 升级 typescript-eslint 8.74（minimatch 11）；端口统一为 5601 / 5602 / 5603 / 5604（独立 / Boot 2.7 / 3.5 / 4.2）。

## 1.0.94 — 2026-11-24

- **直方图轴标签与 ID 提示（1.0.93 生产截图复盘）**：60 桶 ID 词条下 x 轴每 3 桶一条、96px 标签首尾相连压成一条不可读带——刻度槽宽改为按最长标签估算（6.5px/字、封顶 140px，短标签仍 60px），19 位 ID 在 600px 宽下最多 6 条、1300px 下 10 条；标签 CSS 上限同步 96px→140px，与槽宽估算同源（否则真实渲染宽度小于估算，抽稀过度）。手动选择 ID 类弱字段时图上新增「ID 字段」警示（hover 说明「仅作值分布查看，通常无业务含义」），避免把 ID 分布误读成业务趋势。
- **DSL 查询页同能力收口**：`DslQueryView` 与 IndexHub 共用 `analyzeHistFields`——候选/「为什么？」逐字段诊断/手动选字段全部接线，之前 DSL 页遇到无 date 索引只能看到「未识别到可作直方图的字段」的死路；数值候选带 interval 走固定桶宽 `histogram`，选择即开开关、清 session 拉黑并按所选类型重跑。
- **验证**：生产 QuoteHub 1.0.93 实测 `bond_management_sentiment_title`（29,708 docs）——诊断列出 `_class`（常量）/`title`（text 无子字段），选 `sentimentId` 出 60 桶；1.0.94 将标签抽稀并加警示。新增 19 位 ID 刻度抽稀行为锁 1 例、DSL 页接线锁 6 例；真实 Chromium（demo 同形索引）验收 DSL 页执行→6 桶日期轴、切换 `sentimentId`→2 桶 + 「ID 字段」+ 19 位标签完整可读、「为什么？」列出 `_class`/`title` 两条原因；390px 无横向溢出。UI 全量 1,631 文件 / 13,349 例 0 失败 0 跳过；Java 全量 2,204 例 0 失败 0 跳过。

## 1.0.93 — 2026-11-24

- **直方图「为什么没有 / 手动选字段」（用户截图实报「直方图呢？」）**：产线索引 `bond_management_sentiment_title` 的 mapping 只有 `_class`（keyword 常量）、`sentimentId`（keyword，19 位 ID）、`title`（text，无 `.keyword`），没有任何 date——直方图无法自动生成。现在直方图节头新增「直方图字段」选择框与「为什么？」字段诊断：逐字段列出不参与自动分桶的原因（常量 / ID / text 无子字段 / 数组 / 无样本），`sentimentId` 以弱候选（标注「ID」）供手动选择，选中即按词条分桶出图；date / 低基 keyword / 数值度量自动路径保持原语义。数值字段手动选择走 `histogram` 固定桶宽（由样本范围取 1/2/5×10^n）。
- **演示站复现同形索引**：新增 `sentiment_title` 合成索引（与产线同构的 3 字段 mapping）与直方图聚合合成桶；索引工作区文档/查询两 tab 均可直接体验「空态 → 为什么 → 选 sentimentId → 2 桶」与正常索引的自动 6 桶。
- **验证**：真实 Chromium（1600×950 demo）实测字段诊断列出 `_class`（常量）与 `title`（text 无子字段）、选择 `sentimentId` 后节头「2 桶」且柱状图渲染；1024/390 两档页头无横向溢出（`flex-wrap`，head 高 49/90px）。纯函数 `analyzeHistFields` / 显式数值 `histogram` 分桶、IndexHub 两 tab 接线与选择后重跑均有源码/行为锁（`histFieldDiag688` 6 例、`histogramFieldPicker688` 7 例）。UI 全量 1,631 文件 / 13,348 例 0 失败 0 跳过；Java 全量 2,204 例 0 失败 0 跳过；parity / native-controls / zero-skipped / doc-links / typecheck 全绿。

## 1.0.92 — 2026-11-24

- **安全审计列表可读性（用户截图实报「字体人眼视觉难受、模糊」）**：`QueryResultTable` 新增 `textCols` / `readable` 阅读档——中文列（用户/角色/来源/动作/集群/详情）改走正文字体（Inter / PingFang / 雅黑）12px，时间 / 方法 / URI / IP / HTTP / 耗时保持等宽数字；线盒锁 16.5px 与既有 25.5px 行距同高，行高与空白底纹不漂移。审计表 12 列按 6 中文 + 6 等宽分组，`#cell-用户` / `#cell-集群` 槽位不再套 `.mono`；两张卡片默认列集/排序/漏斗/导出语义不变。
- **集群连接管理页签化 + 复制连接（用户实报「新增与列表应做 tab 区分、操作空间太小、不能只改连接快速复制」）**：760px 弹窗改「连接列表 / 新增连接」页签，列表与表单互斥各得整幅高度；表单页签自滚、操作行 sticky 钉底。行内新增「复制连接」图标（右键菜单同入口）——端点 / 认证 / 环境 / 读写超时全带出，密码留空，名称自动生成唯一「副本」并聚焦连接串，同集群跨环境只改地址即可另存；复制提示说明「还要改什么」；新建/复制时密码标签不再显示「留空=保留旧密码」。非 ADMIN 仍只见列表与探活。
- **演示站全板块可点（用户要求「mock 站要能点击复现每个板块的能力」）**：demo transport 增加内存态写动作并即时反映到后续读取——连接保存/删除、用户/别名写、审计分面随写更新；托管重建 `prepare → start → 状态推进 → 事件回放 → 中止/限速/放行/重跑/删除`；跨集群迁移 `start → progress → 对账 / 冲突样本 / 预检 / 能力对比 / 结构同步（含非兼容剔除清单）/ 智能同步 / 计划保存与重跑 / 等价验证`；Watcher、远程集群、模板、配置实验室、重建预估、智能动作均有合成样例。演示横幅继续声明全部为合成数据。
- **验证**：真实 Chromium（1440×900，demo transport）实测审计表 14 行、中文列 Inter 12px / 等宽列 JetBrains 12px、行高 28.5px；连接弹窗 760px、「连接列表 3 / 新增连接」页签；复制生产连接得到「演示集群 · 生产 副本」、连接串预填、密码为空、焦点落在连接串、操作行在视口内。真实 CDP 交互：连接保存/删除、用户 upsert/delete、别名写、重建 SUCCEEDED、迁移 DONE、对账/预检/结构同步/智能同步/计划/等价验证回包逐项断言；UI 全量 1,629 文件 / 13,335 例 0 失败 0 跳过（新增 `demoInteract688` 7 例、`auditReadable688` 6 例、`cmTabsDup688` 7 例）；Java 全量 2,204 例 0 失败 0 跳过；mcp-parity（17 组 / 171 action / 7 prompts / 14 URIs）、browser-parity（95/177/68/10）、native-controls、zero-skipped、doc-links、typecheck、`verify-local-mcp-cancel`（真断连接）与 exe 20 项（含真实握手与 `1.0.92`）全绿。

## 1.0.91 — 2026-11-24

- **Windows 单文件 exe 代码签名管线**：SEA 注入会破坏 `node.exe` 原签名（signtool 报 `0x800700C1`），构建脚本现在先清掉 PE 证书目录与校验和，再按配置签名并回读验签。支持两条正式路径：PFX（`ESQ_WIN_SIGN_PFX_BASE64` + `ESQ_WIN_SIGN_PASSWORD`，可选时间戳 URL 与期望主体）和 Azure Trusted Signing（`ESQ_TRUSTED_SIGNING_DLIB/ENDPOINT/ACCOUNT/CERT_PROFILE`，自动生成 `/dmdf` 元数据）。签名结果写入 `esquerystudio-mcp.json.signature`（`status` / `trustStatus` / `subject` / `thumbprint` / `timestamped`）。
- **Release 门禁**：`check-local-mcp-exe` 增加签名契约——正式签名必须是 `Get-AuthenticodeSignature=Valid`、带可信时间戳、主体与指纹和元数据一致；未配置证书时 metadata 明确 `unsigned`，绝不冒充已签名；配置证书后 `ESQ_REQUIRE_SIGNED` 会把未签名产物判红。Release workflow 用 `WINDOWS_SIGN_PFX_BASE64` / `WINDOWS_SIGN_PASSWORD`（可选 vars `WINDOWS_SIGN_TIMESTAMP_URL` / `WINDOWS_SIGN_SUBJECT`）直接签名并随资产分发 metadata。
- **签名管线自检**：新增 `scripts/verify-windows-signing.mjs`，用临时自签名证书签一份产物副本并回读验签；自签状态如实标为不受信任，只证明 signtool / 证书生成 / 剥离 / 验签链路可用，不用于发布。
- **边界如实说明**：要让 SmartScreen 不告警，仍需一张受信任的代码签名证书（OV / EV）或 Azure Trusted Signing 账号——这是外部身份与凭据，代码无法凭空生成；证书接入点已全部就绪，配置 secret 后无需改代码。
- **可验证交付**：Windows 自签管线自检通过；exe 契约门禁扩展后全绿；其余以 release body 记录的最终全量跑分为准。

## 1.0.90 — 2026-11-24

- **迁移 / 重建作业「事件回放」**：作业详情的事件时间线新增回放控制条——播放 / 暂停、逐条步进、拖动进度、1× / 2× / 4× / 8× 倍速与「回到实时」。进入回放即冻结当前筛选后的事件快照（播放期间轮询拍不改变序列，退出恢复实时列表与自动滚动）；当前事件常驻高亮并自动滚入视野；虚拟时间轴把连发事件垫到 300ms、长空档压到 1500ms，末事件留 900ms 阅读，只改变观看节奏不改变事件本身。键盘 Space 播放 / 暂停、← / → 逐条、Home / End 定位；倍速选择落 `localStorage` 并在下次打开回放时复用。XmigrateView 与 AdhocRebuildView 共用同一回放内核与控制条组件。
- **窄档可读性（真实截图验收）**：≤600px 事件行改两段式——时间 + 阶段一行、消息整行，阶段词不再逐字竖排；回放条改两排（播放 / 步进 / 位置 / 退出；倍速 + 滑杆），390 宽实测无横向溢出（1440 / 1024 / 768 / 390 四档截图）。
- **演示站直接可玩**：demo transport 增加一条 DONE 迁移作业与 8 条事件（启动 / 解析 / 搬运 / 调速 / 确认门 / 对账 / 完成，合成数据），在线演示打开迁移页 → 作业详情 → 事件时间线 → 回放即可体验；真实 Chrome CDP 以鼠标路径验收 8 事件回放、1/8→3/8 步进、3/8→7/8 自动推进、倍速持久化与退出恢复。
- **可验证交付**：Java 2,165 console + 5 server 例 0 失败 0 跳过；UI 1,626 文件 / 13,316 例 0 失败 0 跳过（新增 `useEventReplay` 4 例、`EventReplayBar` 4 例、`eventReplay1090` 3 例）；相关时间线回归 9 文件 63 例全绿；mcp-parity（17 组 / 171 action / 7 prompts / 14 URIs）、browser-parity（95/177/68/10）、native-controls、zero-skipped、doc-links、typecheck、本地 MCP 双通道、取消断连与 exe 16 项契约全绿；真实 Chrome CDP 以鼠标路径验收回放（8 事件、步进 1/8→3/8、自动推进 3/8→7/8、倍速持久化、退出恢复）与 1440/1024/768/390 四档无横向溢出。

## 1.0.89 — 2026-11-24

- **AI 一键搭建 / 接入（第 7 个 MCP 提示词 `deploy_and_connect`）**：按 `mode`（server / host / browser / local-exe / local-node）、`client`、`endpoint`、`os` 生成一份可直接交给 Agent 的完整提示词——预检、按 Release 资产名下载并核对摘要、启动、打开控制台、签发 key、写客户端配置、probe 与真实协议往返、回报权限边界与回滚；内置 180 秒调用预算、异步续传、key 不落日志与跨云 `smart_sync` 预览约束。服务端 / 浏览器桥 / 本地 Node 三端同文案，仓库根新增 [`AGENT_SETUP.md`](AGENT_SETUP.md)，README 与 docs 同步链接。
- **运行中页面同一份提示词**：MCP 接入 → 接入总览新增「AI 一键搭建 / 接入」卡：四格参数（形态 / 客户端 / 端点 / 系统）、折叠态与参数按浏览器偏好持久化，正文本地生成（不占 MCP 配额、演示站也可用），支持复制与下载 `AGENT_SETUP.md`；宿主内嵌（context-path 下，如 QuoteHub）默认 host 形态并生成 `.../quotehub/mcp`，浏览器形态自动禁用端点并明确「无外部 HTTP 端点」。真实 Chrome CDP 验收折叠/展开、Naive 下拉、端点输入、剪贴板、刷新持久化与 1440/1024/768/390 四档无横向溢出。
- **资源读取与补全并入 3 分钟预算**：`resources/read` 与 `completion/complete` 也会打 ES，现与 `tools/call` 共用同一条死线、在途任务台账与 `notifications/cancelled` 取消通道；到点返回 `MCP_CALL_TIMEOUT`，不再只保护工具调用。
- **面板计数改为派生值**：清除「151 action / 10 资源 / 5 提示词」旧文案，统一按 `MCP_GROUP_ACTIONS` / `totalActionCount` / `MCP_PROMPTS` 计算（当前 171 action / 15 资源含 1 个 MCP App / 7 提示词）；文档把只读资源口径纠正为 14 个（含迁移作业与任务资源）。
- **可验证交付**：Java 2,204 例 0 失败 0 跳过；UI 1,623 文件 / 13,298 例 0 失败 0 跳过（新增 `agentSetupPrompt1089` 5 例与 `browserMcpResourceBudget1124` 2 例）；mcp-parity（17 组 / 171 action / 7 prompts / 14 URIs）、browser-parity、native-controls、doc-links、zero-skipped、typecheck 全绿；QuoteHub 以 1.0.89 构建通过并在宿主 context-path 下真实渲染 MCP 页（默认 host 形态，端点 `.../quotehub/mcp`）。

## 1.0.88 — 2026-11-23

- **在途任务可观测 + 页面可取消（`tasks/list`，三端同源）**：新增只读 `tasks/list`（按凭证作用域，返回状态/阶段/`elapsedMs`/`remainingMs`，不带结果体）；MCP 面板工具试跑下方新增「调用任务」条，实时显示本凭证在途任务（含 Agent 发起的长调用）、阶段、耗时与剩余预算，运行中可直接「取消」——取消与 `tasks/cancel` 同一通道，取消后重拉台账。
- **普通客户端也能取消**：此前同步路径以空 requestId 入台账，`notifications/cancelled` 永远匹配不到；现三端（服务端/浏览器/本地 Node）统一登记内部在途任务，取消即返回 `cancelled` 并断传输，且保留原始结果形状（数组不被包成 `{result:[...]}`）。
- **MCP 取消与 3 分钟预算（三端同语义，真中断而非改状态词）**：服务端新增 `McpTaskRegistry`（有界工作池 + 死线巡检 + 进程内任务台账），每个工具调用默认 **180s** 预算，到点自动 `cancelled` / `cancelReason=DEADLINE`，同步调用返回结构化 `MCP_CALL_TIMEOUT` 而非挂死 HTTP 线程；`tasks/cancel` 与核心方法 `notifications/cancelled`（按请求 id / `X-Request-Id` 匹配在途调用）都会中断工作线程，并对 reindex/by-query/restore 返回的 `node:num` 下发 `_tasks/{id}/_cancel`。声明 Tasks 的客户端改为**立刻拿 `working` 任务**（此前是执行完再补一个 `completed` 外壳），结果保留 1 小时可跨断线 `tasks/get` 续传；已完成任务不因 cancel 回滚，重复 cancel 幂等。预算可用 `-Desquerystudio.mcp.call-timeout-ms` / `ESQUERYSTUDIO_MCP_CALL_TIMEOUT_MS` 覆盖（上限 24h，非法值回落）。浏览器桥同语义：任务台账 + 3 分钟死线 + `abortAllEsRequests()` 撤掉 `fetch` 的 `AbortSignal`；本地 Node 桥同语义，并把 stdio 读取循环从串行 `await` 改为并发分发——**否则调用进行中根本读不到 `tasks/cancel`**。
- **面板试跑可停止**：工具试跑新增「停止」按钮（运行中可见），先 `AbortController` 撤连接、再按拿到过的 `taskId` 补发 `tasks/cancel`，两步齐做；取消后展示「已取消」而不是伪装成失败。
- **本地 stdio 单文件可执行（Windows `.exe`，对标 DBX 的 `dbx-mcp.exe`）**：新增 `scripts/build-local-mcp-exe.mjs`（esbuild → Node SEA blob → postject 注入 → **构建期自跑 `initialize` 握手自检** → 输出 `esquerystudio-mcp.json` 含平台/SHA-256/握手信息）。目标机零依赖、配置里只有一个可执行路径；凭据仍留在本机 `mcp.json`，不进客户端配置。面板客户端矩阵新增「本地 exe（Windows）」，CLI 新增 `--exe`（如 `install --client cursor --local --exe`）与 `list --json`（客户端计数从列表派生，不再写死魔法数字）。边界如实写明：产物未代码签名（首次运行可能触发 SmartScreen），macOS/Linux 需各自构建。
- **本地 exe 配置按客户端方言落地**：面板新增「改用单文件 exe」开关（品牌 + 本地直连 + exe），Codex/Crush 给 TOML、Continue 给 YAML、Cursor/Zed/VS Code 等给各自 JSON，命令换成 `esquerystudio-mcp.exe`；此前选 Codex 也只会拿到通用 JSON，配置实际跑不起来。
- **全站原生控件普查门 + 高危确认框升级**：破坏确认框/受控动作按钮的确认词输入从裸 `<input class="inp">` 换成设计系统 `TextInput`（保留 mono/aria/回车提交语义，214 例相关测试零改动通过）；新增 `scripts/check-native-controls.mjs` 全站扫描裸 `input/select/textarea`，只放行统一组件本体、隐藏 file 选择器与逐文件登记原因的豁免（ResultTable 单元格就地编辑），并把僵尸豁免也判红。
- **SQL 查询加 ES 侧超时**：MCP 的 `es_sql` 下发 `?timeout=180s`，线程中断打不穿同步 socket 时 ES 自己收住检索；同步非批量调用（REST 透传等）的取消边界在文档中如实写明「MCP 侧停止等待，服务端可能仍在执行」。
- **长等待停止入口补齐 + Agent 剧本**：等价验证弹层与 Reindex 高级执行也加「停止等待」（此前只有预算，无手动停止），同样如实提示「服务端可能仍在执行」；页面批量链/自定义 body 两类长调用一并接 `AbortSignal`。`docs/mcp.md` 新增「生产 → UAT 跨云结构同步」Agent 剧本（probe → compare → dryRun 出计划 → 带 digest 执行 → diff/等价验证，含取消与 3 分钟预算说明）。
- **页面长操作 3 分钟预算与「停止等待」**：结构同步/智能同步/按计划重跑/等价性验证在页面等待上限提到 3 分钟（默认 60s 会把「服务端仍在写」误报成失败），并接受 `AbortSignal`；同步卡与计划重跑在等待中出现「停止等待」，中止本次等待并如实提示「服务端可能仍在执行」，不伪装成已停。CLI 增加 `--version`（`esquerystudio-mcp-cli 1.0.88`），便于排障确认版本。
- **迁移页「已存同步计划」出口（与 MCP plan_list/plan_apply 同源）**：`api.xb.plans / applyPlan` 此前只有 MCP 与浏览器桥在用、页面无入口；现结构同步卡下方列出已存计划（源→目标、结构/增量、保存时间、已跑次数），支持「复制 ID」与「重跑」——重跑走二次确认、带 planId 调 applyPlan，源结构漂移由后端 409 PLAN_DRIFT 拒绝并如实回显；无计划给空态。浏览器模式读本机台账同样可见，进入页面自动加载（此前只在手动刷新后出现）。
- **门禁**：新增 `scripts/check-local-mcp-exe.mjs`（14 项：构建脚本走 SEA / 面板配置只有一个可执行路径 / CLI `--exe` / 文档 / 产物 SHA-256 / 产物真实握手身份）；`verify-local-mcp.mjs` 增「慢 ES stub 下 tasks/cancel 必须断开在途 socket」断言（负控已验证：去掉 abort 即红）；新增独立 `verify-local-mcp-cancel.mjs`。
- **MCP 任务资源（`tasks/active` / `task/{id}`，资源 URI 12→14）**：断线重连按任务 id 续查在途与结果，不必回读调用日志；与 `tasks/get` / `tasks/list` 同口径（owner 作用域、列表不带结果体），三端同契约。
- **`es_xmigrate` 补 `events`（组内 23 个 action）**：作业事件时间线（`ts/stage/message/level` 升序）可直接 `tools/call`，与资源 `esquerystudio://xmigrate/job/{id}/events` 逐行同形；`es_adhoc_rebuild` 的事件时间线口径保持一致。
- **长等待停止入口补齐 + 卸载收连接**：Update/DeleteByQuery 与 Bulk 提交新增「停止等待」（abort 真打断 fetch，失败面板如实写「已停止等待」）；Xmigrate/Reindex/UBQ/Bulk 真卸载即 abort，不把无人查看的连接挂到 180s 上限。
- **三条已知边界打破（真取消 / 跨刷新 / 跨实例续传）**：REST 透传、SQL 与 force merge 的同步等待改走低层 `Cancellable`——取消即 `HttpRequestBase.abort()` 断连接（本地 HTTP 桩实测：调用立即返回且服务端写响应失败），透传响应里的异步 `task` id 一并登记撤任务；浏览器任务台账落 `localStorage`（刷新后 completed/failed 可读，在途恢复 `cancelled/RELOAD` 并注明 ES 可能已执行）；服务端任务台账落共享存储（`McpTaskStore`：控制集群索引 `esquerystudio_mcp_tasks` 或宿主表 `esquerystudio_mcp_task`）——2s 心跳、任意实例 `tasks/cancel` 写共享标记且执行实例 2s 内真中断、执行方失联 30s 终结为 `EXECUTOR_LOST`；本地 stdio 台账 `tasks.json` 重启可读，在途标 RELOAD。
- **多实例 rpm/日/月配额打破（共享原子计数）**：新增 `McpQuotaStore`（ES `if_seq_no/if_primary_term` CAS + 409 重试；JDBC `SELECT … FOR UPDATE` 行锁），多实例共用一把 key 时配额为全局口径；存储不可用回落单实例计数并节流告警（显式降级）；429 语义与文案保持逐字不变。
- **测试与数字**：Java 2,203 例 0 失败 0 跳过（新增任务资源/线级取消/共享台账/共享配额等 20+ 例，含真实 HTTP 桩断连与 H2 并发行锁）；UI 1,621 文件 / 13,281 例全绿（新增刷新恢复、跨实例/失联标注、停止等待挂载级 abort 等）；mcp-parity 17 组/171 action/6 prompts/14 URIs 四端对齐；browser-parity 95/177/68/10、doc-links、zero-skipped、verify-local-mcp（含任务台账跨重启恢复）、verify-local-mcp-cancel、exe 16 项、typecheck 全绿。

## 1.0.87 — 2026-11-22

- **同步计划持久化复用（smart_sync 计划跨会话/跨端可执行，es_xmigrate 20→22 action / 全项目 168→170，四端同契约）**：预览形态 `savePlan=true` 落盘计划快照（PlanRecord 13 字段+预览报告全量：planned 三清单/autoTuned/advice/warnings/body 或增量五清单；planId 与作业 id 同规则；只存档案 id 不存凭据；cap 50 按保存时间淘汰最旧；写失败降级进程内副本+warning——Java 侧 PlanStore 静态单例双控制器共享，降级副本互通）；`plan_list`（只读）倒序列表 cappedAt:50；`plan_apply`（写+MRTR）按存储参数重算当前计划→保存摘要为基准的漂移门（`expectPlanDigest` 可覆盖，源结构漂移 409 PLAN_DRIFT 拒绝）→按计划执行（执行序与 smart_sync apply 一致）→appliedAtMs/appliedCount 回写；planId 不存在 404 `PLAN_NOT_FOUND`（四端同码同文案）；REST `GET /internal/es/xmigrate/plans` + `POST /plans/apply`（浏览器模式本机台账 `xm-plans-v1` 同语义，手输连接无档案 id 不能存计划如实拒绝；本地 stdio `plans.json`）；资源 `esquerystudio://xmigrate/plan/{id}`（11→12 URIs）；prompt 四端逐字补计划复用教学；权限矩阵双登记（WRITE_ENDPOINT_PATHS/TOOL_PAGE→xmigrate 页；smart-sync 与 plans/apply 提档 rank3 与 sync-structure 同族，前后端对拍同步）。
- **计划链安全三补（终审裁决）**：`savePlan=true` 要求写权限（只读 key 不能借预览刷量挤掉他人计划）；host 目标写权限统一 enforce（plan_apply/smart_sync/sync_structure 三路径——「A 可写 host 只读」的 key 此前可经缺省目标绕过，host 只读时明确拒绝）；浏览器端 `destConnId=host` 保存时解析为具体档案 id 落库（切换连接后按计划创建被「请先切换目标连接」挡住，不再建到切换后的集群）。
- **builder 全族零裸 input 收官（DSL 构造器 19 件 58 处）**：树/子句族（ClauseNode 12/BoolGroupNode/GenericParams 5/WrapNodeRow——range 四操作符/多字段/主值/远程词项/值 chip 全收敛，键盘行导航/焦点归还/IME 守卫行为零漂移，无头 Chromium 82 元素几何实测一致）、编辑器族（RootExtrasPane 14 处重灾区/GeoValueEditor 模板层 5/IntervalsEditor/MltLikeEditor/FsFunctionsPanel——weight/decay 等容错解析文本语义保持 TextInput）、聚合/检索族（AggTreeNode/AggBoundsPanel/AggRangesPanel/AggFiltersPanel/AggOrderPanel/AggOpPicker/FieldSelect/MultiFieldPicker 12 处，`@input` 读状态 handler 全部改挂 `@update:model-value`）。range 值位 mono 等宽真实生效后加宽至 96/84px 防字符裁切。
- **通用件内嵌收官+MiniTable 表头槽**：13 通用件 30 处内嵌 input 收敛（ClusterSwitcher/SetupWizard/ColFilterPopover/BrowserConnect/CreateIndexModal/LoginOverlay/DocDiffModal/TableQSearch/HitNav/TablePresetMenu/ReconcileReportDrawer/RemoteSourceFields/ColPicker）；MiniTable 新增 `head-cell-<key>` 表头富单元格槽（纯增量，既有 12 例零改动）——DocDiffModal 差异表豁免转正收编（th-tag 胶囊/短 id/v-tip 悬浮逐字保留）；终扫补漏 TopologyView 2 处/CmdPalette/SettingsGrid/Pagination/JsonTree/SearchFilterBar/SideNav 6 件/MappingFieldTree 表迁 MiniTable——**views+components+builder 全站普通文本框清零**（值建议组件本体 6 件显式登记豁免）。
- **密码型字段全站统一 NInput password 档**：ClusterSwitcher 密码+API Key/RemoteSourceFields 密码（Firefox 无 -webkit-text-security 圆点遮蔽会露明文的最后据点清零）；TextInput `$attrs` 移至静态绑定后（宿主可覆盖 type/spellcheck/autocomplete——LoginOverlay 用户名补回 `autocomplete="username"` 密码管理器配对）；凭据框统一 `new-password` 语义（防自动填充比 off 更稳）；`.pw-mask` 死规则退役。
- **终审修复**：local-mcp 描述/缺参文案与 Java 对齐（`Missing required argument: planId`）；fallbackAnalyzer 空串归 null（四端行形态统一）；REST 404 补 endpoint；mcp.md/browser-mode.md 三处措辞如实化（资源读不存在是 JSON-RPC -32602 而非 isError；淘汰口径）；计划归属口径写明（与作业列表同口径不按归属过滤，与 events 的 owner-or-ADMIN 不同属有意设计）；browserMcp 二次确认验签顺序修复（先剥离回传键再验签，客户端重发 inputResponses 不再恒报 -32602——与 Java/local 对齐）。
- 测试与数字：Java 全量 2,138 例 0 失败 0 跳过（新增 PlanStoreTest 21/SmartSyncPlanApplyTest/XmigratePlanToolsTest 21/CrossClusterMigrateControllerPlansTest 13 等 57+6 例）；UI 全量 13,263 例全绿（新增 browserSyncPlan1122 31/xmSyncPlan1122 6/builderSweep 三分片 37/componentSweep1087 15/miniTableHead1087 7 等）；mcp-parity 17 组/170 action/6 prompts/12 URIs 四端对齐（含负控）；browser-parity 95/177/68/10、doc-links、zero-skipped、verify-local-mcp 双通道、typecheck 全绿。

## 1.0.86 — 2026-11-22

- **smart_sync 增量模式（`mode=create|incremental`，四端同契约）**：目标索引已存在不再是死路——incremental 计划五清单（addedFields 新增字段 / skippedConflicts 冲突字段只报不修 / updatedSettings 动态 settings 白名单差异：refresh_interval·number_of_replicas·max_result_window·delayed_timeout·translog.durability·search.idle.after 六精确键+index.merge.policy. 前缀 / staticBlocked 静态差异只建议 / addedAliases 补加别名），apply=false 纯预览零写；apply=true 经增量 planDigest 漂移门（409 PLAN_DRIFT 同形）后按序执行 PUT _mapping（merge 语义）→ PUT _settings → 补别名（filter/routing 元数据透传），每步结果进 executed、单步失败 verdict=FAILED 如实呈报；目标不存在 404 DEST_NOT_FOUND；兼容矩阵照跑（新增字段引用目标缺失分析组件复用既有降级）；autoTune 在增量模式只告警不动分片；`index.analysis` 组件差异三端统一报 staticBlocked 整键行。
- **同步后复检闭环（smart_sync 执行后 agent 自证「目标=计划」）**：diff_structure 增可选参 `autoTunedShards`（分片差异豁免进 expectedRemovals，reason「autoTune 分片收敛(计划改写)」）与 `removedKeys`（上次同步报告剔除键回传命中豁免，reason「上次同步计划内变更」）——autoTune/reactive 优化不再污染复检结果；verify_equivalence 增 `structureOnly`（纯结构同步终局验证：双侧 canonical 结构摘要对比，verdict EQUIVALENT/DIVERGENT（差异键清单 ≤20 带 truncated）/INCONCLUSIVE（一侧读失败摘要 null 如实回显），跳过 count/mget/agg）。
- **兼容矩阵规则扩表（跨云硬件/版本/厂商差异的自动剔除覆盖率）**：version-floor 精确键扩（index.soft_deletes.enabled=7.0.0 / index.number_of_routing_shards=6.1.0 / index.default_pipeline=6.5.0 / index.write.wait_for_active_shards=7.7.0）+新前缀族表（index.sort.=6.0.0 / index.xpack.=6.5.0，目标版本未知保守不剔沿既有约定）；VENDOR_PRIVATE_PREFIXES 补 aws 档 index.knn（k-NN 插件）与 index.remote_store.（OpenSearch remote store，docs.opensearch.org 查证）；新值级表 CODEC_VENDORS（codec=zstd/zstd_no_dict→aws/OpenSearch 专属，ES 不支持）；PLUGIN_COMPONENTS 补腾讯云 QQ 分词族 qq_smart/qq_max/qq_smart_ner/qq_max_ner（插件 id=analysis-qq，腾讯云文档查证）与 COMPONENT_PLUGIN 固定映射补齐（thulac/ansj/aliws 族，插件 id 覆盖关系零变化）；新规则 pipeline-missing（index.final_pipeline/index.default_pipeline 引用的 ingest pipeline 目标缺失即剔，GET _ingest/pipeline/<id> 探针，缺省保守视为存在）；advice 新两类（total_fields.limit>1000 / nested_fields.limit>50 提示目标默认上限）。
- **MCP 架构四件（AI 调用摩擦清零）**：①组工具 annotations 增 `readOnlyActions` action 级清单（「实现名不在 WRITE_TOOLS」机械派生+smart_sync 显式补入缺省只读，es_xmigrate 12 只读 action 免确认；组级四 hint 口径与 parity 派生自检不变）②tools/call 错误统一附 `structuredContent:{code,message}`（PLAN_DRIFT/DEST_EXISTS/DEST_NOT_FOUND 等 9 code+INTERNAL；四端同判定口径：显式 code 优先→消息前缀模板→参数守卫 BAD_REQUEST→兜底 INTERNAL）③completion 补全 srcConnId/destConnId（连接档案）/sourceIndex/destIndex（索引清单）/jobId（作业前 20）④resources +2：`esquerystudio://xmigrate/jobs`（作业摘要行，REBUILD_OP 以下脱敏 srcConnId）与 `esquerystudio://xmigrate/job/{id}/events`（事件流与 REST 同构，owner-or-ADMIN 门）——MCP 资源 9→11 URIs。cross_cloud_structure_sync 提示词四端逐字升级（mode=incremental 教学/五清单/豁免回传/structureOnly 终验并入八步进阶）。
- **重建/迁移板块六维升级（使用者视角）**：长作业后台通知——新 useJobNotify composable（桌面通知+标题闪烁双通道、jobId+level 幂等、偏好 job-notify-v1 持久化走存储单源、授权态 perm 响应式四档回显、Notification 点击聚焦回页、resetJob 支持作业重回 RUNNING 清键）+useAutoRefresh 新增 hiddenMs 隐藏降频档（缺省 0=隐藏全停旧契约不变；两作业监控轮询接 30s 隐藏保拍——页面隐藏不再弃守，停门/终态迁移全窗口触达；KeepAlive 失活仍全停）；XmigrateView：运行中 ETA（(total−已迁移)/速率，v-tip 讲线性外推口径）+详情弹层观测行+批量区「预计全部完成 HH:mm」（非当日带日期）；目标命中已存在索引即行内中性提示（合并语义提前 3 步）；DONE 作业「增量重迁」一键（同参数直发 start，确认弹窗如实披露 scrollKeepAliveSec/forceMerge 与 destCreateMode=REBUILD 删旧警示分支）；作业表批量中止/续跑（行首勾选轮询拍不丢、一次确认列全 jobId、循环调用汇总 toast、全终态自动清选按「无可操作行」判定）；AdhocRebuildView：事件时间线对齐 Xmigrate 三件（关键字搜索/JSONL 导出/单事件钻取复制）+失败错误聚类 top-N（type+reason 首行归一、引号段防逐条一类、占比口径 tooltip 明示样本集边界）。
- **零裸控件收官续章（全站 views 层清零）**：P0 render 函数残留清零——GeoValueEditor h('input')×2→h(TextInput) 与 h() 内原生 title×4→Tip 包裹（1.0.79 title 清零漏网）、App.vue 全局 toast 动作钮→NButton；裸 table 8 处→MiniTable（DevTools 响应表格化双态/LiveDashboard 四表/Lucene 结果表/SqlBridge 对比表/McpPanel 接入面对比表，富单元格/行自治槽承载既有交互；DocDiffModal 登记豁免——表头富结构与 MiniTable 纯文本 th 不兼容，理由入 spec 头注）；views 层裸 input ~65 处→TextInput（Security/DslQuery/Snapshots/BulkEditor/Aliases/ConfigValidator/QueryHub/QueryXray/MappingDesigner/RankDebug/IndexSettings/DevTools 密集组+14 视图轻量组，attrs/data-test 透传选择器零漂移；type=file 功能通道保留）；密码型字段统一 NInput password 档 show-password-on="click"（SecurityView 六处：首连令牌+改密三框+新建用户+重绑密码——Firefox 不支持 -webkit-text-security 圆点遮蔽会露明文的缺陷根治；autocomplete 经 :input-props 落真实 input）；TextInput 增 modelModifiers.trim 支持（回写去空白、输入过程不改 DOM、失焦收敛；modelModifiers 不再漏 DOM）；McpPanel 密码框 name/autocomplete 同走 input-props。
- **质量审查双兵蚁（契约四端一致性+行为语义）27 项发现全修复**：契约侧——增量五清单 index.analysis 口径三端统一、错误码兜底统一 INTERNAL、漂移门严格比较（equalsIgnoreCase→equals）、autoTunedShards 非整数四端同文案拒绝、autoTuned from/to 字符串→数字、增量别名读取移出 DEST_NOT_FOUND 判定（失败仅 warning）、verify 脚本模板数/日志/schema 断言随迁、本地桥 destConnId 必填标注；质量侧——RestView 定宽落壳（:has() 下探锚类+布局实测 130/260px 复原）、批量勾选「无可操作行才清」、授权态 perm 响应式、标题还原只在闪烁串时覆写（防覆盖路由新标题）、偏好/perm 模块级单例（两页同步）、readStoredJson isShape 防 null、hiddenMs 节流 guard 后记账、聚类键边界、DevTools 变量行 150px 复原（+ar-retry-preset 壳定宽）等。
- 测试与数字：Java 全量 2,075 例 0 失败 0 跳过（新增 CompatMatrixV3Test 21/SmartSyncIncrementalTest 9/DiffStructureExemptionTest 5/VerifyEquivalenceStructureTest 4/XmigrateEnhanceToolsTest 18/McpXmigrateToolPageTest 3（1.0.85 并入）等）；UI 全量 13,156 例全绿（新增 xmUx1085 22/arBgNotify1124 10/arEvtoolsCluster1124 14/componentP0Tables1085 14/inputSweep 双分片 22/browserSmartSync1085/browserDiffExempt1085/browserVerifyStructure1085/browserMcpXmigrate1085 24/textInputModifiers/useJobNotifyReview1124/xmReviewFix1124/adhocReviewFix1124/tokenInputProps1124/layoutWidthRules1124 48 等）；action 数不变（168）；mcp-parity 17 组/168 action/6 prompts/11 URIs 四端对齐（含负控）；browser-parity/doc-links/zero-skipped/verify-local-mcp 双通道/typecheck 全绿。

## 1.0.85 — 2026-11-22

- **迁移写面工具页面归属修复（TOOL_PAGE 补 es_xmigrate_* 映射）**：签发面的写工具目录与写覆盖校验共用 TOOL_PAGE 表，es_xmigrate 系写工具（start/resume/abort/delete_jobs/sync_structure/smart_sync/throttle）此前无映射——页面解析为 null 时双路 fail-closed，任何页面作用域 key 都签不下迁移写工具（含 smart_sync），报错还以「所需页面 null」误导排障。补映射到 `xmigrate` 页后：持有 `conn:<id>:w:xmigrate` 写授权的用户可正常签发；无授权的用户收到点名 xmigrate 页的明确 403（读面迁移工具不受影响，13 个只读 action 照常可选）。
- 测试与数字：Java 新增 McpXmigrateToolPageTest 3 例（可签发面含/不含两态 + 写覆盖校验放行与拒绝双路），受影响面 McpKeyToolPackTest/McpKeyManagementTest 46/46 全绿；Java 全量 2,057 例 0 失败 0 跳过；UI 零触面（沿 1.0.84 全绿基线）；action 数不变（168），五门禁 + typecheck 全绿。

## 1.0.84 — 2026-11-22

- **MCP key 全量常青包（toolPack=full，发版补勾痛点根治）**：签发/编辑选「全量」工具包的 key 落 `toolPack=full` 标记，鉴权期按「当前」action 目录整体命中——服务端升级新增 action（如 smart_sync）自动可用，免每次发版后在面板人工补勾；读写边界、ADMIN 专属工具与连接授权照常过滤（常青只放宽目录命中，不放宽权限）。存量 key 死枚举语义不变；面板点「全量」包保存一次即转常青，任何手动改勾（单 action/组全选）回落死枚举；key 列表「常青包」徽标 + 工具包区常青文案。`McpKeyRecord.toolPack` 新字段（ES 存储 Jackson 随行 / JDBC `tool_pack` 列 + 存量表幂等 ALTER 迁移 + 基础 DDL 收编）；`McpKeyStore` 接口按 connectionPermissions 先例加 toolPack 重载（宿主自定义存储未实现时请求常青包明确报错不静默降级）；`McpKeyController` create/PUT 解析校验（仅 full 合法，其他 400）+ redacted 出参带 toolPack；docs/mcp.md 四档工具包「全量（常青）」口径与常青语义段。
- 测试与数字：Java 新增 McpKeyToolPackTest 5 例（常青自动纳入/死枚举仍拒/读写边界不放宽/控制器解析校验/JDBC 列往返），受影响面 McpJdbcKeyStoreTest/McpKeyManagementTest/McpControllerTest/XmigrateSmartSyncToolsTest 90/90 全绿；UI 新增 mcpKeyEvergreenPack1084 源码锁 5 例（包标记/手动回落/提交体/徽标/包文案）；action 数不变（168），mcp-parity/browser-parity/doc-links/zero-skipped/typecheck 全绿。

## 1.0.83 — 2026-11-22

- **MCP 溯源与组件双收尾（1.0.82 审查遗留全清零）**：本地 stdio 桥的计划剔除/降级条目 `rule` 溯源 id 改为产出侧直带（兼容矩阵六类规则与插件降级 helper 逐条携带），废弃按 reason 文案反查规则 id 的实现——文案演进不再影响溯源正确性，反查函数整体退役；`TextInput` 清空钮与后缀槽并存场景转流内布局（`ti-inflow`：恒占位、可见性随值切换、输入框宽度不跳动），无后缀时维持原绝对定位形态（存量调用点零漂移）。
- 测试与数字：UI 全量 12,986 例全绿（textInput 清空钮流内布局新增断言）；verify-local-mcp 双通道（默认 + --allow-write）exit 0（rule 直带断言由既有用例承接）；Java 零触面（沿 1.0.82 全绿基线）；mcp-parity / browser-parity / doc-links / zero-skipped / typecheck 全绿。

## 1.0.82 — 2026-11-22

- **MCP 一步式智能结构同步 `smart_sync`（es_xmigrate 19→20 action / 全项目 167→168，四端同契约）**：Agent 只描述意图——生产源索引 + 目标/UAT 连接（`destConnId` 必填，`host`=宿主）——一次调用完成「探测目标集群能力（版本/厂商/插件/数据节点数）→ 兼容矩阵预剔除 → 可选 `autoTune` 整形 → 计划摘要 → 可选落盘」；`apply=false`（缺省）纯只读预览（免写权限免 MRTR，零写请求），`apply=true` 需写权限与 MRTR 并携 `expectPlanDigest` 漂移门（PUT 前拦截，服务端/浏览器/本地 stdio 统一 409/错误形态 `PLAN_DRIFT`，文案含双摘要与 re-run smart-sync preview 指引）；`planned` 三清单每项带 `rule`/`reason` 规则溯源；`autoTune` 按目标数据节点数收敛分片（`min(源, 目标数据节点)`，探测不可靠跳过并 warning，replicas 恒不动）；`planDigest` 与 sync_structure v3 同算法（canonical {settings,mappings,aliases} SHA-256 前 16 hex）；落盘走双层剔除反应式兜底 ≤20 轮 + 别名随迁；`cross_cloud_structure_sync` 提示词升级为 smart_sync 一步式教学（原分步 probe→compare→sync 保留为进阶）；`/internal/es/xmigrate/smart-sync` REST 同批落地并登记权限矩阵写端点（与 sync-structure 同族）；check-mcp-parity 四端 17 组/168 action 全对齐，verify-local-mcp 冒烟扩 smart_sync 断言组（version-floor 命中/autoTune 收敛/apply 写门拒绝/dryRun→篡改摘要漂移门→正摘要 APPLIED 交互会话）。
- **兼容矩阵两新规则（跨云硬件/版本差异的自动剔除）**：`version-floor` 版本地板表（`index.search.idle.after` 7.0.0 / `index.hidden` 7.7.0 / `index.final_pipeline` 7.12.0——目标版本低于地板即剔并注明两侧版本，目标版本未知/不可解析保守不剔留反应式兜底）；`store-type-vendor` 首个值级规则（`index.store.type=hybridfs` 为阿里云特有 store 类型，目标厂商已知且非归属厂商即剔，unknown 不剔并给人工确认 advice）。两规则仅 smart_sync 路径生效，sync_structure 行为与既有断言零变化；规则表声明可扩展、单规则失败隔离。
- **迁移页「智能同步」弹层（XmigrateView）**：同步行新增主按钮 → 目标连接必选（缺省 host，档案清单复用 + 必填行内提示）+ 目标索引（缺省同名）+ 别名随迁/autoTune 开关 → 双侧集群卡（vendor 芯片/version/distribution/节点数/pluginsReliable 徽标）→ planned 三清单与 autoTuned 用 MiniTable 渲染（rule 列 chip 配 v-tip 溯源 reason）→ planDigest 芯片（Tip 讲漂移门）→「预览计划」→「按此计划创建」（二次确认 facts 含计划摘要）→ APPLIED 成功联动回填目标表单 / PLAN_DRIFT 红徽标 + 漂移告警条 + 引导重新预览（预览态按钮复位、旧计划不可再创建；服务端与浏览器两部署模式同形）。
- **零裸控件收官与两统一件（迁移/重建板块组件质量升级）**：新增 `TextInput`（状态档 warn/err 边框同色柔光 + 一键清空回焦 + 前后缀槽 + `inputClass` 皮肤类透传 + attrs/data-test 透传保选择器零漂移）与 `MiniTable`（声明式列 + `cell-<key>` 富单元格槽 + `#rows` 行自治槽（行级右键菜单/键盘行导航/colspan 折叠行宿主自带）+ `#tfoot` 聚合行槽 + EmptyState 统一空态 + `tableClass` 透传 + zebra/dense 档）两统一件；Xmigrate（10 处 input/5 处 table）、AdhocRebuild（3 处 input/2 处 table——差异比对表行交互与轮次表 Σ 聚合经槽原样保留）、ReindexAdvanced（2 处 input）、UpdateByQuery（4 处 input）四视图零裸 input、零裸 table；既有锁面按「全迁改本锁」约定同步更新（adhocWave544/adhocJobsTable524/track2Wave551 等），行级交互字面量（openDiffMenu/openRoundMenu/data-row-nav/@keydown.self）逐字存活。
- 测试与数字：Java 全量 2,049 例 0 失败 0 跳过（新增 SmartSyncServiceTest 11 / CompatMatrixV2Test 8 / XmigrateSmartSyncToolsTest 10，权限矩阵与组映射锁同步更新）；UI 全量 12,985 例全绿（新增 browserSmartSync1082 14 / xmSmartSync1082 6 / componentUpgradeAdhoc1082 11 / miniTable 12 / textInput 10）；verify-local-mcp 双通道（默认 + --allow-write）exit 0；mcp-parity（17 组/168 action）/ browser-parity（93/175/68/10）/ doc-links（28 文件）/ zero-skipped（双端 0 跳过）/ typecheck 零错误全绿。

## 1.0.81 — 2026-11-22

- MCP 客户端接入面继续扩容 24→26 品牌（CLI 26→28）：新增 Crush（Charm，`~/.config/charm/crush/config.toml` TOML——`[mcp_servers]` 段 `type`/`url`/`headers` 方言与 Codex 的 `http_headers` 差异化处理，--write 按格式先例拒绝，--local 变体 stdio TOML）与 JetBrains AI Assistant（项目级 `.idea/mcp.xml` XML、IntelliJ/GoLand/PyCharm 2025.2+、恒走 stdio 桥与 claude-desktop 同策略、env 注入、XML 值转义）；Cline/Roo Code/Kilo Code 补 Linux 候选路径（`~/.config/Code/User/globalStorage/<扩展id>/...`，installedState 多候选探测自动覆盖）；README_EN 客户端清单从落后 15 家补齐至与中文版同口径。
- verify_equivalence 聚合段页面消费补全（契约遗留缺口）：等价验证弹层新增聚合对比区（match 徽标/字段与桶数/countDiffs 差异表红显/onlyInSource·onlyInDest 分列/空桶正面态）+「聚合字段」可选输入与「带聚合重跑」次级按钮（复用既有加载/防重入/错误态链路，默认入口契约不变）；在途防重入从静默 return 改为 toast 提示；workbench 草稿读回 `"***"` 掩埋哨兵置空补数组层递归（防御性修正，勾选数组内残留清零）。
- 组件一致性三刀：naive Tooltip 主题 override 显式对齐 v-tip 气泡 token（亮色 `#f2f4f7/#4a5060`、暗色 `#172224/#a8beb8`——亮色主题一暗一亮两种气泡的分裂收敛；border 为 naive 无概念项，如实不收敛）；XmJobResumeTip 浏览器模式补路由 watch 与服务端每拍判定对称（进 /xmigrate 收起、离开重判、防重语义不变）；redactDraft 修复对象值凭据整体漏掩埋（真问题定位：嵌套明文对象值原正则不命中——改为合法 JSON 深拷贝遍历、凭据样键值无论类型一律 `"***"` 哨兵，输出恒可 parse）。
- 测试与数字：verify-mcp-cli 28 家断言（Crush TOML 方言/JetBrains XML 桥/Cline Linux 路径）；UI 定向新增 aggregation 三态/带聚合重跑/在途 toast/unmask 递归/气泡双源锚/路由对称/对象值掩埋等 13 例；五门禁+typecheck 绿；零 Java 触面（Java 2,020 沿上版）。

## 1.0.80 — 2026-11-21

- MCP 客户端接入面扩容 15→24 品牌客户端（CLI 清单 17→26）：新增 Claude Desktop（恒走 stdio 桥——其配置文件不支持远程 URL，env 注入 ESQ_MCP_URL/ESQ_MCP_TOKEN，Windows/macOS 双路径文案；文档此前只讲不配的缺口补齐）、Cline/Roo Code/Kilo Code（VS Code 插件 globalStorage 深路径，含「远程 server 默认 disabled 需手动启用」提示，安全合并写入）、Gemini CLI（httpUrl 键名方言 + gemini mcp add 命令）、GitHub Copilot CLI（copilot mcp add）、Zed（context_servers.{source:"custom",options} 嵌套形态，settings.json 手动只动该节点）、Continue（~/.continue/config.yaml YAML 片段）、Amp（amp mcp add）；CLI expandHome 支持 %APPDATA% 前缀与跨平台双候选路径探测（installedState 逐候选识别），--write 对 Claude Desktop/Zed/Continue 沿既有「格式不支持合并」先例明确拒绝；面板矩阵同批扩容（24 品牌徽标/分类/下载后缀 yml/排除表），verify-mcp-cli 冒烟 26 家断言（含 httpUrl/context_servers/stdio 桥 env/YAML 方言逐家锚）。
- MCP 面板 SSE 残留收口：服务端 /mcp/sse 已 404（单轨立法）、CLI 已拒绝 SSE，但面板仍留「SSE 兼容」toggle 指向退役端点——本批退役该 toggle（传输位与协议头两处），统一「streamable HTTP」口径；安装命令 --transport http 固定；审计页保留历史 SSE 留档筛选。
- 同步面：docs/mcp.md 三处清单（快速开始/向导矩阵/逐家写入形态总述）+README 双语客户端清单；SSE 相关 spec 锁随迁（mcpKeyPanel 两处 not.toContain 防回潮）。
- 测试与数字：verify-mcp-cli 26 家全断言绿；check-mcp-parity 客户端面（面板↔CLI 双向对齐）绿；UI 全量 1,589 文件/12,905 例全绿 0 跳过；typecheck 零错误；本批零 Java 触面（Java 全量沿 1.0.79 的 2,020 例 BUILD SUCCESS）。

## 1.0.79 — 2026-11-21

- 迁移后等价性验证 verify_equivalence（「零意外切换」收官一环，MCP 166→167 action / es_xmigrate 18→19）：双侧 `_count` 对比 + 源 `_doc` 序 id 抽样双侧 mget 后按 canonical SHA-256 前 16 hex 摘要逐 id 对比 + 可选 terms 聚合对比；`sampleFields` 投影（含点号路径，未命中字段告警）；`jobId`（复用作业登记的源/目标，owner-or-ADMIN 校验）或 `srcConnId`+`sourceIndex` 双形态；`verdict` EQUIVALENT/DIVERGENT/INCONCLUSIVE 三态诚实口径——count/样本/聚合一侧取数失败如实判 INCONCLUSIVE 不冒充比对过（三端同判）；差异清单回显 ≤20 条带截断标志；`sampleSize` 缺省 100 钳 10..500、`aggSize` 缺省 10 钳 1..50（钳制带告警，`requested` 回显钳后请求值三端同口径）；服务端 REST+MCP / 浏览器桥（jobId 形态读本机台账）/ 本地 stdio 三端同键名同语义；只读不进写/破坏性/MRTR/长任务任何清单。
- 全站原生 title 清零（零廉价原生控件收官）：新增 v-tip 全局指令（`ui/src/directives/vTip.ts` 单例浮层——300ms 显示/80ms 隐藏打闪窗口、top 优先视口翻转与水平 clamp、`.long` 320px/200px 滚动档、`--z-island` 浮岛 z 档保证 naive 模态/抽屉/ModalShell 内可见、aria-describedby 挂摘、focusin 键盘通道、Escape/任意滚动/resize 收起、reduced-motion 关过渡、触屏 pointerdown 通道、禁用控件父级代理、300ms 延迟窗口内宿主卸载守卫、单例清场后重挂）；约 100 个 .vue 文件千余处机械迁移（标签感知 codemod：静态字面量转义、动态表达式原样、>60 字符自动 long 档）+ 组件 fallthrough 清尾（n-select/n-input-number/n-checkbox/n-date-picker/n-slider/router-link/JsonArea 共 80 余处，MetaStrip 内部 tip 兜底改挂指令）；componentQualityBan1120 门禁升级为标签感知零容忍（组件声明的 title prop 合法放行）；spec 旧锚四形态全量随迁（getAttribute 属性断言/[title] 选择器/源码字面量/DOM `.title` 属性读，含行为断言浮层三要件范式：指令注册+focusin 立即显示+读 `#vt-tip`）。
- 迁移页能力栈五维补全：事件时间线单事件钻取（行展开完整 message/时间戳/level+复制）、关键字搜索（与档位芯片 AND）、JSONL 独立导出；详情深链 `?jobId=&detail=1` 自动开弹窗（作业缺失如实 toast）；速率 SparkLine 历史持久化（`xm-rate-hist-v1` 单作业 60 点环形、总键 cap 50 淘汰、删除/批量清理同步清键）；DONE 行「等价验证」弹层（verdict 三色徽标+role=status、计数对三态徽标、样本明细含截断标注、加载防重入、错误内联可复制）；迁移方案预设（调优/高级/建索引档六参数整存整取 cap 20，零连接零凭据）；diff_structure UI 化（同步行「结构对比」入口+三清单复刻浏览器端豁免口径：settings 整键/analysis 平铺前缀+嵌套组件差集/字段降级 type 未变豁免，计划外差异红显）；三步向导完成态点亮+「继续迁移数据」全链 CTA（自动 preflight 开报告）；「完成后自动等价验证」开关（默认开随草稿）+DONE 自动验证（竞态守卫防抢弹窗，消费即清）；verify 结果落事件线（浏览器 VERIFY 事件入台账环；服务端 /events 只读无写入口，降级 sessionStorage 会话稿+「本会话」徽标，不伪造持久化）；批量链「全部等价验证」（串行逐个+verdict 矩阵）；SparkLine 交互升级（scrub/点击定位「不晚于采样 ts 的最近事件」scrollIntoView+高亮一拍、粘性 pin、THROTTLE 事件插值打标）；workbench 草稿跨会话（localStorage 独立 key+redactDraft 凭据掩埋三层+旧会话稿一次性迁移+500ms 节流+「等于默认不落盘」）。
- MCP 增强与四端口径统一：es_xmigrate 组 schema 硬化（srcConnId/destConnId/sourceIndex/destIndex/jobId/sampleSize/sampleFields/aggField/aggSize/rps 十参数，sampleSize/aggSize number 型）；全组工具 annotations（readOnlyHint 仅零写组、destructiveHint 仅含破坏性 action 组、idempotentHint、openWorldHint——四 hint 静态表三端全等且 parity 含派生自检防漂移谎报）；migrate_index/cross_cloud_structure_sync prompt 升级（verify_equivalence 数据终验步骤、expectPlanDigest 执行守恒语句、destIndex 参数四端补齐、钳制值口径入文）；权限 rank3 前后端对拍清单双侧登记 verify-equivalence。
- 组件质量：三处自绘 input 升级（ClusterSwitcher 五输入 label/for+id 关联（uid 多实例安全）、ColFilterPopover 值内搜索 aria-label+焦点环补齐、GuardedActionButton aria 三件套+Enter 提交+aria-invalid 空输入不误报）；ConfirmModal 守卫输入 aria 接线对齐；Tip.vue 头注与 v-tip 承接现实对齐；XmigrateView 存储写通道单源收口（removeStoredRaw）。
- 双会话协同终局（两个会话并发推进同一批，文件所有权交错零冲突）：本批由主会话（任务池①②③④+MCP 增强+双兵蚁契约/组件审查）与接力会话（vTip 可达性 role/Escape/resize/触屏通道、MCP 四端七处口径差、diff UI+全链向导+verify 落线、任务级恢复提示 XmJobResumeTip、时间线×曲线联动、title 旧锁 48 处三波清零、S3 审查）叠加交付；合并全量后修复 spec 旧锚漏网 20 处与 Java 组清单断言 3 处。
- 测试与数字：check-mcp-parity 17 组/167 action+6 prompts+9 URIs 四端对齐（含 annotations 负控）；Java console 全量 1,981 例 0 失败 0 跳过（新增 VerifyEquivalenceTest 13 例）；UI 全量 12,904 例全绿（新增 vTip 18 例/browserVerifyEquivalence 12 例/xmVerifyEquivalence 8 例/xmPlanPresets 6 例/xmDiffStructure 6 例/xmFullChain 6 例/xmSparkScrub 9 例/xmDraftPersist 8 例/browserMcpPromptParity 3 例/colFilterFocus 等域）；verify-local-mcp 冒烟含 verify_equivalence 双形态+聚合+INCONCLUSIVE+annotations 断言；browser-parity 92/174/68/10、doc-links 28 文件、zero-skipped 双端全绿；typecheck 零错误。

## 1.0.78 — 2026-11-21

- 跨云结构同步 v3（生产→UAT 跨厂商场景的执行守恒）：sync_structure 新增 `body`（适配后建索引体预览）/`planDigest`（canonical `{settings,mappings,aliases}` 摘要，浏览器 https/localhost 走 crypto.subtle SHA-256、http 降级稳定 FNV-1a）/`destConnId` 回显；执行时携带 `expectPlanDigest` 与重算摘要不一致即 409 `PLAN_DRIFT` 拒绝（dryRun 后源结构漂移零意外执行），预览带该参明确拒绝；三端（服务端/浏览器/本地 stdio）同语义，MRTR 修法双侧收口（验签前剥 `inputResponses`/`requestState` 构造 cleanArgs，用干净 args 验签+执行，签名侧本就干净）。
- 能力对比与结构对账（sync→verify 闭环）：新增 compare_capabilities（双侧探测产出版本差 `versionGap`（major.minor 口径）/厂商切换/插件差/节点规模/分级 risks 矩阵）与 diff_structure（源 vs 目标既有索引 settings/mappings 键级差异，兼容矩阵 `expectedRemovals` 豁免计划内剔除，计划外差异进 `unexpected` 并给 `compatible` 判定，报告含 `destConnId` 回显）；diff 豁免三形态齐备——settings 整键、`index.analysis.{kind}.{name}.*` 平铺前缀、嵌套 `index.analysis` 单键（计划剔除组件呈现为整键 valueChanged，按组件级差集豁免，sync 后 verify 不误报不兼容）；settings 值比较三端统一键序无关深比较（对象值 String 化恒等导致的漏报修复）；fieldChanged 豁免补「type 未变」条件（降级又改 type 的差异仍逐项呈报）；probe 附索引画像 `index` 参数本地端补齐（sourceAliases/sourceBytes/srcShards/srcDocCount/fieldTypeCounts 五键镜像，与浏览器端/服务端同口径）。
- 运行中动态调速：跨集群迁移 RUNNING 作业 `throttle` 端点（rps docs/s，-1 恢复不限速，0/<-1 三端一致拒绝）；服务端下一批搬运生效、浏览器批粒度限速（每批读当前值，运行中改立即生效）、本地 stdio 编排内核 transferLoop 同款；THROTTLE 事件入台账；页面详情 RUNNING 行调速弹层（NInputNumber+Enter 提交）。
- 别名元数据守恒：sync_structure 随迁别名带 `filter`/`index_routing`/`search_routing`/`routing` 定义原样透传（此前浏览器/本地端只发 `{add:{index,alias}}`，带过滤条件的别名随迁后静默丢失过滤语义——MCP 契约宣称的 "filter/routing metadata preserved" 三端兑现）。
- 迁移页与重建页观测升级：Xmigrate 详情事件时间线筛选芯片（全部/门禁/错误/终态，档位自适应无命中不出）+自动滚动（数据身份守卫——同内容刷新拍新 JSON 对象引用不打扰翻历史，修复引用比较在真实轮询下恒失效把用户拽回顶部的缺陷）+跨天分组段头（吸顶+`--n-color` 容器底色不露深色块，两页孪生口径 fs-2xs/tx1）；AdhocRebuild 速率 SparkLine（60 点环形窗）+健康芯片+参数预设（ar-rebuild-presets，坏 JSON 静默降级）+ProgressTrack 统一进度条组件（scaleX 动画/indeterminate 流动/reduced-motion 退化/aria 完备，xs 档无边框等值承接旧 4px 实心）。
- 三端行为语义统一（三端契约审查十四嫌疑点逐项裁决后修复工蚁三线并行落地）：diff_structure 语义合并（expectedRemovals 三端同构 `{area,key,reason}`、mappings 比较 type/analyzer/search_analyzer/normalizer 语义属性、onlyInTarget/valueChanged 计入 unexpected、按计划降级字段豁免——compatible 判定三端同口径）；错误码三态统一（计划漂移 409 `PLAN_DRIFT`、目标缺失 404 `DEST_NOT_FOUND`、目标已存在 409 `DEST_EXISTS`）；降级回退三端归一（analyzer/search_analyzer 缺省 standard、normalizer 恒剔除属性）；vendor-private 改键归属模型（键命中厂商前缀表且目标厂商已知且不同即剔——源侧残留的跨厂商私有键不再漏剔，目标厂商未知保守不剔并逐键 warning 留反应式兜底）；参数边界矩阵统一（compare sourceIndex 可选、destConnId 三端可选缺省宿主/自动回填、diff destIndex 可选缺省与源同名、dryRun=true 携 expectPlanDigest 三端明确拒绝）；compare risks 口径统一（versionGap major.minor、vendorChanged 排除 unknown、plugin_missing 按已知组件分档 action、shard_oversize 要求数据节点>0）；TS/本地迁移建索引路径接入兼容矩阵（跨厂商 xmigrate start 不再因私有 settings 裸失败，探测/矩阵失败降级原样不阻断）；body 形态统一（settings 嵌套 `{"index":{…}}`、aliases 按 synced 口径=「将 PUT/已 PUT 的内容」）；throttle 边界统一（rps 0 与 <-1 双拒绝、THROTTLE 事件三端入台账）；降级 reason/advice 文案与触发口径统一（英文模板+厂商尾缀、plugin_install 仅实际剔除时逐插件发）。
- MCP 全链路权限口径修复（用户实报）：`es_cluster` 组 `stats`/`cat_allocation` 两个正式 action 的实现走 rawGuarded，被 RAW_SYSTEM_READ_DENY「系统管理接口」清单误伤——非 ADMIN 调用必拒且错误文案是 raw 实现细节口径，而浏览器/本地端的 es_rest GET 同路径放行，三端口径打架；核验 `/_cluster/stats`（集群级聚合：节点数/OS/JVM/FS/分片统计）与 `/_cat/allocation`（节点级磁盘/分片占用）均为纯观测聚合、不含控制面索引名与凭据，且控制台 UI 概览/健康/分片页对同角色本就展示这些数据——两路径移出 DENY 清单，专用 action 与 es_rest GET 同口径可读，守卫测试随迁并新增放行正控（EsIndexAdminRawHardenTest 56 例）。
- ResultTable 列头「排序箭头叠筛选漏斗」用户实报修复：激活箭头此前是流内元素，悬停让位内衬（34px）会把它推进漏斗的绝对定位区形成图标叠图标；改为与 ⇅ 提示同锚点（absolute right:24 垂直居中）位置恒定，激活列列名常驻让位，两表多列角标（rt/qrt-sort-ord）同轴锚定不再贴列名尾部漂移（rtSortOnAnchor 锁面含源码锚点字面+挂载态+负控）。
- MCP 编排指引：新增 cross_cloud_structure_sync 提示词（六步编排：双侧 probe→compare→dryRun 预览→确认→执行（MRTR+expectPlanDigest）→diff 验证），三端正文逐字一致；docs/mcp.md 163→166 对齐（action 表 18 个 es_xmigrate/prompt 表 6 行/本地能力描述重写）。
- 测试与数字：check-mcp-parity 17 组/166 action+6 prompts+9 URIs 四端对齐（含负控）；Java console 全量 1,968 例 0 失败 0 跳过（全 reactor clean test -DforkCount=6 CI 等价终局）（新增 CompareCapabilitiesTest/DiffStructureTest 6/StructureSyncV3Test/EnsureDestCompatMatrixTest/MigrateAdviceErrorCodesTest/XmigrateThrottleTest 等）；UI 全量 12,798 例全绿（新增 xmCapDiff/xmCompatBody/xmThrottle/xmTimelineFilter 含数据身份守卫回归锁/browserCompareDiff 含嵌套豁免锁/arPresets/arRateSpark/arTimelineDayGroup/progressTrack/rtSortOnAnchor 等 1122 批 spec）；verify-local-mcp 冒烟含 throttle 三段/嵌套 arguments MRTR 正控/digest 闭环端到端。

## 1.0.77 — 2026-11-21

- 跨集群迁移兼容矩阵（生产→UAT 跨厂商结构同步核心）：新增 probe_capabilities（MCP 162→163 action，服务端/浏览器/本地 stdio/文档四端契约逐字对齐）——探测源/目标集群厂商六档（阿里云/腾讯云/AWS/Elastic/OSS/未知，附判定依据 evidence，插件 id 与 distribution 双证据链）、版本、插件清单（跨节点聚合去重，探测失败如实标 pluginsReliable=false）、节点/数据节点拓扑；CompatMatrix 八规则主动预剔除：apack 私有设置、TTL、路由分配属性（include/exclude/require/initial_recovery 四子域精确匹配，total_shards_per_node 等跨集群设置保留）、目标缺失插件的分析组件（级联剔除引用缺失组件的自定义 analyzer、无定义直引也降级字段）、缺失 ILM 策略五类 strip，分片数/副本数/存储介质三类 advise 只建议不动数据；单条规则失败不阻断整体（per-rule 隔离+warning）。
- sync_structure v2：报告升级为 planned（预剔除计划，每刀带中文理由）/reactive（建索引报错兜底，≤20 轮旧行为保留）/aliases（别名随迁，dryRun 按计划口径、执行按事实口径，skipped+synced 恒等于源别名总数）/advice/warnings 五段；dryRun=true 零写预览（不 PUT、不写别名、MRTR 豁免仅限 dry-run），syncAliases=true 随迁源别名；三端（服务端/浏览器/本地）镜像同语义。
- 迁移页旗舰流：兼容计划预览弹层（源/目标厂商芯片对、每刀理由清单、vendor 判定依据 Tip 悬停可查）、dry-run 预览入口、别名随迁开关；批量迁移渐进提交+失败重试+前缀映射预设（writeStoredRaw 单源记忆）；详情事件时间线（筛选+新事件自动滚动+轮询拍失败保旧数据）；冲突样本游标分页拉满（服务端游标/浏览器单页双形态兼容+truncated 两端对齐）；作业右键菜单（克隆/导出快照）、迁移健康摘要、jobTracker 停滞告警（3 拍触发/恢复再停滞/终态清理）。
- 托管重建增强：重跑参数覆盖（requestsPerSecond/slices/batchSize，-1=不限速、0/负 slices 归一 auto，服务端/浏览器同口径，修复浏览器端互斥条件自指误拒）；文档数终态对账四态（MATCH/GAP/SOURCE_GONE/UNAVAILABLE，源 404 如实标「源已删，仅快照可比」）；事件时间线随重跑刷新+运行期节流静默刷新。
- MCP 编排指引：migrate_index 提示词插入结构兼容步骤（先 probe_capabilities 探测能力→sync_structure dryRun=true 预览剔除计划→确认后 dryRun=false 执行需 MRTR，别名随迁 syncAliases=true），三端正文逐字节一致；本地 stdio 编排支持 probe/dry-run 预览/别名随迁/断点台账（10 adhoc+15 xmigrate action 冒烟含 vendor 推断与 planned/reactive 两层收敛端到端）；es_xmigrate_conflicts 本地返回形态对齐服务端契约（conflicts/conflictSamples/sampleCap/note）。
- 浏览器镜像诚实度对齐：probe 补 pluginsReliable、routing 四前缀精确匹配、reactive reason 去前缀直存原始报错、版本对比警告改 major.minor 口径、evidence 统一小写、探测失败 plugins 输出 null 不塌缩为空数组；reconcile 源计数空串不再冒充 0（numOrNull）。
- 高质量组件收口：长 title 存量 13 处全量迁移 Tip 统一件（componentQualityBan 白名单归零=零容忍，dateFieldSniff 单源常量承接双页重复文案）；手搓 1024 换算 3 处退役（改直书 524288/措辞调整）；XmigrateView 分区折叠与前缀预设存储收口 writeStoredRaw 单源；AdhocRebuildView 事件线容器弹性档（max(240px,42vh)）。
- 测试与数字：check-mcp-parity 17 组/163 action 四端对齐（含负控）；Java console 全量 1,918 例 0 失败 0 跳过（新增 CompatMatrixTest 18/ProbeCapabilitiesTest 10/StructureSyncDryRunTest+AliasesTest/XmigrateEventsTest 6/XmigrateConflictsPagingTest 5/PreflightEnhanceTest 5/AdhocRebuildReconcileTest/AdhocRetryOverrideTest 等）；UI 12,708 例全绿（新增 xmCompatPlan/xmBatchProgressive/xmDetailEvents/xmConflictsPaging/xmHealthSummary/jobTrackerStall/arContextMenu/arExportSnapshot/arHealthSummary/arReconcile/arRetryOverride/arTimelineFilter/browserCompatMatrix/browserReconcile/browserSyncStructureDryRun/browserXmigrateEvents 17 个 1121 spec）；verify-local-mcp 冒烟含 probe vendor 推断与 planned/reactive 两层结构同步 dryRun 预览端到端。

## 1.0.76 — 2026-11-21

- 重建迁移群治理与可观测闭环：跨集群迁移作业历史首次可治理（REST DELETE 单删终态/按天清理 + 作业表行级删除与「清理 7 天前」入口，对齐托管重建体验）；迁移对账读面补齐（reconcile 双侧文档数比对 + conflicts 版本冲突样本环 → 详情弹窗「目标对账」区，diff=0 绿/≠0 红/取数失败中性，浏览器模式 501 诚实边界）；托管重建作业事件时间线三端落地（服务端 stageEvents 事件环封顶 200 条随阶段转移自动记录 + events REST/浏览器轮次派生/本地台账同形，详情页竖向时间线轴，GATE 事件琥珀高亮、终态按状态着色）。
- 跨集群结构同步·兼容性自适应（生产→UAT 跨厂商场景）：新增 sync_structure 能力（REST + MCP + 浏览器 + 本地四端）——拉源 settings/mapping 规范化后在目标多轮试建（≤20 轮），按 ES 报错自动剔除厂商私有 setting（unknown/private setting）、剔除不可用自定义分词组件并降级引用字段（analyzer/search_analyzer 回退 standard、normalizer 剔除），回报告逐项说明「剔了什么、为什么」（removedSettings/removedAnalysis/downgradedFields 三清单 + 双侧版本对比警告）；目标已存在 409 拒绝不覆盖。页面端在迁移页源配置区新增「同步结构到目标」入口（目标名跟随预填、报告区含继续迁移数据快捷衔接）。
- MCP 三端增强（17 组 / 156→162 action）：es_xmigrate 组 +connect_check/resolve_preview/dest_indices/delete_jobs/sync_structure（13→14）、es_adhoc_rebuild 组 +events（9→10）。本地 Node stdio MCP 从「编排类 9/9 诚实报错」升级为真实编排内核：scroll+bulk 搬运（409 冲突样本环）、断点台账（~/.esquerystudio/local-mcp/jobs.json，重启标 INTERRUPTED）、托管重建建目标/确认门/别名切换保序/可选删源、迁移探测/续跑/对账全链，写操作仍需 --allow-write。README/architecture 文档数字随批对齐（16 组/136 → 17 组/161→162）。
- 纯前端模式迁移搬运升级：sliced scroll 并行搬运（上限 4 路，台账 500ms 节流合并写）、preflight 双侧检查（源/目标 health 与文档数分片数，字段口径对齐服务端）、resume 从已迁移基线续扫（bulk 改 create 语义使 409 跳过真实生效）；修正 resume 后 hostCall 空引用。browserApi 响应体构造修复（204/205/304 携带 "null" 字符串会在标准 fetch 构造器抛错）。
- 高质量组件清零续章：任务树行勾选（render 函数原生 checkbox→NCheckbox 受控）、MCP 工具试运行参数数字输入（原生 number→NInputNumber 整数/浮点档）、伪链接两处（javascript:void 0/#→role=link 键盘可达）、孤儿 ProgressBar 组件退役（零引用确认后删除）、原生 title 长文本继续迁移 Tip 统一件（任务树 9 处全量/设置网格 3 处/MCP 面板与结果表降级档，componentQualityBan 门禁快照归零新增）；legacy 重建死客户端面退役（api.rebuildEmpty/api.status 全站零调用整条移除，spec 锁反转防回潮）。
- 测试与数字：check-mcp-parity 17 组/162 action 三端+文档对齐（含负控）；Java console 全量 1,852 例 0 失败 0 跳过（新增 StructureSyncServiceTest 13 例/XmigrateSyncStructureToolsTest 8 例/XmigrateGovernance 与事件环与治理端点等）；UI 12,615 例全绿（新增 xmigrateGovernance 9/adhocEventsTimeline 4/xmigrateStructureSync 9/browserMcp+5/browserXmigrate+4 等）；verify-local-mcp 冒烟含三轮自适应剔除收敛端到端。

## 1.0.75 — 2026-11-20

- MCP 辅助工具扩展（AuxTools 域）与浏览器镜像同步；结果表格渐进渲染升级（useRenderMore 收口、ResultTable/QueryResultTable 统一形态）；直方图与托管重建/REST/SQL/DSL 多视图打磨；工作台视图对齐与结果陈旧态提示（useResultStale）落地。
- 测试与数字：verify 系脚本（server/cli/local）三链冒烟齐备。

## 1.0.74 — 2026-11-20

- MCP 治理强化：工具单轨制校验收口、MCP key 管理面（McpKeyController 与管理测试域）、迁移对账工具（ReconcileTools）；新增 verify-server-mcp / verify-mcp-cli 验证脚本，本地/服务端/CLI 三验证链齐备；整体瘦身（净删约 380 行）。

## 1.0.73 — 2026-11-20

- 迁移数据完整性修复：极速模式 bulk 计数虚报（成功条数改按响应聚合如实统计）与 refresh 静默吞异常两缺陷修复，异常不再被吞、计数不再虚高。
- 迁移体验全面强化：迁移 UX 全量打磨、作业回放、启动门与导出、源目标选择、作业列表生成等一批能力落地（xmigrateUx/Replay/GateExport/SourceTarget/JobsGen 测试域同批落位）。

## 1.0.72 — 2026-11-19

- 托管重建历史作业回读补全（自洽续章）：持久化 payload 本就保存完整 toMap 快照，但回读实现只挑状态字段——宿主重启后历史作业在列表/详情里逻辑名空、计数与耗时缺席。回读现经展示字段覆盖层（逻辑名/策略/源目标物理名/源目标文档数/进度三字段/耗时/轮次/收尾报告/失败样本等 22 键白名单）叠上快照真值，纯查询视图零行为语义；Es/Jdbc 双档同口径。连带修复 memberAliases 探测失败日志缺异常尾参（静默降级面留堆栈守卫）。
- 测试与数字：Java 全模块 1,770 例全绿（+5）。

## 1.0.71 — 2026-11-19

- 托管重建「别名链安全」自洽闭环（QA 实报事故驱动：直连重建删除源物理索引时，连带断开了它作为唯一成员的业务别名，业务查询 404）：**探测结果卡新增「所属别名」行**——所选物理索引挂在哪些别名下一目了然，是其他别名成员且非别名形态时红字警示「直连重建会删除它并断开这些别名，业务会 404」，别名 chip 可点一键转换（输入名换成该别名并自动重探，切换形态变原子零窗口）；**启动硬拒兜底**——服务端 start 在直连分支实时反查源物理的别名成员（不采信探测时点结果），非空即拒绝并指路「请改用别名名作为重建入口」，反查失败 fail-closed 同样拒绝；浏览器端逐字同款。别名模式（write-index 原子切换）不受影响。
- 测试与数字：前端 1,532 个文件 / 12,358 例全绿（+5），Java adhoc 域 124 例全绿（+5），零跳过。

## 1.0.70 — 2026-11-19

- 全站「廉价组件」清零批（用户点名弹窗与下拉）：**64 处原生 `<select>`（34 文件）全部升档 NSelect**（naive-ui，深色主题全局承托、键盘/焦点语义内建；含 DevTools 原生 select 伪装 ghost 按钮的廉价件、10+ 页消费的 AutoRefreshSelect 统一件——对外契约零变化）；**14 处原生 `datalist` 全部退役**（值建议位升 SuggestInput/usePopupList combobox，可输可选语义保留——「从集群复刻」弹窗内与 NSelect 并存的双范式、审计三筛、分词实验室四清单、MCP 面板三处、构建器算子位）；原生 confirm/alert/prompt/dialog 此前已零存活。
- 校验报告区去廉价化重设计（用户截图点名）：托管重建审编步报告头手写 ✔/✘ 混排退役 → StatusPill 主徽章 + 错误/警告/建议三色计数 pill（0 值档不渲染）；错误码/路径/修复目标键全部 `<code>` chip 化（键名与建议值从 title 悬停上屏可见——「一键补充 max_ngram_diff=39」一目了然）；severity 徽章列定宽收齐、正文列 min-width 栅格修复（长 mono 路径 anywhere 换行不再跨列）；两页（托管重建/配置校验）双轨形态统一。
- 行内 code 全局统一 chip 档（theme.css）：四页各自私造的四种底/内距皮退役，更多裸奔位点（taskId/语法速查/权限信息）自动吃全局档——mono 长串与中文散文混排从此有界可辨。
- 手搓弹窗迁精致壳：MappingDesigner 与 Plugins 两处自研 modal（无阴影/无过渡的「纸片感」）迁 ModalShell（teleport+过渡+blur 遮罩+动态 z-index 治理）。
- 升档连带修复 3 处产品缺陷：值 chip「回车添加」在零候选环境被吞（Enter 分支显式化）；查询树重扫仍按原生 select API 读已升档算子位（TypeError 中断整条链路，改读回显文本）；7 处右键排除判定不含 NSelect 根（下拉区右键误弹行菜单，排除集统一补 `.n-select`）。
- 细节噪音收口：SideNav 等图标线宽五档分裂归一（统一默认 2）；同语义图标尺寸混用档收敛。
- 测试与数字：前端 1,532 个文件 / 12,353 例全绿（+19），零跳过。

## 1.0.69 — 2026-11-19

- 校验报告新增「一键补充」（ADD_SETTING）：dry-run 对 ngram diff 等 index 级限制报错时（ES 错误文本自带 `This limit can be set by changing the [index.max_ngram_diff]` 指路），解析出缺失键名与实际差值生成机器可执行修复动作，审编步与配置校验页报告行渲染「一键补充」按钮，确认门后写入 settings（已有键按原书写形态覆盖、新键入 index 嵌套，纯数字值写数字）；服务端/浏览器端同口径。典型场景：粘贴期望配置整体替换 settings 时源索引的治理键被静默丢弃——此前用户被 ERROR 卡死且无路可修，现在点一下即通。
- 托管重建目标名剥净历史代后缀：源索引是历史重建产物（`..._adhoc_yyyyMMddHHmmss`）时，建议名先剥净旧 `_adhoc_` 后缀再拼新时间戳——不再每重建一代叠一层（实测出现 `..._adhoc_20260806134223_adhoc_20261119161520` 双层叠加，多代后逼近 255 上限且不可读）；服务端 suggestDest 与浏览器端同口径。
- 测试与数字：前端 1,530 个文件 / 12,334 例全绿（+12），Java 全模块 1,764 例全绿（+4），零跳过。

## 1.0.68 — 2026-11-19

- 托管重建「诚实反馈与危险操作收口」：确认预览步接入目标磁盘预估（复用 `/cluster/reindex-preview` 三端同构端点，按源物理名异步拉取，同源缓存、失败静默整行不渲染不播报，「再来一次」清场连带失效缓存）；别名切换确认门补位——未勾删除旧索引时同样先过 warn 门（此前零确认直接翻写入路由），勾删除的 critical 门守卫对象改用将被物理删除的 `sourcePhysical`（此前手输的是逻辑名，别名≠物理名时确认形同虚设）；中止确认去掉「本次会话不再询问」（删半成品索引属破坏性动作）。监控与作业表可读性：失败原因友好化（完整原文可复制）、终态耗时冻结不再走字、类型风险计数给截断前真实总数、strategy 列中文、作业清单拉取失败改错误卡+就地重试（不再整卡消隐）；MANUAL 直切隐藏无意义输入、INCREMENTAL 禁用给现场原因、追平缓冲补语义提示；顶栏徽标与实时大屏消费运行态真实进度百分比（旧后端/终态不冒充）；零剔除提示改 target-aware 口径（旧「恒定作用于宿主集群」在连接目标下误导核对方向）。
- 托管重建执行调优参数面：`start` 新增 `requestsPerSecond`（限流，-1/缺省不限，0 拒绝）与 `slices`（auto/≥1 整数），全量 reindex 走 typed API、追平轮走 body 顶级键，大索引重建可限速护集群；向导追平策略步内新增执行参数区（草稿化、即时校验、确认预览回显、缺省不发键）。
- reindex 失败文档样本透出：任务收尾轮经低层 `_tasks` 补采 `response.failures`（前 10 条 `{type,reason,index,id}`，RHLC typed client 丢弃该节点的限制绕开），随作业快照透出到监控步（缺席不渲染，≥6 条折叠）。
- 宿主重启孤儿作业收养：作业清单/详情查询时把「持久化快照 RUNNING 且本实例内存缺席」的作业标 FAILED 并写明中断阶段与处置建议（懒收养避开启动窗口；快照携带实例标识——多实例共享控制集群 store 拓扑下外来实例的活作业不误杀，宁可遗留陈旧态交运维按实例判断）。
- 浏览器模式与服务端语义对齐：目标名 `_adhoc_` 同构；别名切换改 write-index 原子双 add（旧索引保留别名内只读，不再被移出）；中止保留目标索引供诊断；INCREMENTAL 追平轮全量移植（覆盖式 range reindex ≤3 轮、created+updated<50 收敛、切换后终追任务 `op_type=create` 异步收尾、确认门移至追平收敛后）；MANUAL 给回补 DSL 建议；执行参数透传；中止终追期间可取消且收尾不覆写已中止状态。
- 托管重建接入 MCP 工具面：新增第 16 个 action 组 `es_adhoc_rebuild`（prepare/start/status/abort/confirm_switch/jobs 六动作，136 工具），三端四面逐字对齐；写动作进 WRITE/DESTRUCTIVE/MRTR 确认门三清单，页面键挂 `adhoc-rebuild`；浏览器桥经既有本地实现直达，本地 stdio 诚实降级提示需服务端控制台；fail-fast 与目标过滤两例行为护栏入测。
- 新增《重建与迁移选型指南》（`docs/rebuild-guide.md`）：托管重建 / Reindex 高级 / Reindex 预估 / 跨集群迁移四页的决策表、能力对照与重叠取舍，README 与文档地图挂链。
- 测试与数字：前端 1,529 个文件 / 12,322 例全绿（+36），Java 全模块 1,760 例全绿（+25），零跳过；MCP parity 16 组 / 136 工具对齐。

## 1.0.67 — 2026-11-18

- 修复「从生产拷贝索引结构校验失败」三个根因：草稿凭据掩码正则误伤 `tokenizer`/`token_chars` 家族键（值被掩成 `***` 落盘、恢复后污染校验与建索引，观测环脱敏同口径豁免）；GET `_settings` 原样粘贴带来的系统只读键（uuid/creation_date/provided_name/version/routing 等 8 类头键）与显式重置的 null 值键未随归一化剥离（原样建索引被目标集群拒 `unknown setting`），现与自动取源路径的清理清单对齐、以 INFO 标注透出；Dry-run 错误消息解析在 reason 内层 `]` 处截断（`unknown setting [index.xxx` 缺右括号），改为段尾判定后完整透出。
- 新增「从集群复刻」：托管重建审编步选连接中心已存档案 + 源集群索引清单点选（`connect-check` 拉取、datalist 原生补全、失败手输兜底），一键拉取白名单精选 settings（插件 analyzer 组件名按源集群 `_nodes/analysis` 还原）与 mapping 拆填审编框；浏览器模式补 fetch-config 的 connId 档案解析（本机档案库取凭据，档案不存在 404 不回落当前激活档案），迁移页浏览器模式同款缺口一并修复。
- 新增校验报告「一键移除」：issue 携带机器可执行修复动作 `REMOVE_SETTING`（L1 `UNKNOWN_SETTING_KEY` 与 L2 dry-run `unknown setting [index.xxx]` 两产生点，服务端/浏览器端同口径），审编步与配置校验页报告行渲染按钮，确认门后 `removeSettingKey` 共享内核三形态删键（顶层平铺 / `index.` 前缀 / index 嵌套清空父），取消或键已不在都如实反馈。
- 测试与数字：前端 1,527 个文件 / 12,286 例全绿（+24），Java 全模块 1,735 例全绿（+13），零跳过。

## 1.0.66 — 2026-11-17

- 文档整合：integration 目录的实体写法 / 自动登记 / 冲突转 Adhoc 三篇合一为 `mapping.md`（内容原样迁移，标题层级重排）；MCP 快速开始并入 `mcp.md` 的「快速开始」章节；docs 从 19 篇收敛到 15 篇，全部索引、产品内集成指南与契约测试同步。

## 1.0.65 — 2026-11-16

- 宿主冲突收敛：`spring-boot-starter-web`/`-aop` 依赖改 `optional`（宿主自带才启用，不再传递强加）；三个 Web 组件（静态资源守卫、期望状态控制器、控制台模式配置）加 `@ConditionalOnWebApplication(SERVLET)` 守卫，非 Web 宿主零装配；写重试切面加 `@ConditionalOnClass` 守卫与 `esquerystudio.elasticsearch.write-retry-aspect-enabled` 开关，栈契约校验加 `stack-contract-enabled` 开关（默认全开，行为不变）。
- 测试整合：23 个编号测试文件合并为 5 个（JUnit `Enclosed` 套件，嵌套类各自独立 fixture）；重建锁巨类按「失锁防护 / 禁用降级」语义拆分。测试总数前后对账一致，零跳过。
- 提速：重建锁确认轮询间隔改为构造注入（失锁测试用例 10.4s → 0.34s，生产默认 1s 不变）；Surefire `forkCount=6`；UI 并行分片 8 → 16（按核数 60% 自适应）；CI 移除冗余步骤并改浅克隆，全流水线约 4 分钟。
- 清理与修复：移除历史探针与社区发帖物料；quickstart 与配置参考中的死前缀 `es: rebuild:` 修正为真实绑定 `esquerystudio.elasticsearch`；重复图片去重；开发依赖链 67 处 semver 内安全升级（生产依赖零漏洞）。

## 1.0.64 — 2026-11-12

- 密钥页顶部收口：两段安全说明合并为一行；7 天用量账本高度 74→46px、内边距和日期字号收紧，标题/统计/筛选仍保持同一视觉节奏，顶部不再喧宾夺主。
- 修复 MCP 筛选下拉的双重边框：去掉 n-select 根节点的内衬 padding 与 `.n-base-selection__border` 内框，只保留一层 30px 外框；搜索框同步去掉多余阴影。

## 1.0.63 — 2026-11-12

- 整体视觉验收收口：390 客户端矩阵的「CodeBuddy Code CLI / 通用远程 MCP」不再省略号截断，允许两行完整显示；审计页 390 的最后一张 KPI 卡自动整行铺满，并在表格上方显示「左右滑动查看全部 9 列」提示；1440/1024/390 全 tab 均无页面横向溢出。

## 1.0.62 — 2026-11-12

- Key Inspector 改为四个 tab：概览（动作/工具组/连接/可写连接统计 + 14 天请求 + 生命周期）、范围（15 组工具网格 + 连接权限）、调用（工具计数 + 最近调用）、记录（管理记录），不再把七段内容纵向堆在窄栏里。
- 桌面端检查器最小宽度从 330px 提升到 560px；390 窄屏统计卡两列、tab 仍保持四枚可点；tab 支持 ←/→/Home/End 键切换并移动焦点。

## 1.0.61 — 2026-11-12

- MCP 工具目录的「资源与提示词」补齐 MCP App：列表首位展示 `ui://esquerystudio/tool-console`（App 徽标、可点击读取原始 HTML），资源计数更新为 10 个（9 个只读资源 + 1 个 MCP App），与服务端/浏览器/本地 stdio 的 `resources/list` 对齐。
- 测试零跳过：Sdes 双版本对照 jar 由 `maven-dependency-plugin` 固定复制到 `target/sdes-alt`，demo-host 资产契约自适应定位仓库源码，构建产物契约缺产物即失败；新增 `scripts/check-zero-skipped.mjs` 阻断 Assume/@Ignore/skipIf，全量 Java 与 UI 均为 0 skipped。

## 1.0.60 — 2026-11-12

- MCP MRTR（multi round-trip requests / `input_required`）在服务端、浏览器桥、本地 stdio 三端落地：声明 `elicitation` 的 2026 客户端调用 `es_delete_by_query` / `es_delete_index` / `es_delete_doc` / `es_delete_data_stream` / 非 GET·HEAD 的 `es_rest` 时先返回 `input_required`，确认后带 `inputResponses` + `requestState` 重试才执行；拒绝执行返回 cancelled。
- 服务端 `requestState` 使用 HMAC-SHA256 签名并绑定工具名 + 规范化参数摘要 + 5 分钟有效期；浏览器/本地 Node 使用内存一次性状态并在过期时回收，篡改或重放状态直接拒绝。
- 三端契约测试与 `verify-local-mcp` 覆盖：未声明确认能力的旧客户端保持原行为，确认前不执行写操作，拒绝/篡改状态不执行。

## 1.0.59 — 2026-11-12

- Key Inspector 的 15 个工具组改为对齐网格（1440/1024 为多列，≤600 回退为紧凑芯片），组名与动作数/写动作数左右对齐，不再呈现参差换行。
- Inspector 内的连接权限、工具调用、最近调用列表取消 96px 内层滚动，改由右侧检查器整体滚动，消除被裁掉半行的芯片和双滚动条。

## 1.0.58 — 2026-11-12

- Key Inspector 的「工具范围」改为按 15 个 action 组默认汇总，每组显示动作数与写动作数；130 个细粒度动作折叠进「查看全部 130 个动作」，不再用 96px 滚动区铺满工具墙，也不会出现被裁掉半行的芯片。
- 组芯片保留写动作提示（`写N`），危险动作仍只在展开后的完整清单中以红色标注；1440 / 1024 / 390 三档无横向溢出，窄屏组芯片自然换行。

## 1.0.57 — 2026-11-11

- MCP Apps 扩展（`io.modelcontextprotocol/ui`）在服务端、浏览器桥与本地 stdio 三端落地：`resources/list` 暴露 `ui://esquerystudio/tool-console`（`text/html;profile=mcp-app`，带 `_meta.ui.csp` / `prefersBorder`），15 个 action 工具的 `_meta.ui.resourceUri` 绑定该资源；`capabilities.extensions` 同时声明 Tasks 与 Apps。
- 资源目录更新为 10 个（9 个只读资源 + 1 个 MCP App）；面板、协议基线、`docs/mcp.md` 与文档 SVG 同步计数。
- 三端补充 Apps 契约测试：能力声明、App 资源读取、每个 action 工具的资源绑定；`verify-local-mcp` 冒烟同步覆盖 `ui://` 资源。

## 1.0.56 — 2026-11-11

- MCP 控制台紧凑排版：收紧页头标题、Tab、信号条、卡片内衬、模式表行高、客户端步骤条、密钥空态与体检段间距；桌面与 390 窄屏均无横向溢出。
- `server/discover` 在服务端 / 浏览器桥 / 本地 stdio 三种模式统一返回 `serverInfo`；补充五版本、四传输与核心 tools/resources/prompts/completion 的协议覆盖矩阵；已实现 Tasks 扩展（显式 opt-in、tasks/get/update/cancel）；MCP Apps/MRTR/subscriptions 未声明。
- MCP 接入管理页升级为权限链路控制台：客户端 / 传输 / 凭证 / 连接范围 / 审计五段可点击，连接体检展示真实协议、工具数、资源数与耗时，首把密钥提供三档用途预设，客户端配置可一键测试，审计支持密钥/时间筛选、实时刷新与排障包复制。
- MCP 签发范围逐连接对齐：服务端返回每个连接真正可写的 `writeTools` / `writePages`，前端只为可写连接渲染写勾选；写工具无连接覆盖时直接阻止提交。普通用户的生产只读连接不再显示写控件，ADMIN 代签按目标用户实际角色与页面授权收窄。
- 修复审计表旧列表样式把 `tr` 设为 flex 导致表头与单元格错位的问题；审计表恢复标准 table-row 对齐，并在窄屏保留可横向滚动的完整列。

## 初版（滚动更新）— 2026-11-09

首个公开版本：为 Spring Boot 而生的 Elasticsearch 查询工作台。六种查询模式共用一个现场，同一套 Vue 控制台同时运行在 Spring Boot 服务端与 Chrome MV3 扩展浏览器模式。

### 查询工作台

- 六模式同页：DSL 构建器、ES-SQL、Lucene、查询沙盒、PIT 深分页与 SQL ⇄ DSL 语法桥；条件树、JSON、结果、直方图、历史与草稿不丢。
- mapping 感知补全、值枚举与语义 lint：字段类型、`text` / `keyword` 子字段、分词器、日期格式与可排序性都来自实时索引。
- 树 ⇄ 文本双向同步，含未知子句原文回退与嵌套 `bool`；一边无法结构化时不静默丢内容。
- 跨模式历史、收藏、草稿与可分享的 base64 DSL 深链。
- 结果面：表格 / JSON / Tree / 卡片视图、直方图、`took` / `_shards` / `totalGte` 诚实展示，CSV / Markdown / XLSX / NDJSON 导出。
- 相关性实验室：打分解剖（BM25 因子树）、排名侦探、查询 X 光、子句命中矩阵、Boost 调参、Profile 火焰图。
- SQL 控制台默认严格模式：数组字段不再被静默压成首值；宽容模式显式开启并标注「数组/多值字段只显示首值」；SQL 结果列保持原始值，数组以 JSON 展示，long / boolean 不再被值推断改写成 `410.0s` / `0%`。

### Chrome 扩展 / 浏览器模式

- 同一套 Vue 52 页控制台，在扩展内以 `browser` 构建直连 Elasticsearch；服务端模式与浏览器模式只切换 transport。
- 多个本机连接档案与顶栏切换，BASIC / API Key 认证，保存前真实 `ConnHealth` 探活；旧单档存储自动迁移。
- 索引 / Mapping / Setting / 别名 / 模板、快照 / ILM / SLM / Watcher、任务 / 节点 / REST / SQL / PIT / Reindex / Bulk、托管重建与跨集群迁移（客户端 scroll + bulk）均可用。
- 本机监控（IndexedDB 采样 + service worker 全档采样，关闭标签页后仍为每条连接写集群 / 每节点 / Top 索引行；受限账号只硬依赖集群健康，节点/索引明细失败时降级为空而不是把整条采样标红；关闭标签页后仍做阈值告警判定；监控环形保留 60k 行，覆盖 7 天窗口）、本机告警、操作审计（20k 行上限）、配置校验（L1 + temp-index dry-run）、配置漂移本机基线与系统索引本机作业锁。
- 浏览器模式的设置影响预估与护栏执行：本机 ES 7.10 DYNAMIC / STATIC / ILLEGAL 分类、L1 值校验、静态重建预估、页面内 confirmToken、真实 `PUT /{index}/_settings` 与本地 `GUARDED_ACTION` 审计。
- 首次启动只挂载一个浏览器连接对话框；地址 / 密钥错误留在对话框并显示真实错误，不再三套全屏引导同时出现。
- 诚实的边界：没有跨实例分布式锁与代码 provider，跨集群迁移在关闭标签页后需显式恢复，监控与审计只覆盖本机，不伪造离线历史。

### MCP 接入

- 服务端模式提供 `POST /mcp` JSON-RPC 2.0 端点（服务级 Bearer token，默认关闭；同时受 `web-enabled` 约束）与 `mcp/esquerystudio-mcp-stdio.mjs` stdio 桥，支持 Claude Desktop / Cursor 等 MCP 客户端。
- 服务端 MCP API key 管理：按登录人/角色签发与撤销、SHA-256 摘要存储、连接集合、**连接级 read/write（`connectionPermissions`，一把 key 可 QA/UAT 可写、生产只读）**、工具白名单、每分钟频率、日/月配额、有效期；发版后在面板/API 实时签发/编辑、立即生效、无需重启或改配置；`console.store=jdbc` 时落宿主 `esquerystudio_mcp_key` 表（自动补列迁移），`control-es` 时落控制集群索引，宿主可替换 `McpKeyStore` SPI（旧实现无覆盖时明确失败，不静默丢权限）；控制台 **Dev Tools → MCP → 密钥与用量** 提供管理面与用量视图，非 ADMIN 只能管理本人 key 且受页面授权收窄。
- 浏览器模式在页面内安装 `window.ESQueryStudioMCP`，页面内 AI / Agent 可直接处理 `initialize`、`tools/list`、`tools/call`；外部进程客户端不能直连浏览器标签页，HTTP key/限流只在服务端模式生效，边界与替代路径见 `docs/mcp.md`。
- 新增本地 Node MCP（`mcp/esquerystudio-local-mcp.mjs`）：Node 18+、无第三方依赖、stdio，支持多连接配置与 `es_list_connections`；可 `npm install -g .` 安装为 `esquerystudio-mcp` 命令，浏览器 MCP 面板可导出本机连接配置；本地 Claude Desktop / Cursor 不需要 Spring Boot 或浏览器即可直连 ES，写工具默认关闭，需 `--allow-write`。
- 支持 **MCP 2026-07-28**（最新稳定版，stateless `server/discover` + 缓存提示）并兼容 2025-11-25 / 2025-06-18 / 2025-03-26 / 2024-11-05 `initialize`；`tools/list`、`resources/list`、`resources/read`、`prompts/list` 统一返回 `ttlMs` 与 `cacheScope`。
- 客户端工具面为 15 个 action 型工具（内部保留 130 个细粒度兼容实现）+ 9 个只读资源 + 5 个引导提示词契约：连接发现、索引/mapping/文档/计数/DSL/SQL/explain、索引生命周期（建/删索引、mapping、settings、别名、rollover、merge、模板、数据流、克隆/收缩/拆分、Transform 生命周期）、批量 update/delete/reindex、分词配置/同义词/查询校验/词频取证、集群设置/reroute、分片诊断、节点/热点线程/插件/Watcher、快照/ILM/SLM、脚本、ingest pipeline 生命周期、文档写入、原始 REST 透传；`es_rest` 按“方法 + 路径”精确分类，POST `_search` / `_msearch` / `_count` / `_mget` / `_sql` / `_field_caps` 等查询不需要 write，未知 POST 与写 API fail-closed；浏览器/本地 Node 采用同一分类。key 用量额外持久化近 31 天 UTC 每日请求数（ES 与 JDBC 存储同契约），管理面展示近 7 天账本、近 14 天趋势并可导出 CSV。
- ES 6 / 7 / 8 / 9 兼容：服务端沿用 `EsIndexAdmin` 版本感知路径；本地 Node 探测版本并对 6.x SQL/explain/update typed 路由回退，7/8/9 使用 typeless；`es_rest` 跨版本逃生。
- 客户端接入向导覆盖 Claude Code、Cursor、CodeBuddy Code CLI、ZCode、TRAE、VS Code、Windsurf、Codex、DeepSeek Harness、OpenCode、Pi、Cherry Studio、Qoder、WorkBuddy、Antigravity 与通用 HTTP / stdio / 本地 Node；面板以客户端标签行展示，可复制或下载配置。`mcp/esquerystudio-mcp-cli.mjs` 提供 `list` / `detect --json` / `config` / `install`：Cursor / VS Code / Windsurf / OpenCode / Qoder / TRAE / CodeBuddy / ZCode / WorkBuddy / Pi / Antigravity 安全合并写入，Claude Code 输出 `.mcp.json` 与 `claude mcp add` 命令，Codex 输出官方 `~/.codex/config.toml` TOML，不覆盖已有服务器；`detect --json` 逐家回报 CLI 在 PATH（`commandFound`）、官方配置路径（`configFound`）、配置里是否已有 `esquerystudio`（`installed`，读不懂为 `null`），`install --local` 可把客户端直接接到本机 Node stdio 桥。
- 权限一致性：系统管理工具（Transform / Watch / SLM / Snapshot repository / Ingest pipeline / `es_cluster_state`）在工具目录、签发清单和执行面统一限定 ADMIN 角色；ADMIN 代签低角色 key 时同样不能勾选这些工具，避免“签发成功但永远不会下发”的漏权快照；工具目录以「仅 ADMIN」标签显式标注。`es_rest` 的 `readOnlyHint` 固定为 `false`（动态读写、`destructiveHint: true`），写-only key 也可签发并使用原始 REST 写路径。使用 API key 的 `GET /mcp` 服务卡会返回 `role`、`connections`、`permissions`、`connectionPermissions`，Agent 首次连接即可读取真实读写范围。每次 MCP JSON-RPC 调用留档 `method`/`tool`/`requestId`/`ip`/`remoteIp`/`ua`/`http`/`ok`/`ms`，key 持久化最近 100 条并在服务端输出 `[mcp-call]` 日志，便于按调用方 IP 定位；认证/鉴权失败输出 `[mcp-denied]`（状态码/code/命中 key 前缀/requestId/IP/HTTP 方法路径/UA），响应头统一回写 `X-Request-Id` 供前后端关联排查。
- 传输兼容：除 Streamable HTTP（`POST /mcp` + `GET /mcp` 服务卡）外，新增旧版 HTTP+SSE 兼容端点 `GET /mcp/sse` + `POST /mcp/message?sessionId=...`；`GET /mcp` 在 `Accept: text/event-stream` 时自动切换事件流。SSE 每条 POST 都重新认证，权限不会因长连接固化；WorkBuddy / 早期 SDK 选择 SSE 时可直接接入。
- 工具分组：客户端 tools/list 返回 15 个 action 型工具，覆盖 130 个细粒度操作；旧细粒度工具名仍可直接调用。签发面板保留 130 个兼容动作白名单与四档工具包，默认 32 个核心查询动作；分组后客户端不再一次加载 130 个工具。
- CI 依赖源：`ui/package-lock.json` 的 tarball 统一指向 `registry.npmjs.org`，避免 npmmirror 单个包表缺失导致 CI/Release 全量失败（环境故障，不是代码失败）。
- 工具目录分组视图：MCP「接入与工具」默认展示 15 个 action 组及 action→legacy 映射，点击 action 直接带入细粒度试跑；「细粒度兼容（130）」保留完整旧目录。分组目录按组折叠，默认仅展开首组，搜索或权限筛选自动展开命中分组，440px 内可直接看到全部 15 个组名，不再为 130 个 action 拉出数千像素长滚动。
- 工具筛选窄档：权限类型下拉在 1440/768/390 三个宽度都完整显示「全部权限 / 仅 ADMIN」，不再出现「全部…」截断；390px 下筛选行与 action 按钮保持单列可点。
- CLI 帮助：`esquerystudio-mcp-cli --help` 明确列出 `--transport http|sse` 与 WorkBuddy SSE 示例；`install/config` 的 `--transport sse` 与 `--local` 互斥说明同步到帮助文本。
- 密钥页交互重塑：密钥从横向窄表改为卡片台账，每把 key 直接显示状态、角色、归属、连接/工具范围、日/月用量与最近使用；`复制前缀` 一键复制并显示真实结果，`审计 / 详情 / 更多` 分组动作不再被表格右缘裁切；`更多` 提供编辑、轮换（明确旧 key 立即失效）、撤销、精简和以此为模板签发；编辑/克隆会自动滚回表单并聚焦名称。
- 完整 key 复制修复：签发与轮换改为一次性明文弹窗，自动聚焦「复制 key」，支持全选、下载 `.env` 与可粘贴客户端配置；弹窗不可被 Esc/遮罩误关。全站复制改走 `copyText` 三层管线（Clipboard API → copy 事件权威写入 → 焦点门），修复 HTTP 非安全上下文（如 QuoteHub 内网 IP）下 `navigator.clipboard` 不存在导致「点了复制没反应」的实报；失败时会全选 key 并提示 Ctrl+C。
- WorkBuddy / 客户端接入排障：接入页新增「连不上？先核对三件事」——完整端点必须含宿主 context-path（如 `/quotehub/mcp`）、`Unexpected token '<'` 表示打到了网页/404、`MCP_KEY_REVOKED` 表示旧 key 已撤销/轮换；补充 WorkBuddy `~/.workbuddy/mcp.json` 的 `type: "http"` 示例。`[mcp-denied]` 日志新增命中的 key 前缀与 HTTP 方法/路径，后端可直接定位「谁还在用旧 key」。
- 托管重建目标名修复：向导不再复用 sessionStorage 中上一轮/上一索引的 `*_adhoc_<时间戳>` 目标名（实报恢复到 9 天前的名字导致撞名）；进入向导或切换源索引即清空目标名，由本次 prepare 重新生成；服务端建议名遇到已存在索引/别名时自动顺延 `_2`，并在前端新增回归测试。
- 工具试跑 action 视图：试跑区可勾选「以 action 组调用（客户端视图）」，用 legacy schema 填参但真实发送 `es_indices` + `action=create` 形态；面板会显示将要调用的组/action，验证客户端真实路径。
- 签发 API 兼容 action 组名：`allowedTools` 可直接传 `es_indices`、`es_documents` 等非同名组，服务端展开为该组 legacy action 后仍逐项校验权限；同名 `es_search`/`es_sql`/`es_rest` 保持 legacy 语义。
- 密钥签发分组视图：MCP 面板默认按 15 个 action 组展示，action 勾选仍落到 legacy 白名单；「显示 130 个兼容细粒度工具」保留高级排障入口，默认不再铺 130 个复选框。
- 调用留档细化：分组调用在 `tool` 字段记录 `组:action`（如 `es_indices:create`），服务端 `[mcp-call]`、key `recentCalls`、浏览器/本地 `recentCalls` 同口径；权限仍按 legacy 工具名判定。
- 推荐工具按凭证收敛：`GET /mcp`、`server/discover`、`initialize` 的 `recommendedTools` 与 `maxRecommendedTools` 不再对受限 key 固定返回 15 组，只列其 `allowedTools` 命中的组（服务 token 仍为 15 组）；客户端预载不会先撞未授权组。`allowedTools` 传 action 组名时仍逐项校验读写权限，组内含写 action 而 key 无 write 会明确拒绝，避免静默漏发。
- 代签权限 fail-closed：宿主未接入 `McpKeyOwnerResolver` 时，ADMIN 代签他人 key 只能签发 VIEWER 只读 key；请求写权限或更高角色一律 403，不再信任请求体自报角色。修复了宿主委托身份下 VIEWER key 可携带 `connectionPermissions: write` 的越权口子；已撤销存量 `VIEWER + write` 测试 key。自动配置现在优先消费宿主 `McpKeyOwnerResolver` bean（回落内置用户目录）；QuoteHub 已按宿主角色映射接入，ADMIN 代签 OPERATOR 写 key 可正常放行，不再误拒合法签发。
- MCP 独立菜单与深塑：新增「开发者工具 → MCP 接入」独立页 `/mcp`（顶栏 MCP 按钮仍可快速打开同一面板），左侧 01–05 流程轨（连接 / 工具目录 / 客户端 / 密钥 / 调用审计）+ 顶部 HTTP/SSE/协议链路条；工具目录改为全宽注册表 + 试跑双栏，连接页用三张模式卡把服务端 HTTP、浏览器内桥、本地 Node stdio 同屏对齐。
- 调用审计独立面：汇总当前身份可见 key 的 `recentCalls`（ADMIN 全部、普通用户仅自己的 key），新增 KEY / 方法 / 工具 / 成功失败 / 来源 IP / UA / HTTP / 耗时 / requestId 列，支持关键字与状态过滤、requestId 一键复制、CSV 导出；也可填入单个 key 查看该凭证的最近调用。审计读取复用 key 管理端点，不新增伪造数据源。
- 审计入口联动：每行密钥新增「审计」动作，跳转调用审计并自动按该 key 前缀过滤；审计空态提供「去工具目录」入口，首次使用不需要自己猜从哪里发起调用。
- 审计留档加深：每个 key 的 `recentCalls` 与 service token 进程内环形缓冲从最近 20 条提升到最近 100 条；审计 CSV 增加 KEY 名称 / 前缀列。工具页在 390px 下 SSE 兼容地址自动换行，不再把页面撑出 13px 横向溢出。
- 顶栏入口收口：顶栏 MCP 按钮直接进入 `/mcp` 独立控制台，不再先跳 DevTools 再弹模态；`devtools` 或 `mcp` 任一页面授权都能进入，页面门与密钥 API 权限同口径。
- MCP 控制台 2.0 深塑：顶部改为「客户端 → 传输 → 权限 → 集群」信号链 + 01–05 工作台标签；接入页用一张矩阵对齐服务端 / 浏览器桥 / 本地 Node 的入口、身份、留档与边界，并给出端点自检/curl/probe 三条 30 秒验证命令；客户端页改为可搜索的客户端矩阵（含 DBX MCP Server 的「非客户端」边界）；密钥页改为台账 + Key Inspector 双栏，点击密钥在右侧查看工具白名单、逐连接读写、近 14 天请求与最近调用留档，签发工作台增加身份/连接/写权限/工具面实时预览与逐连接 read-write 权限矩阵。
- 角色 × 密钥 × 端点读写一致：签发时写工具必须命中该工具所属页面的 `conn:{id}:w:{page}`（不再以「连接上任意写页面」放行）；内置身份无页面模型时按角色门（OPERATOR+ 可逐连接写、VIEWER 只读）；ADMIN 代签先读 `owner-scope`（目标角色/页面授权可解析性/可签发连接/工具/配额），连接、工具、写权限、配额与有效期上限全部按目标用户角色收窄；`connectionPermissions` 在签发/编辑时补全为每个所选连接的显式快照，管理面看到的范围就是端点执行范围；ADMIN 代签 ADMIN 目标保持全量，页面授权不可解析时 fail-closed 到宿主连接。
- 调用留档三面对齐：浏览器桥与本地 Node `recentCalls` 从 20 条提升到 100 条，补齐 `requestId` / `transport` / `http`；服务端调用留档新增 `transport`（http/sse）并持久化；调用审计表新增来源列、整行展开详情（origin / pid / host / UA / HTTP / requestId）与整条 JSON 复制。
- 密钥复制与客户端接入闭环：密钥台账新增「复制 key」「接入配置」动作——最近签发/轮换的完整 key 仍在页面内存时直接复制，否则明确询问是否轮换生成新 key（不再让人误以为前缀就是 key）；「接入配置」自动带入可用 key 跳到客户端配置并滚动定位到配置区，签发/轮换成功弹窗新增「去客户端接入 →」。调用审计改为默认汇总可见 key，service token 仅作可选附加来源；凭证失效不再把 93 条历史清空为 0，并显示附加凭证失败原因。
- CLI 友好接入：新增 `probe --url ... --token ...`，真实执行 `initialize` + `tools/list` 并读取服务卡，输出协议、工具数、key 角色、连接与逐连接读写；`detect --json` 增加 `role: client|server`，识别 DBX 0.6+ 是 MCP Server 而非客户端并给出「同一 Agent 并列注册两个 server」的落地指引。
- 签发表单工具组折叠：新建/编辑 key 的可用工具默认按 15 组折叠，组头显示已选/总数，组内「全选/清空」保留；支持「展开全部/收起全部」和搜索自动展开，避免一打开就铺满 130 个复选框。
- 连接页链路图：新增「客户端 → MCP Bridge → Elasticsearch」三段式信号链路，展示客户端接入面、当前端点/协议和当前连接/读写收窄；桌面横向、390px 纵向堆叠，不靠装饰图表达状态。
- 客户端接入补全：Codex / DeepSeek Harness / Cherry Studio 也显示 CLI 安装命令；客户端页新增「复制检测命令」，可直接执行 `detect --json` 识别本机已装客户端。
- 页面契约新增 `mcp`（devx 组，路由 `/mcp`），控制台页面数 52 → 53；文档、架构 SVG、发布说明同步更新。
- 15 个 action 组：`es_connections`、`es_search`、`es_sql`、`es_documents`、`es_indices`、`es_data_streams`、`es_templates`、`es_analysis`、`es_cluster`、`es_batch`、`es_transforms`、`es_snapshots`、`es_lifecycle`、`es_automation`、`es_rest`；服务端、浏览器桥、本地 Node 使用同一 action→legacy 映射，门禁校验 130 个 legacy 操作全部有归属，并按 key 的 allowedTools 只暴露已授权 action。
- 资源展示名：`resources/list` 的连接资源改用人类可读名称（如 `连接 · 生产集群`），不再把 `connection-<hash>` 暴露给客户端 UI；模板名统一为「连接详情 / 集群概览 / 索引目录」等中文标签，三种接入面一致。
- 窄档签发表单：≤720px 时「连接集合 / 写权限连接」改为单列，390px 下不再把「允许写入」挤成竖排；工具包按钮自动换行，弹窗宽度保持在视口内。
- 服务卡工具预算：`GET /mcp`、`server/discover` 与 `initialize` 增加 `recommendedTools`（15 个 action 组）和 `maxRecommendedTools: 15`；服务端、浏览器桥、本地 Node 三面同字段，Agent 首次发现即可按分组加载。
- SSE 客户端接入：MCP 面板新增「Streamable HTTP / SSE 兼容」传输切换，SSE 模式生成 `/mcp/sse` 地址与 `type: "sse"` 配置；`esquerystudio-mcp-cli` 新增 `--transport sse`，自动把 `.../mcp` 映射到 `.../mcp/sse`，Claude Code / Codex / DeepSeek Harness / WorkBuddy 等客户端分别输出对应传输配置。
- ADMIN 代签写权限：目标用户角色低于 OPERATOR 时，代签 key 不得携带全局或连接级 `write`；已存在 key 编辑同样校验，避免 ADMIN 给 VIEWER 造出控制台本人无法执行的写权限。

### 平台

- 可嵌入 Spring Boot starter 与独立 server：同一能力集，三种交付形态（独立 jar、嵌入式模块、宿主 SPI）；README 新增「三种交付形态」「宿主集成」「MCP 三接入面」三张矢量架构图，宿主安全放行 `/mcp` 的边界同步写入文档。
- 52 页 / 13 分组 / 11 功能包，支持按包与单页裁剪；功能包是部署选择，页面级读 / 写授权独立执法。
- 页面契约 `META-INF/esquerystudio-pages.json` 是前端导航、后端页面门与宿主菜单注册器的唯一事实源。
- `ConsoleHostIntegration`、`ConsoleAuthDelegate`、`ConnStore`、`ConsoleAuditContributor` SPI；不硬编码任何宿主业务模型。
- 索引生命周期：零停机别名翻转重建、跨集群迁移、Reindex 预估、快照 / SLM / ILM 与删除复活补偿。

### 质量与安全

- 前端 1,521 个文件 / 12,259 例全绿；Java 1,659 例全绿，覆盖认证、页面授权、重建状态机、映射对账、跨集群迁移、MCP key 权限/配额/持久化与 REST 语义分类。
- 真实浏览器验证：Mock ES + 真实控制台，覆盖补全、lint、导航裁剪、深链停用页与权限矩阵。
- 反向对照：非法契约、未知功能包、空页面授权等失败样本先红后绿，不靠「没报错」证明正确。
- 可复现发布：固定 `project.build.outputTimestamp`，release profile 产出 sources / javadoc / SBOM，同一源码重复构建 SHA-256 一致。
- 纯前端对齐门 `scripts/check-browser-parity.mjs`：`api.ts` 端点、后端 Controller 映射与页面契约前缀必须由 `browserApi` 覆盖，或登记到有原因的服务端独占白名单；CI 阻断，避免只实现服务端。
- MCP 契约对齐门 `scripts/check-mcp-parity.mjs`：服务端 `McpController`、纯前端 `browserMcp.ts` 与 `docs/mcp.md` 的工具名/描述必须一致；附负控，CI 阻断。
- 本地 Node MCP 冒烟门 `scripts/verify-local-mcp.mjs`：无 Spring Boot 启动 stdio，验证多连接发现、读工具、写工具默认关闭与 `--allow-write` 后直连 ES HTTP。
- CodeQL、OpenSSF Scorecard、Dependency Review 与 Dependabot 已启用；安全更新保持开启，版本更新 PR 在 1.x 发布线暂停。
