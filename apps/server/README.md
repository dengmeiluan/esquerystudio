# esquerystudio-server

ESQueryStudio 的独立部署形态：一个可启动 jar，自带 Web 服务器与 Elasticsearch 客户端栈，
不需要把控制台嵌进宿主应用。Kibana 式交付，但面向的是搜索运维与索引生命周期。

默认形态是 **宿主模式**：独立端口 + nginx 按路径转发，登录复用宿主应用的 JWT，
用户/角色/菜单授权读写宿主库，连接同步与菜单供给由本服务自己的后台任务完成。
本服务不提供 Setup 向导、内置账号登录或 SQLite 独立部署形态。

宿主适配面向「已有后台系统 + 用户/角色/菜单表」的通用场景：JWT 共享密钥、宿主授权库、
令牌黑名单前缀、连接中心同步地址与表名全部通过 `host.*` 配置注入，不依赖任何特定宿主实现。

## 构建

在仓库根（reactor）构建即可，不需要单独 install：

```bash
./mvnw -pl apps/server -am -DskipTests -Dconsole.build.skip=true package
# 产物：apps/server/target/esquerystudio-server-<version>.jar
```

`ServerPomContractTest`（保留历史类名）守卫 server 模块的可执行 jar 纪律：
repackage 永远生效，`esquerystudio-console` 依赖版本由 reactor 统一。

## 运行（宿主模式）

```bash
# 先按下方环境变量准备好宿主库 / Redis / 控制集群
java -jar apps/server/target/esquerystudio-server-<version>.jar
```

| 面 | 位置 |
|---|---|
| 控制台入口 | `http://127.0.0.1:7792/quotehub/es/console/index.html` |
| 控制台静态资源 | `/quotehub/es/console/` |
| 控制台 API | `/quotehub/es/api/` |
| MCP 端点 | `/quotehub/es/mcp` |
| 健康检查 | `GET /quotehub/es/health`（不经过 `/api/**` 鉴权） |
| 监听 | `${ES_CONSOLE_ADDRESS:127.0.0.1}:${ES_CONSOLE_PORT:7792}`，context-path `${ES_CONSOLE_CONTEXT_PATH:/quotehub/es}` |

### 环境变量

| 变量 | 默认/说明 |
|---|---|
| `ES_CONSOLE_PORT` | `7792` |
| `ES_CONSOLE_ADDRESS` | `127.0.0.1`（对外经 nginx） |
| `ES_CONSOLE_CONTEXT_PATH` | `/quotehub/es`，必须与 nginx location 前缀逐字一致 |
| `HOST_JWT_SECRET` | **必填**，与宿主签发 token 的密钥完全一致（HS256，至少 32 字节） |
| `HOST_TOKEN_BLACKLIST_PREFIX` | 宿主 token 撤销黑名单前缀（如 `host:blacklist:`）；留空只验签 |
| `HOST_DB_URL` / `HOST_DB_USERNAME` / `HOST_DB_PASSWORD` | 宿主授权库（MySQL，与 QuoteHub 主库相同） |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` / `REDIS_DATABASE` | 与宿主共用 Redis |
| `ES_CONSOLE_CONTROL_URIS` | 控制集群地址，默认 `http://localhost:9200` |
| `HOST_INFRA_SYNC_URL` | 宿主连接中心根地址（如 `http://127.0.0.1:7791`）；留空则不做连接同步 |
| `HOST_INFRA_SYNC_TOKEN` | 连接中心内部同步令牌（头 `X-Infra-Sync-Token`），不下发浏览器 |
| `HOST_INFRA_SYNC_PATH` | 同步接口路径，默认 `/quotehub/infra/internal/sync/es-connections` |
| `ES_CONSOLE_MCP_PATH` | MCP 路径，默认 `/mcp`（对外 `/quotehub/es/mcp`） |
| `HOST_TABLE_USER` / `HOST_TABLE_ROLE` / `HOST_TABLE_USER_ROLE` / `HOST_TABLE_MENU` / `HOST_TABLE_ROLE_MENU` | 授权表名，默认 `sys_user` / `sys_role` / `sys_user_role` / `sys_menu` / `sys_role_menu` |
| `ES_CONSOLE_CONN_SECRET` | 连接密码加密密钥（base64 32 字节），多实例/与宿主共享时必填 |
| `ES_CONSOLE_TOKEN_SECRET` | 控制台内部 token HMAC 密钥（多实例一致性；宿主模式下不参与用户登录） |
| `ES_CONSOLE_MCP_KEY_ENCRYPTION_KEY` | MCP key 落盘加密主密钥 |

