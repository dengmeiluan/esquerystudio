## ESQueryStudio 查询工作台 · 初版（滚动更新）

**为 Spring Boot 而生的 Elasticsearch 查询工作台。** 一套原生 Vue 控制台（54 页 / 11 个功能包）覆盖 **Elasticsearch 6.7 → 9.x**：请求形态、SQL / ES|QL 端点、模板与 mapping type 由集群版本驱动，未知版本走 6.x / 7.x+ 双兼容形态。同一套共享核心支持 **Boot 2.3–4.2 任意宿主**嵌入，并内建 **18 组 MCP / 184 个 action**（服务端 / 宿主 / 浏览器 / 本地 stdio），另有 Chrome MV3 扩展浏览器模式。

**本版 1.0.150 彻底统一全站非表态（JSON / Tree / 卡片）与详情抽屉交互，并修复云监控叠加图越界**：
- **云监控叠加图零越界、零留白断层**：`HistoryChart` 将 `height: 100%` 收敛至 `.hc.hc-card`（`.cm-chart` 补 `flex: 1 1 auto`），根治 `CloudMonitorPanel` 索引级叠加图曲线与 X 轴之间约 250px 空白断层；`.cm-ov-card` 升级 flex 列布局并为 `.cm-ov-legend` 图例表补齐 `body-max-height="260px" dense`，彻底杜绝图例越界压盖底部 `.cm-foot`。
- **Lucene 四视图修复白屏与去双头 + 全站详情抽屉统一**：`LuceneQueryView` 退役双层结果头与旧三列 JSON 表，四视图全量迁入 `<DataGrid>` 默认插槽与 `AltHitsViews` 单源渲染（修复 `Tree` / `卡片` 整片白屏塌陷）；`DslQueryView` 与 `IndexHubView` 文档详情由居中弹窗统一升级为右侧滑出 `<n-drawer>` + `RowInspectorBody` 默认「字段表」，与 ES-SQL / Lucene / 数据浏览器 100% 一致。
- **DataGrid 非表态交互全链路闭环**：自动剔除纯插槽空操作列（彻底消除 `"操作": ""` 泄漏）；行主标识优先识别 `索引`/`集群`/`节点`/`name`/`id` 等业务列（不再回落「第 1 行」）；`JSON`/`Tree`/`卡片` 改为实时消费 `sortedRows`，`搜索结果…` 在四视图全面联动并自动隐藏非表态死控件（`视图 ⋯`/`列选`/`布局`/`X/Y 列`）；`AltHitsViews` 全站标配 **`[单条 | 全部]`** 与一键 **`复制`**，并消除 JSON 左缘裁切。

**上版 1.0.149 完成全链路表格能力统一与监控可视化闭环**：
- **单引擎 `DataGrid` 全三档能力贯穿（`doc` / `matrix` / `miniDbx`）**：工具栏直出 1-click **「列筛」**（`/`）与 **「检视」**（`I`）按钮（激活列数徽标直显，不再藏于二级菜单）；数据型 `mini` 表自动继承 `miniDbxOn`（列筛 / 值检视器 / 导出 ▾ / 二维光标 / 行详情抽屉），裸 `mini` 摘要表保持零干扰。
- **全站统一单源 `RowInspectorBody` 行/文档详情检视体**：`DataGrid` 行详情抽屉、DSL/IndexHub 文档弹窗与 Lucene 抽屉同源复用 **`[字段表 | Tree | JSON]`**、字段搜索、隐藏空值、Epoch 毫秒时间戳自动解码芯片与上下条步进；ES-SQL 派生 JSON/Tree 彻底清除伪造的 `"_id": "1"`，`AltHitsViews` 下拉切换自动滚动定位并闪烁高亮。
- **查询工作台 6 通道与云监控/实时大屏全闭环**：`DataGrid` 根治 `LuceneQueryView` 双分页器堆叠并升级四视图，PIT 补齐四视图与 NDJSON，沙盒新增 `[卡片 | 表格]` 完整 `DataGrid`，浏览器/概览/安全/诊断/体检全员补齐 `row-drawer`；云监控扩展观测表升级完整 DBX + 原始字节数值排序 + `StatusPill`/`TimeCell`，索引级时序新增「表格」视图；`fmtTick` 消除整数指标小数刻度，`HistoryChart` 常规口径说明改平静灰并拉齐多图卡 X 轴，实时大屏五张明细表全员接入 DBX。

**上版 1.0.148 修复 ES 7.10 SQL 控制台严格模式数组字段报错被误判为「`_sql 接口不可用`」的问题**：
- 后端 `EsIndexAdmin.isSqlQueryLevelFailure()` 与浏览器直连 `browserApi.ts` 同步覆盖 ES 7.x 查询执行期 HTTP 500（如 `ql_illegal_argument_exception: Arrays (returned by [comUniCodeArray]) are not supported`）与 HTTP 429，`sqlQuery` / `sqlLenient` / `sqlTranslate` 统一直传错误通道，保留 403/404/405/`sql_disabled`/`license` 真不可用降级。
- 前端 `SqlConsoleView` 兼容 ES 7.x `Arrays (returned by [xxx]) are not supported` 报错并提取触发字段名，错误面板直接高亮 **「开启宽容模式并重试」** 与 **「去 Lucene 面板」**，并补齐 `esError.ts` 针对 `ql_illegal_argument_exception` 的中文行动指引、客户端防御兜底、`sqlLenient` cursor 归属登记与长超时对齐，以及工具栏 `ES|QL 8.11+` 徽标间距。

