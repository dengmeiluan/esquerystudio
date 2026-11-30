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

package io.github.dengmeiluan.esquerystudio.console.cloud;

import io.github.dengmeiluan.esquerystudio.console.multicluster.ConnStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 云 ES 资产/云监控统一服务。
 *
 * <p>定位：把云上实例与本地集群连接匹配起来，观测仍以连接为准；匹配后直接提供云监控
 * 原生的指标目录与时序（阿里云 CMS acs_elasticsearch、腾讯云 Monitor qce/ces）。
 * 云凭据只在服务端；所有响应不含密钥。</p>
 */
public class CloudMonitorService implements io.github.dengmeiluan.esquerystudio.console.mcp.McpCloudBridge {

    private final ESQueryStudioCloudProperties properties;
    private final ConnStore connStore;
    private final Map<String, CloudEsProvider> providers = new LinkedHashMap<>();
    private final Map<String, ProviderCache> caches = new LinkedHashMap<>();
    /** 时序短缓存：键含实例/指标/周期/统计/维度与起点，避免切台、轮询、MCP 重复打云 API。 */
    private final Map<String, MetricCacheEntry> metricCache = new ConcurrentHashMap<>();

    /** E-Mon 指标单位（官方《基础指标》口径）。 */
    static String emonUnitOf(String metric) {
        if (metric.endsWith("_qps")) return "count/s";
        if (metric.endsWith(".bytes")) return "bytes";
        if (metric.endsWith("_percent")) return "%";
        if (metric.endsWith(".count") || metric.endsWith(".total") || metric.endsWith(".primaries")) return "count";
        return "";
    }

    /** E-Mon 指标归组：index.* 进索引组，node.* 进节点组，其余集群组。 */
    static String emonKindOf(String metric) {
        if (metric.startsWith("elasticsearch-server.")) {
            /* 引擎指标：带 index tag 的归索引组（含逐索引 QPS/TPS），
               node/shard 阶段与缓存类归节点组，其余（集群元数据 / 任务 / 隔离池）归集群。 */
            /* 索引/查询/写入/合并/缓存族都受控制台「索引指标」大盘管理，统一进索引组；
               node / shard 阶段与任务/隔离池归节点组；集群元数据归集群组。 */
            if (AliyunEsCloudProvider.EMON_INDEX_TAGGED.contains(metric)
                    || metric.contains("search_") || metric.contains("bulk_")) return "index";
            if (metric.contains("query_") || metric.contains("fetch_") || metric.contains("task_")
                    || metric.contains("isolator_")) return "node";
            return "cluster";
        }
        if (metric.contains(".index.")) return "index";
        if (metric.contains(".node.") || metric.contains(".ecs.")) return "node";
        return "cluster";
    }
    /** E-Mon 指标前缀：emon:<aliyunes.elasticsearch.xxx>。 */
    public static final String EMON_PREFIX = "emon:";
    /**
     * E-Mon 官方分组（厂商「高级监控报警」7 组，与 kind 正交，供面板二级筛选）：
     * 集群 / 索引 / 节点资源 / 节点网络 / 节点磁盘 / 节点JVM / 线程池。
     * 集合与顺序对齐厂商控制台；每个分组至少 3 个指标（node-resource 恰为 3）。
     */
    static String emonGroupOf(String metric) {
        if (metric.contains(".thread_pool.")) return "thread-pool";
        if (metric.contains(".jvm.")) return "node-jvm";
        if (metric.contains("node_stats_network") || metric.endsWith("tcp_established")) return "node-network";
        if (metric.contains("node_stats_data_disk") || metric.contains("node_stats_system_disk_space_usage")
                || metric.contains("node_stats_fs_data_disk_total_usage")) return "node-disk";
        if (metric.contains(".ecs.node_stats_")) return "node-resource";
        /* index.summary.* 是集群级写入/查询汇总（厂商「集群监控」组），不是逐索引序列。 */
        if (metric.contains(".index.summary.")) return "cluster";
        if (metric.contains(".index.") || AliyunEsCloudProvider.EMON_INDEX_TAGGED.contains(metric)) return "index";
        if (metric.startsWith("elasticsearch-server.")) {
            if (metric.contains("search_") || metric.contains("bulk_")) return "index";
            return "cluster";
        }
        return "cluster";
    }
    /** 实例详情的短缓存：详情要跨地域 describe + 节点清单，单次 3~10s；切回同一台不必重付。 */
    private final Map<String, DetailCacheEntry> detailCache = new ConcurrentHashMap<>();