### nginx（按路径转发，避免抢走宿主业务 API）

```nginx
# 单条前缀即可覆盖：console 静态页 / api / mcp / health 都在 /quotehub/es/ 下
location ^~ /quotehub/es/ { proxy_pass http://127.0.0.1:7792; }
```

`proxy_pass` 末尾不要带 `/`，否则 context-path 会被剥掉；`ES_CONSOLE_CONTEXT_PATH`
与 location 前缀必须逐字一致（默认都是 `/quotehub/es`）。WebSocket 升级头按常规
`Upgrade` / `Connection` 透传（控制台 API 当前为 HTTP，无独立 WS 路由）。

### 与控制面共享的硬约束

1. **控制集群索引名必须逐字一致**：`es_console_conn`、`es_console_user`、
   `es_console_ops_audit`、`es_console_monitor`。任一处改名都会让存量连接、用户、
   审计与监控历史在新服务里“消失”。
2. **`ES_CONSOLE_CONN_SECRET` 必须与既有控制台相同**，否则本服务解不开已有连接密码
   （连接中心同步会重新写入，但手工档案会不可用）。多实例必须显式配置，不能依赖
   自动生成的 `~/.esquerystudio/.../conn.key`。
3. **`HOST_JWT_SECRET` 必须与宿主签发密钥相同**，否则宿主令牌一律验签失败。
4. **MCP key 加密密钥与宿主持平**，MCP key 才能跨服务读取；`ES_CONSOLE_TOKEN_SECRET`
   在同域下也应保持一致。
5. 宿主库账号至少需要：用户/角色/用户角色/菜单/角色菜单五张表的 `SELECT`，
   以及菜单表与角色菜单表的 `INSERT` / `UPDATE` / `DELETE`（连接菜单供给）。

### 后台任务

| 任务 | 行为 |
|---|---|
| `HostEsConnContributor` | 调连接中心 `GET {sync-url}{sync-path}`，HTTP 失败只 WARN + 空轮 |
| `ClusterConnSyncEngine`（starter 自动配置） | `conn-sync.enabled=true` 时周期 upsert 连接档案；不覆盖引擎 Bean |
| `HostLinkMenuProvisioner` | 启动清理历史静态菜单、按连接注册六分支菜单子树；监听 `LinkLifecycleEvent` 增量维护；新连接自动授权 admin/manager（PROD 只给读叶） |
| `HostConnPolicyRunner` | 启动期执行黑名单/改名规则：同步档案软删、手工档案物理删除、命中改名规则刷新显示名 |
| `ConnHealthProber` | 周期探活连接档案（`conn-probe-enabled`） |

### 登录与权限

- 控制台请求携带 `X-Es-Host-Token: <宿主 JWT>`；本服务做 HS256 验签 →
  Redis 黑名单 → 宿主用户表 `status=1` → 角色映射（admin→ADMIN、manager→OPERATOR、
  其余→VIEWER）→ `grantedPages`（按宿主连接菜单授权展开）。
- `esquerystudio.elasticsearch.console.auth.builtin-login-enabled=false` 已显式关闭：
  有宿主委托时默认兜底账号 `admin` / `esquerystudio` 可绕过宿主鉴权拿到本地
  ADMIN，必须关闭。**本服务不提供内置登录入口。**
- 无 `X-Es-Host-Token` 或令牌无效时，控制台返回未认证；不会回落本地账号。
- 本服务不记录 JWT、连接密码或 MCP key；连接密码只在内存流转。

### 健康检查

```bash
curl -s http://127.0.0.1:7792/quotehub/es/health
# {"code":200,"data":{"status":"UP","redis":"UP","db":"UP"}}
```

`status` 表示进程存活（恒为 `UP`）；`redis` / `db` 分别表示依赖可达性，
HTTP 状态始终 200，便于 nginx/探针区分“进程活着”与“依赖降级”。

## 与嵌入式形态的关系

`esquerystudio-server` 只做「启动 + 自带运行时栈 + 通用宿主适配」，全部控制台能力来自
`esquerystudio-console`（传递 `esquerystudio-platform`）。宿主应用不需要 server 模块，
直接依赖 `esquerystudio-console`，或用 `esquerystudio-boot-support` 自动装配。
需要换一套用户/菜单模型时，实现 `ConsoleAuthDelegate` 与 `ClusterConnContributor` 两个接口
即可，server 里的 `host` 包是可直接复制的参考实现。