**上版 1.0.147 完成全栈五波深度重构与 DBX 级双工作台旗舰升级**：
- **DBX 级唯一表格引擎（`DataGrid` + `gridDbxOps`）**：新增二维单元格光标（`←↑↓→` / `F2` / `Ctrl+Shift+C` / `Esc` 与状态栏 `R#·C#` 坐标预览）、表头内联列筛行（支持 `>` / `>=` / `<` / `<=` / `a..b` / `!=` / `=` / `~正则` / `null` / `!null`，快捷键 `/`）、底部实时值检视器（解码 JSON / ISO & Epoch 时间戳 / 数值，快捷键 `I`）、双行并排 Diff 对比弹窗（CSS Grid 渲染零新增 `<table>`，支持 `仅看差异` + `复制 MD`）与 `SQL IN (...)` / `ES _bulk NDJSON` 智能复制；并优化 `1260px`/`1020px` 容器响应与暗色「视图 ⋯」实底浮层，1440px 下工具行零重叠、零透底。
- **查询工作台 & 索引工作区旗舰升级**：查询工作台新增 DBX 多草稿页签条（最多 8 页签、新建/克隆 A/B 调参、命中/耗时徽标）、全状态一键 JSON 修复、`Alt+1~6` 快捷切通道与单行 6 通道 MCP 直达；索引工作区新增文档低基数离散字段一键下钻/排除分面、行内无遮挡 Lucene 一键修复、就地 DSL 纠错与性能顾问、`MappingFieldTree` 单源 0–100 健康评分、分片角色分面与 `≥2x` 主分片存储倾斜预警、以及索引抽屉 5 维快筛与批量 Refresh/Flush/导出 CSV。
- **人机统一风暴审计闭环（控制台 + MCP AI + 宿主 SPI 三源合一）**：后端 `AuditSummaryAggregator` + `McpAuditContributor` + `HostAuditMergeStore` 与前端单源 `AuditObservabilityBar` + `AuditTraceModal`（`ModalShell` 实底壳）打通安全中心与 MCP 审计，提供 6 维 KPI、12 桶时序柱图、交互式风险雷达、Top 操作人/IP 热点、5 秒实时刷新、跨源链路追踪与 Markdown 法证报告导出。
- **ES 6.7–9.x 全生态无感兼容 & Page ↔ MCP 18 组 / 184 动作双向互通**：前后端能力矩阵支持 ES|QL（8.11+）、Async Search（7.7+）、kNN（8.0+）、RRF（8.8+）与 ES 9.x 语义护栏；单源 `mcpBridge` 连通 18 组工具、⌘K 命令面板与全站工作台双向跳转；`HistoryChart` + `useChartSync` 升级跨图联动十字线/锁定对比/阈值警示带/图例独奏/导出 CSV；Bulk 编辑器与全站治理页全面统一 `.facet-bar` 分面、智能修复与批量运维，并同步纳入 `minimatch` `11.0.10` 安全更新。

**上版 1.0.146 把最后一套自绘设置网格并入唯一表格件 DataGrid**：`SettingsGrid`（MappingView / IndexHub / AnalyzeView 三宿主）此前仍是自绘行网格，现在成为**零表格标记**的 `DataGrid(mode=mini)` 适配器——行 DOM、列宽、快筛、键盘行导航与右键/菜单键入口全部归内核，本件只保留 settings 专属单元格（DotKey 断点、静态/默认徽标、分析器联动、点击复制）与行右键菜单语义。为此 mini 档新增两项 opt-in 能力：`rowMenu`（行可聚焦、↑↓/Home/End 导航、右键与 ContextMenu/Shift+F10 统一 emit）和 `bodyMaxHeight`（只给表体限高滚动，检索/分页条常驻），设置清单由此获得内核快筛（输入即过滤 + 命中/总数）。563 宽容器值列对齐、564 高度四档语义与 1380 右键四项动作逐字保留；全站渲染 `<table>` 的文件仍只有 `DataGrid.vue` 一个。其余未直接引用 `DataGrid` 的视图经逐页核对均为卡片/树/编辑器/画布等非表格呈现，无第二套表格可合并。

**上版 1.0.145 把数据浏览器/查询工作台并入统一表格填充契约，并固化宿主契约门禁**：`BrowserView` 结果表从 `calc(100vh…)` 单打独斗改为与索引工作区同一契约（宿主 flex 定高 + 内核 `fill` + `max-height="100%"`），1688×1100 实测滚动区 865.5px、与状态行 gap 0；查询工作台结果表补上遗漏的 `max-height="100%"`（同款 420 截断白缝）。新增 `tableFillParity145` 门禁：fill 必带 100% 上限、非 mini 结果表必带快筛能力（searchable / quick-filter），含负控，防止宿主再各自为政。

**上版 1.0.144 修正表格白缝的真正根因**：产线截图圈的是「滚动区 → 底部状态行」之间的白缝——表体默认 `max-height:420px` 截住滚动区，而 `.rt-wrap-shell` 仍撑满面板，壳内余高（实测 ~95px）留在状态行上方；1.0.143 的「卡片贴合内容」只是把白缝移到页面背景。现恢复内核撑满面板（`flex:1 + 240px` 地板），索引工作区文档/查询两处结果表显式 `max-height="100%"`，滚动区吃满壳体、状态行紧贴。真实浏览器 1688×856 实测 gap **0**，卡片与面板同高、页面无空白，行下方为表体底纹延续。

**上版 1.0.143 处理结果表空画布与宿主登录死循环**：结果表在定高面板里此前强制伸展（fill/240px 地板），行少时表体下方出现大片空画布（产线截图实报）。现改为贴合内容、超过可用高度才收缩滚动（fill 语义改为「封顶可用高度」），SQL「填满」档同步从高度地板改为上限；真实浏览器 1688×856 文档表 5 行实测表内空白 202.5px → 1.5px。宿主侧，QuoteHub 登录页对残留 token 盲信会秒回控制台形成「401→去登录→秒回」死循环：现先验活再回跳，过期会话清态重载走真实登录/可信设备；已发布前端（未重启后端），生产实测过期伪 token 停留登录页。

**上版 1.0.142 补齐路由切换的键盘焦点管理**：键盘触发导航、且焦点随旧视图卸载而悬空（`activeElement` 掉回 body）时，焦点自动送回主内容容器（`preventScroll`），读屏/键盘用户切页后不再无处可去；鼠标/触摸导航不抢焦点，焦点仍在侧栏/顶栏等持久元素时不打断，query 内切换（tab/筛选）不触发。与「跳到主内容」共同覆盖入口与切页两侧的键盘动线。

**上版 1.0.141 把最后两处「未选索引」空态补上出口，并纠正优化向导的错误指引**：索引设置「请选择要热更的索引」新增「选择索引」按钮直达顶栏选择器；优化向导空态文案此前写「在右上角选择目标索引」，但页内并无该入口——改为与真实动线一致的说明（顶栏选择 / 「用当前索引」回填），并给出动态 CTA：未选索引时「选择索引」，已选时「扫描当前索引」一步回填并显式扫描（不改变本页「不跟随」的写类口径）。

