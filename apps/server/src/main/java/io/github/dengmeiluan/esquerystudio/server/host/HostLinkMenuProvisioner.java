/*
 * Copyright 2026 Meiluan Deng
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.dengmeiluan.esquerystudio.server.host;

import io.github.dengmeiluan.esquerystudio.console.multicluster.ConnStore;
import io.github.dengmeiluan.esquerystudio.console.multicluster.LinkLifecycleEvent;
import io.github.dengmeiluan.esquerystudio.platform.pages.ConsolePageCatalog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.event.EventListener;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 连接菜单供给器（通用连接菜单供给器）：
 * ESQueryStudio 新增/删除连接时（{@link ConnStore} 发 {@link LinkLifecycleEvent}），
 * 自动在 宿主的 {@code sys_menu} 注册/级联删除该连接的菜单子树——授权完全复用
 * 宿主 原生角色-菜单勾选，控制台侧不再维护第二份授权配置。
 *
 * <p>菜单形态（每连接一份，授权面板按分支勾选）：</p>
 * <pre>
 * ES连接:{name}({env})
 *  ├─ 读·观测(R1)            perms: ops:es-console:conn:{connId}:g:obs
 *  ├─ 读·数据检索(R2)         perms: …:g:query
 *  ├─ 读·深度诊断+审计(R3)    perms: …:g:deep
 *  ├─ 写·数据(W1)             perms: …:g:wdata
 *  ├─ 写·索引管理(W2)         perms: …:g:windex
 *  └─ 写·危险(W3)             perms: …:g:wdanger
 * </pre>
 *
 * <p>写入 MySQL 的 {@code sys_menu} / {@code sys_role_menu}；SQL 由
 * {@link HostJdbcRepository} 承担，本类只保留 宿主 原有的编排语义：
 * 启动清理、幂等 upsert、admin/manager 首连授权、黑名单/改名联动。</p>
 *
 * @author aicoding
 */