    public CloudMonitorService(ESQueryStudioCloudProperties properties, ConnStore connStore) {
        this.properties = properties;
        this.connStore = connStore;
        register(new AliyunEsCloudProvider(properties));
        register(new TencentEsCloudProvider(properties));
    }

    /** 测试/宿主扩展用。 */
    public CloudMonitorService(ESQueryStudioCloudProperties properties, ConnStore connStore,
                               List<CloudEsProvider> customProviders) {
        this.properties = properties;
        this.connStore = connStore;
        if (customProviders != null) for (CloudEsProvider p : customProviders) register(p);
    }

    private void register(CloudEsProvider p) {
        providers.put(p.id(), p);
        caches.put(p.id(), new ProviderCache());
    }

    public CloudEsProvider provider(String id) {
        return id == null ? null : providers.get(id.toLowerCase(Locale.ROOT));
    }

    @Override
    public boolean hasProvider(String id) {
        return provider(id) != null;
    }

    public Map<String, Object> accounts() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", properties.isEnabled());
        out.put("cacheTtlMs", properties.getCacheTtlMs());
        List<Map<String, Object>> rows = new ArrayList<>();
        for (CloudEsProvider p : providers.values()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", p.id());
            row.put("label", p.label());
            row.put("enabled", p.enabled());
            row.put("configured", p.configured());
            row.put("hint", p.configHint());
            row.put("regions", p.regions());
            rows.add(row);
        }
        out.put("providers", rows);
        return out;
    }

    public Map<String, Object> overview(boolean refresh, List<Map<String, Object>> visibleConns) {
        long now = System.currentTimeMillis();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("generatedAt", now);
        out.put("cacheTtlMs", properties.getCacheTtlMs());
        List<Map<String, Object>> provs = new ArrayList<>();
        List<Map<String, Object>> conns = visibleConns != null ? visibleConns : safeConns();
        int total = 0;
        int linked = 0;
        for (CloudEsProvider p : providers.values()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", p.id());
            row.put("label", p.label());
            row.put("enabled", p.enabled());
            row.put("configured", p.configured());
            row.put("hint", p.configHint());
            row.put("regions", p.regions());
            List<CloudInstance> instances = new ArrayList<>();
            if (!properties.isEnabled() || !p.enabled() || !p.configured()) {
                row.put("ok", false);
                row.put("instances", instances);
                row.put("warnings", Collections.emptyList());
                row.put("error", !properties.isEnabled() ? "云监控总开关已关闭（esquerystudio.cloud.enabled=false）"
                        : p.configHint());
                row.put("lastUpdatedAt", null);
                row.put("stale", false);
                provs.add(row);
                continue;
            }
            ProviderCache cache = caches.get(p.id());
            boolean needRefresh = refresh || cache.instances == null
                    || now - cache.at > Math.max(5_000L, properties.getCacheTtlMs());
            if (needRefresh) {
                synchronized (cache) {
                    long now2 = System.currentTimeMillis();
                    if (refresh || cache.instances == null
                            || now2 - cache.at > Math.max(5_000L, properties.getCacheTtlMs())) {
                        try {
                            CloudEsProvider.ListResult list = p.listInstances();
                            cache.instances = list.getInstances();
                            cache.warnings = list.getWarnings();
                            cache.error = null;
                            cache.lastOkAt = now2;
                        } catch (CloudProviderException e) {
                            cache.error = e.getMessage();
                        } catch (Exception e) {
                            cache.error = "云实例查询失败：" + e.getClass().getSimpleName();
                        }
                        cache.at = now2;
                    }
                }
            }
            /* 缓存只存云侧事实；link 按本次调用者可见连接现算——不能把上一个 callers 的
               匹配结果留在缓存里（受限调用者会看到别人的连接名，或管理员结果被降级）。 */
            instances = new ArrayList<>();
            if (cache.instances != null) {
                for (CloudInstance cachedRow : cache.instances) {
                    CloudInstance ci = cachedRow.copy();
                    ci.setLink(match(ci, conns));
                    if (ci.getLink() != null) linked++;
                    instances.add(ci);
                }
            }
            total += instances.size();
            row.put("ok", cache.error == null);
            row.put("instances", instances);
            row.put("warnings", cache.warnings == null ? Collections.emptyList() : cache.warnings);
            row.put("error", cache.error);
            row.put("lastUpdatedAt", cache.lastOkAt == 0 ? null : cache.lastOkAt);
            row.put("stale", cache.error != null && !instances.isEmpty());
            provs.add(row);
        }
        out.put("providers", provs);
        out.put("totalInstances", total);
        out.put("linkedInstances", linked);
        return out;
    }

    public Map<String, Object> detail(String providerId, String instanceId, List<Map<String, Object>> visibleConns) throws CloudProviderException {
        CloudEsProvider p = provider(providerId);
        if (p == null) throw new IllegalArgumentException("未知云厂商：" + providerId);
        if (!p.enabled() || !p.configured()) {
            throw new IllegalStateException(p.configHint() == null ? "云厂商未启用" : p.configHint());
        }
        long ttl = properties.getMetricCacheMs();
        String cacheKey = providerId + '|' + instanceId;
        CloudInstanceDetail detail = null;
        if (ttl > 0) {
            DetailCacheEntry hit = detailCache.get(cacheKey);
            if (hit != null && System.currentTimeMillis() - hit.at < ttl) detail = hit.detail;
        }
        if (detail == null) {
            detail = p.detail(instanceId);
            /* 只缓存厂商事实，不缓存 link：可见连接按调用者逐次重算，否则 A 的连接会被 B 读到。 */
            if (detail.getInstance() != null) detail.getInstance().setLink(null);
            if (ttl > 0) {
                if (detailCache.size() > 512) detailCache.clear();
                DetailCacheEntry entry = new DetailCacheEntry();
                entry.at = System.currentTimeMillis();
                entry.detail = detail;
                detailCache.put(cacheKey, entry);
            }
        }
        List<Map<String, Object>> conns = visibleConns != null ? visibleConns : safeConns();
        /* 响应里用拷贝挂 link，绝不写缓存对象。 */
        CloudInstanceDetail outDetail = copyForResponse(detail);
        if (outDetail.getInstance() != null) outDetail.getInstance().setLink(match(outDetail.getInstance(), conns));
        detail = outDetail;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("detail", detail);
        return out;
    }

    public Map<String, Object> metricCatalog(String providerId, String instanceId) throws CloudProviderException {
        CloudEsProvider p = provider(providerId);
        if (p == null) throw new IllegalArgumentException("未知云厂商：" + providerId);
        if (!p.enabled() || !p.configured()) {
            throw new IllegalStateException(p.configHint() == null ? "云厂商未启用" : p.configHint());
        }
        List<CloudMetricDef> defs = new java.util.ArrayList<>(p.metricCatalog());
        /* 阿里云「高级监控 / 引擎指标」（E-Mon）并入目录：控制台「集群监控」大盘就是这套，
           此前只接了 CMS 的 acs_elasticsearch，把这层漏掉了（2026-11-29 修正）。
           指标名以 emon: 前缀下发，查询时由 {@link #metric} 路由到 GetEmonMonitorData。 */
        if (p instanceof AliyunEsCloudProvider) {
            for (java.util.Map.Entry<String, String> e : AliyunEsCloudProvider.EMON_METRICS.entrySet()) {
                CloudMetricDef def = new CloudMetricDef();
                def.setProvider(providerId);
                def.setName(EMON_PREFIX + e.getKey());
                def.setLabel("E-Mon · " + e.getValue());
                def.setUnit(emonUnitOf(e.getKey()));
                def.setDimensions(new java.util.ArrayList<String>(
                        AliyunEsCloudProvider.EMON_INDEX_TAGGED.contains(e.getKey())
                                ? java.util.Arrays.asList("index") : java.util.Collections.<String>emptyList()));
                def.setPeriods("60,300,3600");
                def.setInstanceScoped(true);
                def.setKind(emonKindOf(e.getKey()));
                def.setGroup(emonGroupOf(e.getKey()));
                defs.add(def);
            }
        }
        int instanceScoped = 0;
        for (CloudMetricDef d : defs) if (d.isInstanceScoped()) instanceScoped++;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("provider", providerId);
        out.put("instanceId", instanceId);
        out.put("total", defs.size());
        out.put("instanceScoped", instanceScoped);
        out.put("metrics", defs);
        /* 厂商台账事实：解释「appId 族 / hotwarm 族为什么没有点」。取不到时返回空 map，
           面板退化为维度缺口提示，绝不编造结论。 */
        try {
            out.put("capabilities", p.capabilityFacts(instanceId));
        } catch (Exception e) {
            out.put("capabilities", java.util.Collections.emptyMap());
        }
        return out;
    }

    /** 阿里云 E-Mon 大盘列表（Grafana 代理；控制台「高级监控报警」的分组即这些大盘）。 */
    public List<Map<String, Object>> emonDashboards(String providerId, String instanceId) throws CloudProviderException {
        CloudEsProvider p = provider(providerId);
        if (!(p instanceof AliyunEsCloudProvider)) {
            throw new IllegalArgumentException("E-Mon 大盘仅阿里云支持");
        }
        return ((AliyunEsCloudProvider) p).emonDashboards(instanceId);
    }

    public Map<String, Object> emonDashboard(String providerId, String instanceId, String uid) throws CloudProviderException {
        CloudEsProvider p = provider(providerId);
        if (!(p instanceof AliyunEsCloudProvider)) {
            throw new IllegalArgumentException("E-Mon 大盘仅阿里云支持");
        }
        return ((AliyunEsCloudProvider) p).emonDashboard(instanceId, uid);
    }

    public CloudMetricResult metric(String providerId, String instanceId, String metric,
                                    long fromMs, long toMs, int period, String stat,
                                    Map<String, String> dimensions) throws CloudProviderException {
        return metric(providerId, instanceId, metric, fromMs, toMs, period, stat, dimensions, false);
    }

    /**
     * 全量指标覆盖审计：对目录里每个指标真实查询一次（1h/300s/avg，维度自动补全），
     * 产出「有数据 / 需选择索引 / 需补维度 / 厂商无样本 / 错误」的真实盘点。
     *
     * <p>为什么按需触发而不是随目录返回：腾讯 349 + 阿里 165 个指标全部查一遍需要几十秒，
     * 不能压进页面首屏预算。结果按实例缓存 10 分钟，用户点「全量体检」时才付这个成本。</p>
     */
    static final long COVERAGE_TTL_MS = 10 * 60 * 1000L;
    private final Map<String, Map<String, Object>> coverageCache = new ConcurrentHashMap<>();
    private final Map<String, Long> coverageAt = new ConcurrentHashMap<>();

    public Map<String, Object> coverage(String providerId, String instanceId, int hours) throws CloudProviderException {
        int h = Math.max(1, Math.min(hours, 24));
        String key = providerId + "|" + instanceId + "|" + h;
        long now = System.currentTimeMillis();
        Long at = coverageAt.get(key);
        Map<String, Object> cached = coverageCache.get(key);
        if (cached != null && at != null && now - at < COVERAGE_TTL_MS) return cached;
        Map<String, Object> cat = metricCatalog(providerId, instanceId);
        @SuppressWarnings("unchecked")
        List<CloudMetricDef> defs = (List<CloudMetricDef>) cat.get("metrics");
        final List<CloudMetricDef> all = defs == null ? java.util.Collections.<CloudMetricDef>emptyList() : defs;
        long to = now;
        long from = now - (long) h * 3600_000L;
        final List<Map<String, Object>> rows = java.util.Collections.synchronizedList(new java.util.ArrayList<Map<String, Object>>());
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "cloud-coverage");
            t.setDaemon(true);
            return t;
        });
        for (final CloudMetricDef d : all) {
            pool.submit(() -> {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("name", d.getName());
                row.put("kind", d.getKind());
                try {
                    CloudMetricResult r = metric(providerId, instanceId, d.getName(), from, to, 300, "avg",
                            java.util.Collections.<String, String>emptyMap(), false);
                    int pts = 0;
                    if (r.getSeries() != null) {
                        for (CloudMetricResult.Series s : r.getSeries()) {
                            if (s.getPoints() != null) pts += s.getPoints().size();
                        }
                    }
                    String msg = r.getMessage() == null ? "" : r.getMessage();
                    String status;
                    if (pts > 0) status = "data";
                    else if (msg.contains("index_name")) status = "needIndex";
                    else if (msg.contains("无数据") || msg.contains("无样本") || msg.contains("未上报") || msg.contains("不存在")) status = "noSample";
                    else if (msg.contains("维度")) status = "needDimension";
                    else status = "empty";
                    row.put("status", status);
                    row.put("points", pts);
                    row.put("message", msg);
                } catch (Exception e) {
                    row.put("status", "error");
                    row.put("points", 0);
                    row.put("message", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                }
                rows.add(row);
            });
            /* 腾讯监控 API 限频 50 次/秒（实测超限报 frequency limit）。
               提交节流到 ~28 次/秒，覆盖审计不会把自己打成 429。 */
            try {
                Thread.sleep(35L);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        pool.shutdown();
        try {
            pool.awaitTermination(150, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
        Map<String, Integer> summary = new LinkedHashMap<>();
        Map<String, Map<String, Integer>> byKind = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String st = String.valueOf(row.get("status"));
            String kd = String.valueOf(row.get("kind"));
            summary.put(st, summary.containsKey(st) ? summary.get(st) + 1 : 1);
            Map<String, Integer> bk = byKind.get(kd);
            if (bk == null) { bk = new LinkedHashMap<>(); byKind.put(kd, bk); }
            bk.put(st, bk.containsKey(st) ? bk.get(st) + 1 : 1);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("provider", providerId);
        out.put("instanceId", instanceId);
        out.put("generatedAt", now);
        out.put("hours", h);
        out.put("total", all.size());
        out.put("summary", summary);
        out.put("byKind", byKind);
        out.put("metrics", rows);
        if (coverageCache.size() > 64) { coverageCache.clear(); coverageAt.clear(); }
        coverageCache.put(key, out);
        coverageAt.put(key, now);
        return out;
    }

    /** 连接 ID → 云实例 ID（仅阿里云实例有映射；用已缓存实例清单，不额外打云 API）。 */
    public String cloudInstanceIdOfConn(String connId) {
        if (connId == null || connId.isEmpty()) return null;
        for (ProviderCache cache : caches.values()) {
            List<CloudInstance> list = cache.instances;
            if (list == null) continue;
            for (CloudInstance inst : list) {
                Map<String, Object> link = inst.getLink();
                Object linkConn = link == null ? null : link.get("connId");
                if (connId.equals(linkConn == null ? null : String.valueOf(linkConn))
                        && "aliyun".equals(inst.getProvider())) {
                    return inst.getInstanceId();
                }
            }
        }
        return null;
    }

    /**
     * 阿里云逐索引真值补齐：{@code elasticsearch-server.search_total/bulk_total_operations}
     * 带 {@code index:'*'} 一次拿回全部索引分序列，按索引名并入连接侧结果。
     *
     * <p>只补缺失索引、不覆盖已有连接侧数据（连接侧是 60s 差分、更贴近本产品口径）；
     * 补齐数据在 series 上标 {@code source=vendor}，前端可如实展示来源。</p>
     */
    public List<Map<String, Object>> fillAliyunEmonIndexSeries(
            List<Map<String, Object>> base, String connId, String instanceId,
            Long fromMs, Long toMs, String interval, String agg, int limit) throws CloudProviderException {
        if (instanceId == null || instanceId.isEmpty()) return base;
        CloudEsProvider p = provider("aliyun");
        if (!(p instanceof AliyunEsCloudProvider)) return base;
        long to = toMs == null || toMs <= 0 ? System.currentTimeMillis() : toMs;
        long from = fromMs == null || fromMs <= 0 ? to - 3600_000L : fromMs;
        int periodSec = intervalSeconds(interval);
        AliyunEsCloudProvider ali = (AliyunEsCloudProvider) p;
        List<Map<String, Object>> qps = ali.emonIndexSeries(instanceId,
                "elasticsearch-server.search_total", from, to, periodSec, agg, Math.max(limit, 200));
        List<Map<String, Object>> tps = ali.emonIndexSeries(instanceId,
                "elasticsearch-server.bulk_total_operations", from, to, periodSec, agg, Math.max(limit, 200));
        java.util.Map<String, Map<String, Object>> qBy = byIndex(qps);
        java.util.Map<String, Map<String, Object>> tBy = byIndex(tps);
        /* 以索引名为键重排连接侧结果,以便就地「补零」而不是把同一索引画成两张卡。 */
        java.util.Map<String, Map<String, Object>> baseBy = new java.util.LinkedHashMap<>();
        for (Map<String, Object> row : base) {
            Object n = row.get("index");
            if (n != null) baseBy.put(String.valueOf(n), row);
        }
        java.util.Set<String> all = new java.util.LinkedHashSet<>(baseBy.keySet());
        all.addAll(qBy.keySet());
        all.addAll(tBy.keySet());
        List<Map<String, Object>> out = new java.util.ArrayList<>(base.size());
        for (String index : all) {
            if (index.startsWith("esquerystudio_")) continue;
            Map<String, Object> row = baseBy.get(index);
            boolean isNew = row == null;
            if (isNew) {
                /* 系统点索引(以 . 开头)在连接侧没有、也不值得单列,仅在已被连接侧采集时展示。 */
                if (index.startsWith(".")) continue;
                row = new java.util.LinkedHashMap<>();
                row.put("index", index);
            }
            boolean useVendor = false;
            Map<String, Object> q = qBy.get(index);
            Map<String, Object> t = tBy.get(index);
            Map<String, Object> last = row.get("last") instanceof Map
                    ? new java.util.LinkedHashMap<>((Map<String, Object>) row.get("last"))
                    : new java.util.LinkedHashMap<String, Object>();
            /* 连接侧 60s 差分常常落到 0(空窗)或被 /_stats 代理截断;E-Mon 是云口径真值,只在缺失/为 0 时补位,
               有正值则保留连接侧(更贴近本产品口径),绝不把有数据的连接值改小。 */
            Double qv = q == null ? null : pointLast(q);
            Object curQ = last.get("qps");
            if (qv != null && q.get("points") != null
                    && (curQ == null || !(curQ instanceof Number) || ((Number) curQ).doubleValue() == 0d)) {
                row.put("qps", q.get("points"));
                last.put("qps", qv);
                useVendor = true;
            }
            Double tv = t == null ? null : pointLast(t);
            Object curT = last.get("idxRate");
            if (tv != null && t.get("points") != null
                    && (curT == null || !(curT instanceof Number) || ((Number) curT).doubleValue() == 0d)) {
                row.put("idxRate", t.get("points"));
                last.put("idxRate", tv);
                useVendor = true;
            }
            if (!last.isEmpty()) row.put("last", last);
            if (useVendor) row.put("source", isNew ? "vendor" : "merged");
            else if (isNew) row.put("source", "conn");
            out.add(row);
        }
        return out;
    }

    /** {@link io.github.dengmeiluan.esquerystudio.console.mcp.McpCloudBridge} hook:
        MCP es_monitor_index_series 与 REST 面板同口径补齐(按连接反查阿里云实例)。 */
    @Override
    public List<Map<String, Object>> fillIndexSeries(List<Map<String, Object>> base, String connId,
                                                     Long fromMs, Long toMs, String interval, String agg, int limit) {
        return fillIndexSeries(base, connId, null, null, fromMs, toMs, interval, agg, limit);
    }

    /** 显式实例优先：MCP 可选 provider/instanceId，避免依赖连接反查缓存；provider 缺省=aliyun。 */
    @Override
    public List<Map<String, Object>> fillIndexSeries(List<Map<String, Object>> base, String connId,
                                                     String provider, String instanceId,
                                                     Long fromMs, Long toMs, String interval, String agg, int limit) {
        try {
            if (provider != null && !provider.trim().isEmpty()
                    && !"aliyun".equalsIgnoreCase(provider.trim())) return base;
            String resolved = instanceId == null || instanceId.trim().isEmpty()
                    ? cloudInstanceIdOfConn(connId) : instanceId.trim();
            if (resolved == null) return base;
            return fillAliyunEmonIndexSeries(base, connId, resolved, fromMs, toMs, interval, agg, limit);
        } catch (Exception e) {
            return base;
        }
    }

    private static java.util.Map<String, Map<String, Object>> byIndex(List<Map<String, Object>> rows) {
        java.util.Map<String, Map<String, Object>> m = new java.util.LinkedHashMap<>();
        if (rows != null) for (Map<String, Object> r : rows) {
            Object n = r.get("index");
            if (n != null) m.put(String.valueOf(n), r);
        }
        return m;
    }

    private static Double pointLast(Map<String, Object> row) {
        Object pts = row.get("points");
        if (pts instanceof List && !((List<?>) pts).isEmpty()) {
            Object last = ((List<?>) pts).get(((List<?>) pts).size() - 1);
            if (last instanceof Map) {
                Object v = ((Map<?, ?>) last).get("v");
                if (v instanceof Number) return ((Number) v).doubleValue();
            }
        }
        return null;
    }

    /** 60s/5m/1h/1d → 秒（与 index-series interval 同语法）。 */
    private static int intervalSeconds(String interval) {
        if (interval == null || interval.isEmpty()) return 60;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\d+)([smhd])$").matcher(interval.trim());
        if (!m.matches()) return 60;
        int n = Integer.parseInt(m.group(1));
        String u = m.group(2);
        if ("m".equals(u)) return n * 60;
        if ("h".equals(u)) return n * 3600;
        if ("d".equals(u)) return n * 86400;
        return n;
    }

    /** {@code fresh=true} 时跳过时序短缓存（页面上用户主动点刷新走这条）。 */
    public CloudMetricResult metric(String providerId, String instanceId, String metric,
                                    long fromMs, long toMs, int period, String stat,
                                    Map<String, String> dimensions, boolean fresh) throws CloudProviderException {
        CloudEsProvider p = provider(providerId);
        if (p == null) throw new IllegalArgumentException("未知云厂商：" + providerId);
        if (!p.enabled() || !p.configured()) {
            throw new IllegalStateException(p.configHint() == null ? "云厂商未启用" : p.configHint());
        }
        long ttl = properties.getMetricCacheMs();
        /* E-Mon（阿里云高级监控 / 引擎指标）走官方 GetEmonMonitorData：
           指标名以 emon:<aliyunes...> 传入，其余路径不变。ProjectId=es-<账号UID>。
           （2026-11-29 实证：控制台「集群监控」大盘就是这套指标，此前我们漏接。） */
        if (metric != null && metric.startsWith(EMON_PREFIX)
                && p instanceof AliyunEsCloudProvider) {
            CloudMetricResult emon = ((AliyunEsCloudProvider) p).queryEmonMetric(
                    instanceId, metric.substring(EMON_PREFIX.length()), fromMs, toMs, period, stat,
                    dimensions == null ? java.util.Collections.<String, String>emptyMap() : dimensions);
            if (fresh || ttl <= 0) return emon;
            String emonKey = providerId + '|' + instanceId + '|' + metric + '|' + period + '|'
                    + String.valueOf(stat).toLowerCase(Locale.ROOT) + '|' + fromMs + '|' + toMs;
            long emonNow = System.currentTimeMillis();
            MetricCacheEntry emonHit = metricCache.get(emonKey);
            if (emonHit != null && emonNow - emonHit.at < ttl) return emonHit.result;
            if (metricCache.size() > 2048) metricCache.clear();
            MetricCacheEntry emonEntry = new MetricCacheEntry();
            emonEntry.at = emonNow;
            emonEntry.result = emon;
            metricCache.put(emonKey, emonEntry);
            return emon;
        }
        if (fresh || ttl <= 0) return p.queryMetric(instanceId, metric, fromMs, toMs, period, stat, dimensions);
        String key = providerId + '|' + instanceId + '|' + metric + '|' + period + '|'
                + String.valueOf(stat).toLowerCase(Locale.ROOT) + '|' + fromMs + '|' + toMs + '|'
                + (dimensions == null || dimensions.isEmpty() ? "" : new TreeMap<>(dimensions));
        long now = System.currentTimeMillis();
        MetricCacheEntry hit = metricCache.get(key);
        if (hit != null && now - hit.at < ttl) return hit.result;
        if (metricCache.size() > 2048) metricCache.clear();
        CloudMetricResult value = p.queryMetric(instanceId, metric, fromMs, toMs, period, stat, dimensions);
        MetricCacheEntry entry = new MetricCacheEntry();
        entry.at = now;
        entry.result = value;
        metricCache.put(key, entry);
        return value;
    }

    @Override
    public CloudAlarmSnapshot alarms(String providerId, String instanceId, int hours) throws CloudProviderException {
        CloudEsProvider p = provider(providerId);
        if (p == null) throw new IllegalArgumentException("未知云厂商：" + providerId);
        if (!p.enabled() || !p.configured()) {
            throw new IllegalStateException(p.configHint() == null ? "云厂商未启用" : p.configHint());
        }
        return p.alarms(instanceId, hours);
    }

    public CloudInsightSnapshot insights(String providerId, String instanceId) throws CloudProviderException {
        CloudEsProvider p = provider(providerId);
        if (p == null) throw new IllegalArgumentException("未知云厂商：" + providerId);
        if (!p.enabled() || !p.configured()) {
            throw new IllegalStateException(p.configHint() == null ? "云厂商未启用" : p.configHint());
        }
        return p.insights(instanceId);
    }

    public CloudInsightSnapshot.Section insightsPage(String providerId, String instanceId, String section,
                                                     int offset, int limit) throws CloudProviderException {
        CloudEsProvider p = provider(providerId);
        if (p == null) throw new IllegalArgumentException("未知云厂商：" + providerId);
        if (!p.enabled() || !p.configured()) {
            throw new IllegalStateException(p.configHint() == null ? "云厂商未启用" : p.configHint());
        }
        return p.insightPage(instanceId, section, offset, limit);
    }

    public void close() {
        for (CloudEsProvider p : providers.values()) {
            try { p.close(); } catch (Exception ignored) { }
        }
        providers.clear();
        caches.clear();
    }

    private List<Map<String, Object>> safeConns() {
        try {
            List<Map<String, Object>> rows = connStore == null ? null : connStore.list();
            return rows == null ? new ArrayList<Map<String, Object>>() : rows;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    /**
     * 实例 → 连接匹配。优先级：端点域名精确 > 连接主机含实例 id > 连接名等于实例名。
     * 只读连接档案的脱敏字段（host/name），不触碰密码。
     */
    static Map<String, Object> match(CloudInstance ci, List<Map<String, Object>> conns) {
        if (ci == null || conns == null || conns.isEmpty()) return null;
        String endpoint = hostOf(ci.getEndpoint());
        String vip = hostOf(ci.getVip());
        String id = lower(ci.getInstanceId());
        String name = lower(ci.getName());
        Map<String, Object> best = null;
        int bestScore = 0;
        for (Map<String, Object> conn : conns) {
            String host = hostOf(str(conn.get("host")));
            String connName = lower(str(conn.get("name")));
            String how = null;
            int score = 0;
            if ((!endpoint.isEmpty() && host.equals(endpoint)) || (!vip.isEmpty() && host.equals(vip))) {
                score = 3;
                how = "endpoint";
            } else if (!id.isEmpty() && host.contains(id)) {
                score = 2;
                how = "instanceId";
            } else if (!name.isEmpty() && connName.equals(name)) {
                score = 1;
                how = "name";
            }
            if (score > bestScore) {
                bestScore = score;
                best = new LinkedHashMap<>();
                best.put("connId", conn.get("id"));
                best.put("connName", conn.get("name"));
                best.put("connHost", conn.get("host"));
                best.put("matchedBy", how);
            }
        }
        return best;
    }

    private static String hostOf(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toLowerCase(Locale.ROOT);
        int scheme = s.indexOf("://");
        if (scheme >= 0) s = s.substring(scheme + 3);
        int slash = s.indexOf('/');
        if (slash >= 0) s = s.substring(0, slash);
        int colon = s.lastIndexOf(':');
        if (colon > -1 && s.indexOf(']') < colon) s = s.substring(0, colon);
        return s;
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }
    private static String lower(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT); }

    /** 详情响应拷贝：节点/能力列表只读共享，实例对象单独复制以承载本次调用者的 link。 */
    private static CloudInstanceDetail copyForResponse(CloudInstanceDetail src) {
        CloudInstanceDetail out = new CloudInstanceDetail();
        if (src == null) return out;
        CloudInstance ci = src.getInstance();
        if (ci != null) {
            CloudInstance copy = new CloudInstance();
            copy.setProvider(ci.getProvider());
            copy.setInstanceId(ci.getInstanceId());
            copy.setName(ci.getName());
            copy.setStatus(ci.getStatus());
            copy.setStatusText(ci.getStatusText());
            copy.setVersion(ci.getVersion());
            copy.setRegion(ci.getRegion());
            copy.setEndpoint(ci.getEndpoint());
            copy.setVip(ci.getVip());
            copy.setKibanaUrl(ci.getKibanaUrl());
            copy.setNodeCount(ci.getNodeCount());
            copy.setCreatedAt(ci.getCreatedAt());
            copy.setPaymentType(ci.getPaymentType());
            copy.setAppId(ci.getAppId());
            out.setInstance(copy);
        }
        out.setHealth(src.getHealth());
        out.setCpuPct(src.getCpuPct());
        out.setMemPct(src.getMemPct());
        out.setHeapPct(src.getHeapPct());
        out.setDiskPct(src.getDiskPct());
        out.setNodes(src.getNodes());
        out.setCapabilities(src.getCapabilities());
        out.setMessage(src.getMessage());
        return out;
    }

    private static final class DetailCacheEntry {
        volatile long at;
        volatile CloudInstanceDetail detail;
    }

    private static final class MetricCacheEntry {
        volatile long at;
        volatile CloudMetricResult result;
    }

    private static final class ProviderCache {
        volatile long at;
        volatile long lastOkAt;
        volatile List<CloudInstance> instances;
        volatile List<String> warnings;
        volatile String error;
    }
}