**上版 1.0.140 修复公网演示站被 SSO 门卫拦截，并给「未选索引」空态补上可点击出口**：`ui/index.html` 的内联宿主门卫会把没有 QuoteHub 令牌的访客直接 replace 到私有 SSO，公开演示站（GitHub Pages 点开即玩）因此进不去——演示构建新增构建期剥离插件，只删含 `quotehub-auth` 的内联脚本，服务端/宿主构建保持不变。交互侧：查询工作台 DSL、Lucene、Mapping 三处「先在顶栏选择一个索引」新增「选择索引」按钮，经事件直达顶栏选择器并展开候选（补 `show` 受控，naive 的 focus 只聚焦不展开）；索引工作区空态新增「打开索引列表」。实机 CDP 复核演示站 6 条路由 0 异常，CTA 点击后选择器展开、索引抽屉打开。

**上版 1.0.139 修复切页滚动串位并补页面级回顶**：`.page` 是跨路由常驻的滚动容器，此前从长页切到短页会保留上一页的滚动位置，表现为「新页面打开就落在中段」。现在 push/replace 归顶、浏览器前进/后退恢复离开时的位置，长页滚过 600px 出现页面级「回顶」；回顶复用表格同源 `TableBacktop` 组件与 600px 阈值（单一出处），KeepAlive 的查询结果/筛选现场不受影响。

**上版 1.0.138 把「视图崩溃」从整页空白降级为可恢复现场，并修实 hits 包装体三处崩溃**：路由级 `ViewErrorBoundary` 在页面 render / setup / 生命周期抛错时不再白屏——恢复面板提供「重试渲染 / 返回概览 / 复制错误详情」，错误写入通知历史、焦点自动落到面板、换页自动清错；重试经 key 递增真实重挂载子树；事件处理器异常不进面板（页面继续可用），仍交全局 errorHandler。三处线上白屏根因按 `asList` 形状归一收口：`DataGrid`（23 处）、`AltHitsViews` 卡片、`histField` 直方图与 `IndexHub` 响应入口，hits 包装体 `{total,hits:[…]}` 不再被当数组迭代。交互侧：E-Mon 三卡对「采集会话失效 / 实例不存在」类特征自动重建会话并重试一次，鉴权与参数错误直降级，降级文案按数据源命名、原文只进详情；实时大屏节点水位伪表格并入 `DataGrid` mini，Top 索引与告警表接内建检索和无匹配提示；命令面板列表超出 14 条时如实提示剩余数量；主布局新增键盘「跳到主内容」。国际站侧补全控制面索引清单（ACS3 直连）、E-Mon `projectId` / 凭据 / 地域按国际站配对且账号 UID 不回落国内。

**上版 1.0.137（表格统一批）把全站表格合并为唯一实现 `DataGrid`**（doc 文档网格 / matrix 结果矩阵 / mini 语义小表三档）：`ResultTable`、`QueryResultTable`、`MiniTable` 三个旧组件与全部调用点一次性收编，宿主只经 `#rows` 行自治槽提供行内容；工具行、列头、筛选弹层、检索、排序、分页、列宽、导出、空态/骨架、回弹、聚合行与行详情统一由同一套壳渲染（TableShell / TableBarViewMenu / ColFilterPopover / TableQSearch 等共享件）。同步修复一批交互缺陷：doc 档复制行 JSON 丢失 `_id`、Enter 打开文档键链、行内双展开钮、Esc 不清行勾选、JSON 导出按列名映射、doc 数值列区间筛选缺失、视图菜单贴近视口底被裁切、RT 行高档底纹行距不跟随、右键二级分组超限（拆出「改写查询…」组）、选区复制表头口径。数据量大时三档均有快速定位：工具行检索、Ctrl+F 表内查找、列漏斗值内搜索与分布条、mini 检索条。验证：UI 13489 例（0 失败 / 0 跳过）、Java 2308 例（0 跳过）、typecheck 与 browser/mcp parity、table-kernel、native-controls、zero-skipped 等门禁全绿，并用静态演示在真实浏览器完成结果表 / 筛选 / 视图菜单 / 行高 / 治理 / 配置 / 集成页截图复核。

**上版 1.0.136 接入阿里云国际站云监控并修复登录过期后无处可去的宿主鉴权**：新增第二个阿里云账号（`ALIYUN_INTL_ACCESS_KEY_ID/SECRET` + `ALIYUN_INTL_REGIONS`），与国内账号同属 `aliyun` provider；国际站 ES 控制面 API 未开放公网入口，实例发现改由国际 CMS `DescribeMetricLast` 的 `clusterId` 维度自动枚举，指标/目录/告警/节点详情全走国际 CMS。实测国际生产集群 `es-cn-gh64agi3l0002w6kp`：7 节点、153 项指标、真实 QPS、3 条告警。鉴权侧两处收口：① 登录遮罩此前只在身份探测的 401/404 分支拉 `builtinLogin`，任何其它请求先 401 时会停在「admin / esquerystudio」本地表单——现在遮罩出现即补拉 `setup/status`，只在 `builtinLogin === true` 时给本地表单；② 直接打开控制台域名（非从宿主菜单进入）时，宿主凭证靠 `window.name` 跨域交接带回（`quotehub-auth:<JWT>`，读后即清），并在遮罩上根据 `host-login-url` 配置给出「去宿主登录」按钮——此前登录过期后只有「重新检测」，没有任何去飞书 SSO 的出口。

**上版 1.0.134 让监控历史真正可分页并修复腾讯云 UAT 探活 401**：`/api/monitor-history` 改为 `track_total_hits` 精确总数并回 `{records,total}`，Overview「集群监控历史」接内建分页器（100 条/页、页码/页大小/跳页、加载中禁用翻页），筛选变化回到第 1 页，旧页慢包不再覆盖新页；受限身份不回 `total`，避免泄露不可见连接的条数。连接中心同一节点集常有多条 dataId（UAT 的 `es_innodealing_conn` 无凭据、`es_general_conn`/`es_onshore_conn` 有凭据），源内判重按 sourceId 字典序保留时可能留下无凭据那条 → 档案无密码、探活恒 401；判重改为「保留条目无密码则从相交条目补全凭据（用户名/密码/authType 成套搬）」，保留条目身份不变。同时修 `HostConnectionRules` 的环境别名（连接中心交付 `uat`、规则表写 `STAGING`，不归一曾致 STAGING 规则永不命中），并把 `es_excel_conn@QA` / `es_innodealing_conn@STAGING` 恢复为「腾讯云QA / 腾讯云UAT」，同集群其它 dataId 不受影响。