@Component
@Order(100)
public class HostLinkMenuProvisioner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(HostLinkMenuProvisioner.class);

    private static final String ENTRY_PERMS = "ops:es-console:view";
    private static final String CONN_DIR_FMT = "ops:es-console:conn:%s";
    private static final String CONN_GROUP_FMT = "ops:es-console:conn:%s:g:%s";
    private static final String CONN_PAGE_FMT = "ops:es-console:conn:%s:page:%s";
    private static final String CONN_WRITE_FMT = "ops:es-console:conn:%s:write:%s";
    /** 历史静态菜单前缀（清理目标）。 */
    private static final String LEGACY_DIR_PREFIX = "ops:es-console:dir:";
    private static final String LEGACY_PAGE_PREFIX = "ops:es-console:page:";
    private static final String CONN_PERMS_PREFIX = "ops:es-console:conn:";

    /** 六分支（注册顺序即授权面板顺序）：key/名称。 */
    private static final String[][] BRANCHES = {
            {"obs", "读·观测(R1)"},
            {"query", "读·数据检索(R2)"},
            {"deep", "读·深度诊断+审计(R3)"},
            {"wdata", "写·数据(W1)"},
            {"windex", "写·索引管理(W2)"},
            {"wdanger", "写·危险(W3)"},
    };

    /** 页面 → (读分支, 写分支) 归属；写分支 false = 只读页。与 宿主 逐项一致。 */
    private static final Map<String, String[]> PAGES = new LinkedHashMap<>();

    static {
        /* R1 读·观测(运维状态观测) */
        p("overview", "obs", "false");
        p("live", "obs", "false");
        p("cloud", "obs", "false");
        p("tasks", "obs", "false");
        p("task-tree", "obs", "false");
        p("topology", "obs", "false");
        p("plugins", "obs", "false");
        p("favorites", "obs", "false");
        p("workspace", "query", "false");
        p("watcher", "obs", "wdata");
        p("snapshots", "obs", "windex");
        p("slm", "obs", "windex");
        p("ilm", "obs", "windex");
        p("lifecycle", "obs", "windex");
        p("health-report", "obs", "false");
        /* R2 读·数据检索(检索与数据工具) */
        p("search", "query", "false");
        p("search-templates", "query", "windex");
        p("browser", "query", "wdata");
        p("doc-diff", "query", "false");
        p("analyze", "query", "false");
        p("analyzer-lab", "query", "false");
        p("score-explain", "query", "false");
        p("rank-debug", "query", "false");
        p("boost-tuner", "query", "false");
        p("match-matrix", "query", "false");
        p("query-xray", "query", "false");
        p("profile-flame", "query", "false");
        p("indices", "query", "windex");
        p("templates-gallery", "query", "windex");
        p("bulk", "query", "wdata");
        p("update-by-query", "query", "wdata");
        p("synonyms", "query", "wdata");
        /* R3 读·深度诊断+审计(索引结构/集群/高危页只读) */
        p("mapping", "deep", "windex");
        p("mapping-designer", "deep", "windex");
        p("config-validator", "deep", "false");
        p("diag", "deep", "false");
        p("reindex-preview", "deep", "false");
        p("remote-clusters", "deep", "windex");
        p("security", "deep", "wdanger");
        p("index-settings", "deep", "windex");
        p("aliases", "deep", "windex");
        p("optimizer", "deep", "windex");
        p("config-drift", "deep", "windex");
        p("templates", "deep", "windex");
        p("analysis-settings", "deep", "windex");
        p("cluster-settings", "deep", "windex");
        p("system", "deep", "wdanger");
        p("adhoc-rebuild", "deep", "wdanger");
        p("xmigrate", "deep", "wdanger");
        p("reindex-advanced", "deep", "wdanger");
        p("rest", "deep", "wdanger");
        p("devtools", "deep", "wdanger");
        p("mcp", "deep", "wdanger");
        p("painless-lab", "deep", "wdanger");
    }

    private static void p(String key, String readBranch, String writeBranch) {
        PAGES.put(key, new String[]{readBranch, writeBranch});
    }

    /** 全部已登记页面 key（超管授权展开用——页全集真源=本类 PAGES 表）。 */
    public static List<String> allPageKeys() {
        return new ArrayList<>(PAGES.keySet());
    }

    /** 页面写分支归属（只读页返回 null）。 */
    public static String writeBranchOf(String pageKey) {
        String[] v = PAGES.get(pageKey);
        return v == null || "false".equals(v[1]) ? null : v[1];
    }

    /** 分支级授权展开：读分支拥有的全部页面 key。 */
    public static List<String> pageKeysOfReadBranch(String branch) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, String[]> e : PAGES.entrySet()) {
            if (e.getValue()[0].equals(branch)) {
                out.add(e.getKey());
            }
        }
        return out;
    }

    /** 分支级授权展开：写分支拥有的全部页面 key。 */
    public static List<String> pageKeysOfWriteBranch(String branch) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, String[]> e : PAGES.entrySet()) {
            if (branch.equals(writeBranchOf(e.getKey()))) {
                out.add(e.getKey());
            }
        }
        return out;
    }

    private final HostJdbcRepository menuRepository;
    private final ConnStore connStore;
    private final HostConnectionRules connectionRules;
    private final Map<String, ConsolePageCatalog.Page> pageByKey = new LinkedHashMap<>();

    public HostLinkMenuProvisioner(HostJdbcRepository menuRepository,
                                       ConnStore connStore,
                                       HostConnectionRules connectionRules) {
        this.menuRepository = menuRepository;
        this.connStore = connStore;
        this.connectionRules = connectionRules == null
                ? new HostConnectionRules() : connectionRules;
        ConsolePageCatalog catalog = ConsolePageCatalog.load();
        for (ConsolePageCatalog.Page page : catalog.getPages()) {
            this.pageByKey.put(page.getKey(), page);
        }
        /* 页面契约是 starter 与供给器的唯一真源：PAGES 少一页=非 ADMIN 永远授不到该页，
           多一页=菜单树出现无对应页面的死节点。启动即 fail-fast，强制升级时同步分支表。 */
        String drift = validateContract(this.pageByKey.keySet(), PAGES.keySet());
        if (drift != null) {
            throw new IllegalStateException("[HostLinkMenu] 页面契约漂移: " + drift);
        }
    }

    /** 契约 key 集与 PAGES key 集必须完全一致；返回 null=一致，否则返回差异描述。 */
    static String validateContract(Set<String> contractKeys, Set<String> hostKeys) {
        Set<String> missing = new TreeSet<>(contractKeys);
        missing.removeAll(hostKeys);
        Set<String> extra = new TreeSet<>(hostKeys);
        extra.removeAll(contractKeys);
        if (missing.isEmpty() && extra.isEmpty()) {
            return null;
        }
        return "starter 有但 PAGES 缺失=" + missing + "；PAGES 有但 starter 无=" + extra;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            cleanupLegacyMenus();
        } catch (Exception e) {
            log.error("[HostLinkMenu] 历史菜单清理失败（继续启动，后续事件仍会补注册）: {}", e.getMessage(), e);
        }
        try {
            int policyChanged = cleanupPolicyMenus();
            log.info("[HostLinkMenu] 连接黑名单/改名清理完成: changed={}", policyChanged);
        } catch (Exception e) {
            log.error("[HostLinkMenu] 连接黑名单/改名清理失败（继续启动）: {}", e.getMessage(), e);
        }
        logPageDrift();
        registerExistingConnections();
    }

    /** 启动清理：①旧前缀静态菜单；②入口子树内所有残余（连接菜单子树豁免）。 */
    private void cleanupLegacyMenus() {
        int removed = 0;
        List<HostMenu> legacy = new ArrayList<>();
        legacy.addAll(menuRepository.selectByPermsPrefix(LEGACY_DIR_PREFIX));
        legacy.addAll(menuRepository.selectByPermsPrefix(LEGACY_PAGE_PREFIX));
        if (!legacy.isEmpty()) {
            List<Long> ids = new ArrayList<>();
            for (HostMenu menu : legacy) {
                ids.add(menu.getId());
            }
            menuRepository.deleteByMenuIds(ids);
            for (Long id : ids) {
                menuRepository.deleteById(id);
            }
            removed += ids.size();
        }

        List<HostMenu> all = menuRepository.selectAll();
        HostMenu entry = findByPerms(all, ENTRY_PERMS);
        int subtreeRemoved = 0;
        if (entry != null) {
            Map<Long, List<HostMenu>> byParent = new LinkedHashMap<>();
            for (HostMenu menu : all) {
                if (menu.getParentId() != null) {
                    byParent.computeIfAbsent(menu.getParentId(), k -> new ArrayList<>()).add(menu);
                }
            }
            List<Long> doomed = new ArrayList<>();
            collectDoomed(entry.getId(), byParent, doomed);
            if (!doomed.isEmpty()) {
                menuRepository.deleteByMenuIds(doomed);
                for (Long id : doomed) {
                    menuRepository.deleteById(id);
                }
                subtreeRemoved = doomed.size();
            }
        }
        log.info("[HostLinkMenu] 历史菜单清理完成: prefixRemoved={} subtreeRemoved={}", removed, subtreeRemoved);
    }

    /** 递归收集 rootId 子树中全部菜单 id（不含 root 自身；连接菜单子树豁免，保 ID 稳定）。 */
    private void collectDoomed(Long rootId, Map<Long, List<HostMenu>> byParent, List<Long> doomed) {
        for (HostMenu child : byParent.getOrDefault(rootId, Collections.emptyList())) {
            String perms = child.getPerms() == null ? "" : child.getPerms();
            if (perms.startsWith(CONN_PERMS_PREFIX)) {
                continue;
            }
            doomed.add(child.getId());
            collectDoomed(child.getId(), byParent, doomed);
        }
    }

    private void logPageDrift() {
        Set<String> missing = new LinkedHashSet<>();
        for (ConsolePageCatalog.Page page : pageByKey.values()) {
            if (!PAGES.containsKey(page.getKey())) {
                missing.add(page.getKey());
            }
        }
        Set<String> ghost = new LinkedHashSet<>();
        for (String key : PAGES.keySet()) {
            if (!pageByKey.containsKey(key)) {
                ghost.add(key);
            }
        }
        if (!missing.isEmpty()) {
            log.error("[HostLinkMenu] ⚠权限漂移:契约页面未注册分支归属(角色管理无法授权,端点将 403): {}", missing);
        }
        if (!ghost.isEmpty()) {
            log.error("[HostLinkMenu] ⚠权限漂移:PAGES 幽灵页(契约中不存在): {}", ghost);
        }
    }

    /** 存量连接批量注册（启动即生成菜单；未绑定控制集群时跳过，Setup 完成后事件补注册）。 */
    private void registerExistingConnections() {
        List<Map<String, Object>> existing;
        try {
            existing = connStore.list();
        } catch (Exception ex) {
            log.warn("[HostLinkMenu] 控制台尚未绑定控制集群,跳过存量连接菜单注册: {}", ex.getMessage(), ex);
            return;
        }
        int registered = 0;
        for (Map<String, Object> c : existing) {
            String connId = String.valueOf(c.get("id"));
            String name = String.valueOf(c.get("name"));
            String env = c.get("env") == null ? null : String.valueOf(c.get("env"));
            try {
                registerConn(connId, name, env);
                registered++;
            } catch (Exception ex) {
                log.error("[HostLinkMenu] 存量连接菜单注册失败 conn={}: {}", connId, ex.getMessage(), ex);
            }
        }
        log.info("[HostLinkMenu] 存量连接菜单注册完成: registered={}", registered);
    }

    /** 连接保存（新建/更新）→ 注册或刷新连接菜单子树（幂等）。 */
    @EventListener(LinkLifecycleEvent.class)
    public void onLinkLifecycle(LinkLifecycleEvent event) {
        try {
            if (event.getType() == LinkLifecycleEvent.Type.SAVED) {
                registerConn(event.getConnId(), event.getName(), event.getEnv());
            } else {
                deleteConnMenus(event.getConnId());
            }
        } catch (Exception e) {
            /* 事件通知不反噬连接保存；失败下次 SAVED 重放（注册幂等） */
            log.error("[HostLinkMenu] 连接菜单同步失败 conn={}: {}", event.getConnId(), e.getMessage(), e);
        }
    }

    /** 注册/刷新连接菜单子树（幂等：按 perms 查存在则更新 title/parent）。 */
    private void registerConn(String connId, String name, String env) {
        String endpoint = endpointOf(connId);
        if (connectionRules.isRemoved(name, null, env, endpoint)) {
            /* 黑名单连接即使仍在 ConnStore 也不得出现在权限树；已有菜单一并删掉。 */
            deleteConnMenus(connId);
            log.info("[HostLinkMenu] 黑名单连接跳过菜单注册 conn={} name={} env={}", connId, name, env);
            return;
        }
        List<HostMenu> all = menuRepository.selectAll();
        HostMenu entry = findByPerms(all, ENTRY_PERMS);
        if (entry == null) {
            log.warn("[HostLinkMenu] 入口菜单 {} 不存在,跳过连接菜单注册", ENTRY_PERMS);
            return;
        }
        String displayName = connectionRules.displayName(name, null, env, endpoint);
        String envTag = env == null || env.isEmpty() ? "" : "(" + env + ")";
        String dirTitle = HostConnectionRules.MENU_TITLE_PREFIX + displayName + envTag;
        String dirPerms = String.format(CONN_DIR_FMT, connId);
        /* 只有「首次注册的新连接」才补默认角色授权；存量连接刷新不回收管理员已撤销的叶子。 */
        boolean newConn = findByPerms(all, dirPerms) == null;
        HostMenu dir = upsert(all, dirPerms, dirTitle, entry.getId(), 0);

        Map<String, HostMenu> branchGroups = new LinkedHashMap<>();
        for (String[] branch : BRANCHES) {
            String groupPerms = String.format(CONN_GROUP_FMT, connId, branch[0]);
            branchGroups.put(branch[0], upsert(all, groupPerms, branch[1], dir.getId(), 0));
        }

        for (Map.Entry<String, String[]> e : PAGES.entrySet()) {
            String pageKey = e.getKey();
            String readBranch = e.getValue()[0];
            String canWrite = e.getValue()[1];
            ConsolePageCatalog.Page page = pageByKey.get(pageKey);
            if (page == null) {
                continue;
            }
            HostMenu readGroup = branchGroups.get(readBranch);
            if (readGroup == null) {
                continue;
            }
            upsertPage(all, String.format(CONN_PAGE_FMT, connId, pageKey),
                    page.getName(), readGroup.getId(), page.getName() + "(读)");
            if (!"false".equals(canWrite)) {
                HostMenu writeGroup = branchGroups.get(canWrite);
                if (writeGroup != null) {
                    upsertPage(all, String.format(CONN_WRITE_FMT, connId, pageKey),
                            page.getName(), writeGroup.getId(), page.getName() + "(写)");
                }
            }
        }
        if (newConn) {
            /* PROD 连接的默认授权只给读叶子：生产只读是安全默认。 */
            boolean prodReadOnly = env != null && "PROD".equalsIgnoreCase(env.trim());
            List<Long> newMenuIds = new ArrayList<>();
            for (HostMenu m : all) {
                String perms = m.getPerms();
                if (perms == null || !perms.startsWith(CONN_PERMS_PREFIX + connId)) {
                    continue;
                }
                if (prodReadOnly && perms.contains(":write:")) {
                    continue;
                }
                newMenuIds.add(m.getId());
            }
            assignToRole("admin", newMenuIds);
            assignToRole("manager", newMenuIds);
        }

        log.info("[HostLinkMenu] 连接菜单已注册 conn={} name={}", connId, name);
    }

    /** 新连接菜单自动补授 admin/manager（管理员可后续在角色管理细调）。 */
    private int assignToRole(String roleKey, List<Long> menuIds) {
        HostRole role = menuRepository.selectByRoleKey(roleKey);
        if (role == null || role.getId() == null) {
            return 0;
        }
        List<Long> owned = menuRepository.selectMenuIdsByRoleId(role.getId());
        List<Long> missing = new ArrayList<>();
        for (Long id : menuIds) {
            if (id != null && (owned == null || !owned.contains(id))) {
                missing.add(id);
            }
        }
        if (!missing.isEmpty()) {
            menuRepository.insertBatch(role.getId(), missing);
        }
        return missing.size();
    }

    private void upsertPage(List<HostMenu> all, String perms, String fallbackTitle,
                            Long parentId, String title) {
        HostMenu menu = findByPerms(all, perms);
        if (menu == null) {
            menu = new HostMenu();
            menu.setParentId(parentId);
            menu.setTitle(title);
            menu.setPerms(perms);
            menu.setType(2);
            menu.setSort(0);
            menu.setVisible(0);
            menu.setStatus(1);
            menuRepository.insert(menu);
            all.add(menu);
        } else if (!title.equals(menu.getTitle()) || !parentId.equals(menu.getParentId())) {
            menu.setTitle(title);
            menu.setParentId(parentId);
            menuRepository.update(menu);
        }
    }

    private HostMenu upsert(List<HostMenu> all, String perms, String title, Long parentId, int sort) {
        HostMenu menu = findByPerms(all, perms);
        if (menu == null) {
            menu = new HostMenu();
            menu.setParentId(parentId);
            menu.setTitle(title);
            menu.setPerms(perms);
            menu.setType(0);
            menu.setSort(sort);
            menu.setVisible(0);
            menu.setStatus(1);
            menuRepository.insert(menu);
            all.add(menu);
        } else if (!title.equals(menu.getTitle()) || !parentId.equals(menu.getParentId())) {
            menu.setTitle(title);
            menu.setParentId(parentId);
            menuRepository.update(menu);
        }
        return menu;
    }

    /** 删除连接：级联删除该连接的菜单子树与角色关联。 */
    private void deleteConnMenus(String connId) {
        String prefix = String.format(CONN_DIR_FMT, connId);
        List<HostMenu> menus = menuRepository.selectByPermsPrefix(prefix);
        if (menus.isEmpty()) {
            return;
        }
        List<Long> ids = new ArrayList<>();
        for (HostMenu menu : menus) {
            String perms = menu.getPerms() == null ? "" : menu.getPerms();
            /* selectByPermsPrefix 是前缀查询：cc-abc 会误命中 cc-abcd，必须收口到本连接子树。 */
            if (perms.equals(prefix) || perms.startsWith(prefix + ":")) {
                ids.add(menu.getId());
            }
        }
        if (ids.isEmpty()) {
            return;
        }
        menuRepository.deleteByMenuIds(ids);
        for (Long id : ids) {
            menuRepository.deleteById(id);
        }
        log.info("[HostLinkMenu] 连接菜单级联删除 conn={} menus={}", connId, ids.size());
    }

    /**
     * 启动期按黑名单/改名规则清理存量连接目录（按标题兜底，不依赖 ConnStore 里当前还查得到该连接）。
     * 黑名单整棵子树连角色关联删除；改名只更新目录 title。
     */
    private int cleanupPolicyMenus() {
        List<HostMenu> all = menuRepository.selectAll();
        int changed = 0;
        for (HostMenu menu : new ArrayList<>(all)) {
            String perms = menu.getPerms();
            if (perms == null || !perms.startsWith(CONN_PERMS_PREFIX)) {
                continue;
            }
            String connId = perms.substring(CONN_PERMS_PREFIX.length());
            if (connId.contains(":")) {
                continue; // 只看连接目录，子节点随目录级联删除
            }
            String[] parsed = HostConnectionRules.parseMenuTitle(menu.getTitle());
            if (parsed == null) {
                continue;
            }
            String name = parsed[0];
            String env = parsed[1];
            if (connectionRules.isRemoved(name, null, env, name)) {
                deleteConnMenus(connId);
                changed++;
                continue;
            }
            String alias = connectionRules.displayName(name, null, env, name);
            if (alias != null && !alias.equals(name)) {
                String envTag = env == null || env.isEmpty() ? "" : "(" + env + ")";
                menu.setTitle(HostConnectionRules.MENU_TITLE_PREFIX + alias + envTag);
                menuRepository.update(menu);
                changed++;
            }
        }
        return changed;
    }

    /** 连接当前端点（ConnStore 不可读时返回 null，黑名单仍可按名称/环境命中）。 */
    private String endpointOf(String connId) {
        try {
            io.github.dengmeiluan.esquerystudio.console.xmigrate.RemoteClusterConn conn = connStore.get(connId);
            if (conn == null) {
                return null;
            }
            return conn.getScheme() + "://" + conn.getHost() + ":" + conn.getPort();
        } catch (Exception e) {
            return null;
        }
    }

    private HostMenu findByPerms(List<HostMenu> menus, String perms) {
        for (HostMenu menu : menus) {
            if (perms.equals(menu.getPerms())) {
                return menu;
            }
        }
        return null;
    }
}