**上版 1.0.133 修复侧栏折叠卡顿、实时大屏历史趋势与 MCP 取消竞态**：侧栏不再对 `width` 做 240ms 布局动画（移除 `transition: width` / `will-change: width`），折叠与展开改为瞬时档位切换，528 索引的 Overview 主区不再在收起动画期间逐帧 reflow；实时大屏节点模式的历史趋势改走 `nodeName.keyword`，修复存量监控索引因 `text` 字段不可聚合导致的 `search_phase_execution_exception`；MCP 取消先捕获 HTTP abort 再中断工作线程，避免 `execute` 的 finally 清空 `httpCancel` 导致已登记连接未断开。同版把 **`@Document` 映射自动登记与托管重建迁移到 `boot-support`**：宿主启动时扫描 `AutoConfigurationPackages` 下的 `@Document` 实体，反射推导常用 `@Field` mapping 并安全登记缺失字段（冲突不覆盖，记录 `USE_ADHOC_REBUILD`）；新增 `/api/adhoc-rebuild/prepare|start|status|abort|confirm-switch|retry|jobs|throttle|events` 最小闭环（内存作业台账，写操作仍受 `esquerystudio.boot.allow-writes` 门控）。Boot 3.5 集成测试已覆盖「实体→建索引」与「prepare→建新索引→reindex→确认→别名切换→COMPLETED」两条真实路径。

**上版 1.0.131 统一文档与扩展产物版本**：MCP 工具目录截图去掉版本角标（内容为 18 组 / 179 action / 16 资源含 1 App）；`extensions/chrome/app` 重建为 1.0.131，与 manifest / Release zip 版本一致。无运行时或接口变更。

**上版 1.0.130 修复前端依赖安全告警**：`ui/package-lock.json` 的传递依赖 `cross-spawn` 由 `7.0.6` 升到 `7.1.2`，修复 CVE-2026-137199 / GHSA-ghv9-86vm-4v8m（critical；Windows 批处理参数转义注入，位于 eslint 的 dev 依赖链）；`npm update cross-spawn` 后 `node_modules` 实测 7.1.2，Dependabot 告警关闭。无运行时或接口变更。

**上版 1.0.129 把服务端 MCP 冒烟纳入 CI**：`ServerBootSmokeTest` 新增宿主 context-path 下的 `console.html` 入口、匿名 `/mcp` 401、service token `/mcp` 200 且仍暴露 18 组工具；CI backend 车道在 release 构建后真实执行 `verify-server-mcp.mjs` 与 `verify-server-mcp-cancel.mjs`（慢 ES stub + 真 `_tasks/{id}/_cancel`），防止 1.0.128 修复的 `/api`/context-path/jar 选择/`spring.elasticsearch.rest.uris` 再次回退。控制台功能与 1.0.128 一致。

**上版 1.0.128 修复服务端 MCP 取消冒烟脚本并刷新文档与扩展产物**：`verify-server-mcp*.mjs` 从旧 `/internal/es/index` 迁到 `/api`、显式清空 context-path、按根 pom 版本选 jar（此前字典序会启动 1.0.94 旧 jar），并把控制集群指向 Boot 2.3 真正生效的 `spring.elasticsearch.rest.uris`；`verify-server-mcp-cancel.mjs` 由 5 项失败恢复到 11/11 全过（立即回执 / 异步端点 / 短轮询 / 真 `_tasks/{id}/_cancel` / 终态 `cancelled`+`CLIENT`）。同时 MCP 工具目录截图按当前控制台重拍（18 组 / 179 action / 16 资源含 1 App，不再带旧版本号），`extensions/chrome/app` 用当前 Vue 源码重建，移除仓库内过期的 53 页 / 旧提示词 bundle。控制台功能与 1.0.127 一致。

**上版 1.0.127 修复依赖安全告警**：`apps/server` 的 MySQL Connector/J 由 `8.0.33` 升到 `8.4.0`，修复 CVE-2023-22102 / GHSA-m6vm-37g8-gqvh（受影响 `< 8.2.0`，高危）；server 模块重新构建通过，Dependabot 告警随默认分支更新关闭。无 API / 配置语义变化。

**上版 1.0.126 修复 boot-support 宿主认证口径**：`/api/cluster/health|indices|aliases|shards`、`/api/monitor-history` 与 `/api/adhoc-rebuild/jobs` 改为与 `/api/clusters` 相同的 `ConsoleAuthProvider` / `dev-bootstrap-auth` 判定；此前只认 bootstrap，配置真实宿主身份时这些读面返回 401。新增 Boot 3.5 host-auth 回归覆盖上述端点。无前端接口或数据形状变化。

**上版 1.0.125 完成全仓文档校准并补齐 boot-support 能力边界**：修正 README 的仓库/演示站链接（`dengmeiluan/esquerystudio`、`dengmeiluan.github.io/esquerystudio`）、MCP App URI（`ui://esquerystudio/tool-console`）、页面与工具计数（54 页 / 18 组 / 179 action / 15 只读资源 + 1 App）、独立服务默认端点（7792 + `/quotehub/es`）与 stdio/CLI 示例；`AGENT_SETUP` 和运行中的 `deploy_and_connect` 提示词同步写实 server 形态的部署前置（`host.*` 共享 JWT/授权库/控制集群，无内置登录），三端生成器与契约测试同批更新；README 的 boot-support 端点清单从旧的 42 路由 / Phase 2 口径更新为当前 **54 路由 / 13 组** 与真实 `/api` 控制器映射，并明确 `@Document` 托管重建仅在完整控制台可用。功能与 1.0.123 一致，无 API 行为变化。

**上版 1.0.123 把独立部署形态统一到 `/quotehub/es` 前缀**：控制台静态页 `/console/**`、API `/api/**`、MCP `/mcp`、健康 `/health` 全部挂在单一前缀下，nginx 按前缀转发并保留旧路径 rewrite 过渡；全站 API 前缀由 `/internal/es/index` 收敛为 `/api`（服务端、浏览器桥、本地 stdio、宿主代理与文档同步）。同时修复监控索引映射——指标/快照两个写入器都显式声明 `index` 为 keyword，`index-series` terms 聚合不再因动态 text 映射 400（生产实测）。宿主模式（共享 JWT/授权库/控制集群、无 Setup 向导与内置登录）继续为默认交付形态。

**上版 1.0.119 补上阿里云 E-Mon 高级监控（引擎指标）——控制台「集群监控」大盘的真实数据源**。上一版把 appId 族指标取不到数归因为 Serverless 应用维度，这个结论不完整：复查官方 OpenAPI 目录（2017-06-13 共 214 个 API）后确认漏了 `GetEmonMonitorData`，本地 SDK 5.0.14 其实也带这个方法。现在 12 个 `aliyunes.elasticsearch.*` 指标（集群写入/查询 QPS、索引存储、Segments、集群状态、索引数/分片数、节点堆内存）已并入指标目录（153 → 165），云监控页首屏前三张图就是「E-Mon 集群状态 / 索引数 / 分片数」，各 58–60 个真实数据点。同时「扩展观测」补上折叠：标题即按钮、`aria-expanded` 同步、折叠后只留一行状态 chip，状态持久化。

**上几版（继续有效）**：1.0.107 统一在身份就绪后再拉云清单（不再闪一次 401）；1.0.106 图卡标题不再外露 `Count`/`个`/`次`；1.0.105 阿里云地域记忆 + 详情短缓存；1.0.104 目录预选口径 + 20s 时序缓存 + KPI/图表排版；1.0.103 首屏按厂商概览顺序出图、KPI 条自身取数、空图口径复核。

### 本版修复(1.0.150)

- **全站非表态交互统一与云监控越界根治**：修复云监控叠加图 `.hc` 拉伸留白与图例越界压盖 `.cm-foot`；重构 `LuceneQueryView` 消除双层结果头并根治 `Tree`/`卡片` 白屏；`DataGrid` 非表态剔除空 `"操作": ""`、按业务列显示真实主标识、`搜索结果…` 实时联动四视图并隐藏表专属死控件；`AltHitsViews` 全站标配 `[单条 | 全部]` 与一键复制并修复左缘裁切；`DslQueryView` 与 `IndexHubView` 居中文档弹窗统一为右侧 `<n-drawer>` 默认「字段表」。验证：Java 303 报告 / 2,314 例 + UI 1,668 文件 / 13,593 例（共 15,907 例，0 失败 / 0 跳过）及双主题真机浏览器 QA 全绿。

### 上版修复(1.0.149)

- **全链路表格能力与行检视器闭环**：`DataGrid` 工具栏直出 `列筛`/`检视`、数据型 `mini` 激活 `miniDbxOn`、统一单源 `RowInspectorBody` 覆盖抽屉与文档弹窗；消除 ES-SQL 假 `_id: "1"` 与 Lucene 双分页器；Lucene/PIT/沙盒/云观测/实时大屏与治理视图全线补齐四视图/表格/行详情；`fmtTick` 与 `HistoryChart` 修复整数小数刻度、伪告警橙色备注与图例基线对齐。验证：Java 303 报告 / 2,314 例 + UI 1,667 文件 / 13,591 例（共 15,905 例，0 失败 / 0 跳过）。

### 上版修复(1.0.148)

- **SQL 7.10 报错分流与一键宽容自救**：修复 ES 7.10.0 对数组字段严格查询回 HTTP 500 `ql_illegal_argument_exception` 被误降级为「`_sql 接口不可用`」及「开启宽容模式并重试」正则漏匹配 `Arrays (returned by [xxx]) are not supported`；`sqlTranslate` / `sqlLenient` / `browserApi` 同步对齐，新增字段名提示、主按钮高亮与防御兜底；补齐 `sqlLenient` cursor 归属登记与 `LONG_OP_MS` 超时；验证 Java 303 报告 / 2,314 例 + UI 1,666 文件 / 13,574 例（共 15,888 例，0 失败 / 0 跳过）。

### 上版修复(1.0.147)

- **DBX 表格引擎与双工作台**：新增 `gridDbxOps.ts` / `dslWorksheets.ts` / `indexHubInsights.ts` 三套零 UI 纯函数单源引擎；`DataGrid` 补齐二维光标、内联列筛行、值检视器、双行 Diff 弹窗与 `SQL IN` / `Bulk NDJSON` 复制；`DslQueryView` / `QueryHubView` 补齐多草稿页签、一键 JSON 修复、`Alt+1~6` 与 MCP 直达；`IndexHubView` / `MappingFieldTree` 补齐文档快筛分面、行内无遮挡 Lucene 修复、DSL 性能顾问、Mapping 健康分、分片倾斜预警与抽屉五维快筛。
- **人机风暴审计与生态互通**：后端新增 `AuditSummaryAggregator` / `McpAuditContributor` / `UnifiedAuditInfraTest`，前端新增 `AuditObservabilityBar` / `AuditTraceModal` / `auditTelemetry` / `mcpBridge` / `useChartSync` / `dslAdvisor` / `mappingAdvisor` / `luceneAdvisor` / `esMigrationAdvisor` / `esqlAssist`；同步清理最后 1 处 Naive UI `@change` 弃用告警与 `CurrentIdxChip` 负边距遮挡，并同步 `minimatch` `11.0.10`。
- **全栈验证与实机走查**：`vue-tsc` 0 错、UI 1,666 文件 / 13,571 例 + Java 299 报告 / 2,294 例（总计 15,865 例，0 失败 / 0 跳过）、八大门禁与四条 Boot 宿主车道全绿，五轮双主题真机浏览器实测 0 报错 0 告警。

### 上版修复(1.0.146)

- **SettingsGrid 收编**：三宿主零改动；行 DOM/检索/列宽/行导航/菜单键全归 `DataGrid(mini)`，宿主只留 settings 单元格与右键语义；全站唯一 `<table>` 渲染点不变。
- **mini 内核能力**：`rowMenu`（行聚焦 + ↑↓/Home/End + ContextMenu/Shift+F10 → `row-context-menu`）、`bodyMaxHeight`（仅表体限高滚动，检索/分页条常驻；空串=不设上限）；既有 mini 宿主零漂移。
- **门禁**：`check-table-kernel` 通过；9 例旧源码/行为锁更新为「委托内核」结构（行导航/菜单键/右键/快筛/上限透传/Enter+Space 成对），无行为回退。

### 上版修复(1.0.145)

- **宿主契约统一**：Browser `.bw-res` flex 定高 + `fill` + `max-height="100%"`；DQ 结果表补 `max-height="100%"`。
- **门禁**：`tableFillParity145.spec.ts` 3 例（fill⇒100%、结果表⇒快筛、负控）。
- **实测**：1688×1100 Browser 滚动区 865.5px / gap 0；全站唯一表格组件仍为 `DataGrid`。

### 上版修复(1.0.144)

- **白缝根因**：`max-height:420px` 截断滚动区 + 壳撑满 → 壳内余高落在状态行上方；恢复壳伸展/240px 地板，IndexHub 两表 `max-height="100%"` 让滚动区吃满壳体。
- **守卫**：`ihTableFill143.spec.ts` 2 例（含负控）；`rtFill1365` 负控行尾归一。
- **实测**：1688×856 → wrap 底 = 状态行顶（0px），卡片与面板同高。

### 上版修复(1.0.143)

- **表格贴合内容**：`.rt/.qrt-wrap-shell` 改 `flex:0 1 auto; min-height:0; max-height:100%`；fill 档从强制伸展改为封顶可用高度；SQL fill 档 `minHeight` 退役（上限仍为实测可用高）。
- **宿主登录闭环**：QuoteHub 登录页 `probeInfoApi()` 先验活（optionalAuthProbe，不触发全局 401 清态/跳转）；失败 `logout()+reload`，成功走原 `window.name` 交接。
- **守卫**：6 处高度契约锁更新（含负控）；生产实测表内空白 202.5→1.5px、过期伪 token 停留登录页。

### 上版修复(1.0.142)

- **焦点管理**：新增 `composables/routeFocus.ts`；App 以 `route.path` + `#main-content` 接线；键盘悬空接管、鼠标不抢、持久焦点不打断、query 变化不触发。
- **守卫**：`routeFocus142.spec.ts` 4 例。

### 上版修复(1.0.141)

- **索引设置空态**：「选择索引」CTA → `store.emit('focus-index-picker')`（顶栏选择器聚焦并展开）。
- **优化向导空态**：动态 CTA（未选→选择索引；已选→扫描当前索引，回填 target 后显式扫描）；文案与真实入口对齐，删除不存在的「右上角」指引。
- **守卫**：`emptyCta141.spec.ts` 3 例；`indexOptimizerFirstCut751` 空态挂载断言同步（正锚「先在顶栏选择索引」+ CTA 在场，负锚「右上角」消失）。

### 上版修复(1.0.140)

- **演示站宿主门卫剥离**：`src/utils/demoHostGate.ts` + `vite.demo.config.ts` 的 `transformIndexHtml`；只删含 `quotehub-auth` 的 `<script>`，主题首帧脚本/`#app` 保留；生产构建不引用。
- **无索引空态 CTA**：`TopBar` 监听 `focus-index-picker`（`focus()` + `idxShow=true` 受控展开）；DSL/Lucene/Mapping 空态 `action-text="选择索引"`；索引工作区空态 `action-text="打开索引列表"`。
- **守卫与实机**：`demoHostGate139.spec.ts` 3 例、`pickIndexCta140.spec.ts` 3 例；CDP 演示站 6 路由截图 0 运行期异常，CTA 展开选择器（5 项）与索引抽屉（3 索引）实测。

### 上版修复(1.0.139)

- **页面滚动生命周期**：新增 `composables/pageScroll.ts`——push/replace 归顶、popstate 恢复离开位置、长页回顶钮显隐（600px 阈值）；App `.page` 两分支挂 `@scroll.passive`，回顶复用 `TableBacktop` 单源组件；`App.vue` 的 `#main-content` 同时承担键盘「跳到主内容」落点。
- **守卫**：`pageScroll139.spec.ts` 4 例（push 归顶 / popstate 恢复 / 回顶 smooth 归顶 / App 接线源码锚）。

### 上版修复(1.0.138)

- **渲染错误边界**：新增 `ViewErrorBoundary.vue` 并在 App.vue 路由级接线——render / setup / 生命周期错误 → `role=alert` 恢复面板（重试渲染 / 返回概览 / 复制错误详情），错误进通知历史、焦点接管、换路由清错；事件处理器与 watcher 错误不接管，交全局 errorHandler，页面保留可用。
- **hits 形状归一**：新增 `utils/collections.ts` 的 `asList`（数组 → `buckets` → `hits` 数组 → `hits.hits` 严格顺序），`DataGrid`、`AltHitsViews` 卡片、`histField` 取值/直方图分析、`IndexHub` 响应入口统一消费；修复 `object is not iterable` 与 `.map is not a function` 两型线上白屏。
- **E-Mon 重试—降级**：`cloudMonitor` store 增加 `EMON_REVIVABLE` / `EMON_NO_RETRY` 分档与 `settleEmonFailure`；可复活类 `fetchOnce(true)` 重试一次，连续失败才降级为按数据源命名的就绪提示，原始错误只进 `errorDetail`。
- **国际站数据面**：`AliyunEsCloudProvider` 索引清单走国际账号 ACS3 直连（`/openapi/instances/{id}/indices`，控制面地域逐地域探测缓存）；E-Mon `projectId=es-<国际 UID>`，`accountUid` 对国际实例只认国际 UID；E-Mon/CMS 签名凭据与 host 按 `intlRegionOf` 配对；`isIntlInstance` 冷缓存改用 `intlClusterIds`。
- **交互与检索**：实时大屏节点水位表并入 `DataGrid mini`（`searchable` + `rowFilter`），Top 索引/告警表加检索与「无匹配」行；命令面板截断如实提示；App 主布局键盘「跳到主内容」（`.page` 设 `tabindex=-1`）。
- **守卫**：`viewErrorBoundary.spec.ts` 4 例、`cmdPalette.spec.ts` 截断 2 例、`cloudMonitorEmonRevive.spec.ts` 6 例、`dataGridHitsShape.spec.ts` 4 例、`aggBarChartShape.spec.ts`、`AliyunIntlAccountTest` 5 例。

### 上版修复(1.0.137)

- **阿里云国际站云监控**：`ESQueryStudioCloudProperties` 新增 `aliyun-intl` 账号段；`AliyunEsCloudProvider` 增加国际 CMS 签名 RPC（`metrics.<region>.aliyuncs.com`）、`intlClusterIds` 自动枚举、`intlQueryMetric`/`intlCatalog`/`intlAlarms`/`intlDetail` 国际分支；`listInstances` 国内 SDK + 国际 CMS 双源合并，国内无凭据时不再报 Empty key。
- **双向映射**：国际实例端点 `<clusterId>.elasticsearch.aliyuncs.com` 与连接档案主机同形，端点/instanceId 匹配直接命中；`cloudInstanceIdOfConn` 反查保持。
- **登录遮罩**：`requireLogin()` 补拉 `setup/status` 写 `builtinLogin`；遮罩三态渲染（true=本地表单，false=飞书 SSO 指引，null=确认中），不再闪本地表单。
- **登录过期后有出口**：① 直接打开控制台域名时，启动即消费宿主 `window.name` 跨域交接的 `quotehub-auth:<JWT>`（读后清空，落内存态 `hostToken`），ICC 嵌入走 postMessage、独立开页走 window.name，两条通道不混用；② 新增 `console.host-login-url`（`ES_CONSOLE_HOST_LOGIN_URL`），委托部署时 `setup/status` 下发，遮罩据此渲染「去宿主登录」按钮，支持 `{redirect}` 占位符用当前页 URL 填充；未配置则不伪造按钮。
- **守卫**：`AliyunIntlAccountTest`（5 项）、`loginOverlayHostDelegation.spec.ts`（4 项，含 hostLoginUrl 与 window.name 交接）、`ConsoleSetupTokenController985Test`（含「宿主登录入口只在委托部署且有配置时下发」）。


### 本版修复(1.0.135)

- **MCP 面板非 JSON 防误判**：`rpcServer` / `callServerTool` / `validateServerToken` 均先读 `text` 再 `JSON.parse`，解析失败抛「端点返回的不是 JSON（HTTP n，content-type）：地址」，不再让 302→HTML 显示为「自检通过/运行成功」；POST 补 `Accept: application/json, text/event-stream`。
- **守卫**：新增 `mcpNonJsonGuard1201.spec.ts`（4 项）锁住三处解析路径与 Accept 头。
- **生产 nginx**：`es.innodealing.com` 补 `location = /mcp`、`location ^~ /mcp/` → `127.0.0.1:7792/quotehub/es/mcp`；`nginx -t` 通过后 `systemctl reload nginx`，备份 `.bak-mcp-20261201181740`；公网 `/mcp` 已从 302→HTML 变为 401 JSON（带 token 时可真实往返 initialize/tools-list）。

### 本版修复(1.0.134)

- **监控历史分页**：`MonitorHistoryStore.page()` 带 `track_total_hits:true` 并兼容 6.x 数字/7+ 对象的 `hits.total`；控制器回 `{records,total}`（受限身份省略 `total`）；Overview 用 `MH_PAGE=100` + `mhPage/mhTotal/mhPages`，QRT 收 `:page :page-size :total :pager-disabled @update:page`，筛选变化回第 1 页，过期页回包被守卫丢弃。
- **源内判重补凭据**：`ClusterConnSyncEngine.mergeCredentials` 在保留条目无密码时从相交条目搬用户名/密码/authType，修 UAT `es_innodealing_conn` 无凭据 → 探活 401；已有凭据不被覆盖。
- **环境别名归一**：`HostConnectionRules.normEnv` 把 `uat`/`staging` 归一为 `STAGING`、`prd`/`production`→`PROD`，STAGING 黑名单与改名规则才真正命中。
- **连接恢复旧名**：`es_excel_conn@QA` → 腾讯云QA、`es_innodealing_conn@STAGING` → 腾讯云UAT（`HostEsConnContractTest` 锁住，同集群其它 dataId 不改）。
- **浏览器/演示对齐**：`browserMonitor.queryMonitorHistory` 与 `demoApi` 同回 `total`。
- **验证**：`MonitorHistoryStoreTest` 8 项（含 track_total_hits 与 6.x 形态）、`ClusterConnSyncEngineTest` 16 项（含凭据补全与零覆盖）、`HostEsConnContractTest` 7 项（含改名与 STAGING 凭据交付）全过。

- **侧栏折叠性能**：`SideNav.vue` 移除 `transition: width` 与 `will-change: width`（`--nav-tr: 0ms`），避免宽侧栏动画驱动大表格/图表逐帧 reflow；`sideNavHidden238.spec.ts` 加源码守卫。本地 Chromium 布局基准（24 卡 + 10 行同构 DOM）：240ms width 动画 67–114 次 layout / 43–49ms，瞬时切换 1 次 layout / <0.5ms。
- **实时大屏历史趋势修复**：生产 `es_console_monitor-*` 的 `nodeName` / `index` 是动态 `text` + `keyword` 子字段；节点模式 `terms` 打在 `text` 主字段会触发 `search_phase_execution_exception`（生产 400 复现），索引级 `terms` 则按分词返回 `bond`/`onshore` 碎片。查询改走 `nodeName.keyword` / `index.keyword`，两个写入器的显式 mapping 同步为 text+keyword，旧/新索引均可聚合；新增查询体断言防回退。
- **MCP 取消竞态修复**：`McpTaskRegistry.cancel` 在 `future.cancel(true)` 之前捕获 `httpCancel`，避免工作线程被中断后 `execute.finally` 先清空引用、取消已登记却未断连接；CI `McpTaskHttpCancel1127Test` 的 2.0s 超时实锤后修复。
- **宿主形态能力迁移**：`BootMappingAutoRegistrar` 扫描 `@Document`、推导 text/keyword/date/nested 等常用 mapping，缺失字段安全登记、冲突转 `USE_ADHOC_REBUILD`；`BootAdhocRebuildService` + 控制器提供 prepare/start/status/abort/confirm-switch/retry/jobs/throttle/events，写操作受 `allow-writes` 门控。
- **验证**：`Boot3MappingAutoRegisterTest` 断言真实建索引 body 含注解字段；`Boot3AdhocRebuildTest` 走完 prepare→start→AWAIT_CONFIRM→confirm→COMPLETED 与别名切换；`BootAdhocRebuildWriteGateTest` 锁住 start/abort/confirm/retry/throttle 在 `allow-writes=false` 下一律 403（abort 会撤 ES 任务，不能再漏门控）。README/EN 的 C 节与端点表同步改为宿主形态可用。

### 上版修复(1.0.131)

- **文档与扩展产物版本统一**：MCP 工具目录截图去掉版本角标（内容仍为 18 组 / 179 action / 16 资源含 1 App）；`extensions/chrome/app` 重建为 1.0.131，与 manifest / Release zip 一致；无运行时变更。

### 上版修复(1.0.130)

- **前端依赖安全**：`ui/package-lock.json` 的 `cross-spawn` 7.0.6 → 7.1.2（CVE-2026-137199 / GHSA-ghv9-86vm-4v8m，critical，eslint dev 链）；`npm update cross-spawn` 后实测 7.1.2，Dependabot 告警关闭；无运行时变更。

### 上版修复(1.0.129)

- **服务端 MCP 冒烟进 CI**：`ServerBootSmokeTest` 新增宿主 context-path 下的 `console.html`、匿名 `/mcp` 401、service token `/mcp` 200（18 组 tools）；CI backend 车道在 release 构建后执行 `verify-server-mcp.mjs` 与 `verify-server-mcp-cancel.mjs`，覆盖 1.0.128 修复的路径/ jar 选择 / Boot 2.3 `spring.elasticsearch.rest.uris`。

### 上版修复(1.0.128)

- **服务端 MCP 冒烟脚本修复**：`verify-server-mcp.mjs` / `verify-server-mcp-cancel.mjs` 迁到 `/api`、清空 context-path、按根 pom 版本选 jar；控制集群改用 Boot 2.3 的 `spring.elasticsearch.rest.uris`。取消冒烟恢复 11/11（异步提交、短轮询、真 `_tasks/{id}/_cancel`、终态 cancelled/CLIENT）。
- **文档与扩展产物刷新**：`docs/screenshots/mcp-tool-catalog.png` 按当前控制台重拍（18 组 / 179 action / 16 资源含 1 App）；`extensions/chrome/app` 用当前源码重建，仓库内不再保留 53 页 / 旧提示词 bundle。

### 上版修复(1.0.127)

- **依赖安全**：`apps/server` 的 `mysql-connector-j` 8.0.33 → 8.4.0（CVE-2023-22102 受影响 `< 8.2.0`）；server 重新构建通过，Dependabot 高危告警随默认分支更新关闭。

### 上版修复(1.0.126)

- **boot-support 宿主认证**：`/api/cluster/health|indices|aliases|shards`、`/api/monitor-history`、`/api/adhoc-rebuild/jobs` 统一采用 `ConsoleAuthProvider` / `dev-bootstrap-auth` 判定；新增 Boot 3.5 host-auth 回归，真实宿主身份下不再误返回 401。

### 上版修复(1.0.125)

- **文档链路校准**：README / README_EN 的仓库与演示站链接统一到 `dengmeiluan/esquerystudio` 与 `dengmeiluan.github.io/esquerystudio`；MCP App URI 统一为 `ui://esquerystudio/tool-console`；页面计数统一 54 页、工具面统一 18 组 / 179 action / 15 只读资源 + 1 App / 7 提示词（README、架构、迁移、云监控、MCP 文档与扩展说明）。
- **默认端点校准**：独立服务文档/CLI/stdio 桥/控制台提示词统一使用 `http://localhost:7792/quotehub/es`（MCP `/mcp`、API `/api`、健康 `/health`）；QuoteHub 宿主示例统一为 `<host>:7788/quotehub/es/mcp`。
- **部署前置写实**：`AGENT_SETUP.md` 与三端 `deploy_and_connect` 生成器同步说明 server 形态依赖 `host.*` 共享 JWT/授权库/Redis/控制集群、无内置登录；补充 `HOST_JWT_SECRET` / `HOST_DB_*` / `REDIS_*` / `ES_CONSOLE_CONTROL_URIS` 预检项。
- **验证脚本清理**：`verify-server-mcp` / `verify-server-mcp-cancel` 的默认路径回落到 `/mcp`（不再用旧 `/esmcp`），工具组断言更新为 18。
- **boot-support 能力边界校准**：README / README_EN 的宿主形态端点表改为当前 `/api` 控制器映射，页面契约从旧「42 条」更新为 54 条 / 13 组；明确 `@Document` 自动登记与托管重建仅在完整控制台可用，boot-support 仍不扫描宿主实体；同步修正模块 README 与 pom 注释中的 53 页 / 17 组残留。
- **发布管线修复**：GitHub Packages 存在性探测改从临时空项目执行，避免 Maven reactor 把当前项目自身解析为「已发布」；此前的 POM 命中是假阳性：1.0.124 未发布包；1.0.125 用修复后的探测成功发布。

### 上版修复(1.0.123)

- **独立部署统一 `/quotehub/es` 前缀**：内层路径简化为 `/console/**`、`/api/**`、`/mcp`、`/health`；nginx `quotehub-split.conf` 前缀转发，`quotehub-legacy.conf` 保留旧路径 rewrite 过渡（仅流量重写，源码单一契约）。
- **API 前缀统一 `/api`**：`/internal/es/index/**` 全量迁移到 `/api/**`（控制台服务端、浏览器 bridge、本地 stdio MCP、宿主 iframe 代理与文档同批更新）。
- **监控索引映射修复**：`es_console_monitor-*` 的 `index/kind/scope` 显式 keyword、`idxRate/storeMb/docCount/latencyMs` 显式数值类型；`index-series` 聚合在生产控制集群实测 200（修复前 400 "Text fields are not optimised"）。

### 上版修复(1.0.122·宿主模式)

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
- **AI 接入默认端点修正**：standalone 从服务根生成端点（`/mcp`），不再落 `/esquerystudio/mcp`。
- **MCP 端点可配置**：默认 `/mcp`，`esquerystudio.mcp.path` 可改；非法值启动即失败。

### 1.0.98 基线（继续有效）

- 宿主形态 MCP 与完整控制台对等（服务 token）；修复 `es_sql` 在 7.10+ 的 400；四条 Boot 车道与全自动化发布；供应链收敛（Jackson / CodeQL `security` / Scorecard）；初版规范：单一提交 / 标签 / Release。

### 全版本 × 全形态

| 形态 | 入口 | ES 6.7–9.x | Spring Boot | MCP |
|---|---|---|---|---|
| 独立服务（宿主模式） | `esquerystudio-server-1.0.149.jar` | ✅ | 2.7 | 18 组 `/mcp` |
| 宿主嵌入 | `esquerystudio-boot-support` + 共享核心 jar | ✅ | 2.3 / 2.7 / 3.5 / 4.2 | 18 组（服务 token） |
| 完整控制台嵌入 | `esquerystudio-console` | ✅ | 2.7 | 18 组 + key 治理 |
| Chrome MV3 | `esquerystudio-chrome-1.0.149.zip` | ✅ | — | 页面内桥 |
| 本地 stdio | `esquerystudio-mcp.exe` / Node | ✅ | — | 18 组 + 资源/提示词 |

### 发行资产怎么选

| 你想要的 | 下载 |
|---|---|
| 独立进程跑控制台（宿主模式，`host.*` 配置宿主 JWT/授权库/连接同步） | `esquerystudio-server-1.0.149.jar`（`java -jar`） |
| 嵌入现有 Boot 2.3–4.2 宿主 | `esquerystudio-boot-support-1.0.149.jar` + `es-rest` / `es-engine` / `mcp-core` / `mcp-server` jar |
| 跑三个 Boot 基线演示 | `esquerystudio-console-boot2/3/4-1.0.149.jar`（默认端口 5602 / 5603 / 5604） |
| Chrome 扩展 | `esquerystudio-chrome-1.0.149.zip` |
| 离线静态演示 | `esquerystudio-static-1.0.149.zip` |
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
