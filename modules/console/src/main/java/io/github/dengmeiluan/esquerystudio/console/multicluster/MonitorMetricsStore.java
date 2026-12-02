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

package io.github.dengmeiluan.esquerystudio.console.multicluster;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.elasticsearch.client.Request;
import org.elasticsearch.client.Response;
import org.elasticsearch.client.ResponseException;
import org.elasticsearch.client.RestHighLevelClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 多集群指标读侧（指标时序批）：查询 {@code esquerystudio_monitor-yyyy.MM.dd} 日期索引族里
 * kind=metrics 的指标 doc（写入方={@link ClusterMetricsCollector} 服务端定时任务，本类纯只读）。
 *
 * <p>查询形态与 {@link MonitorHistoryStore} 同构，两处刻意不同：①恒定过滤
 * {@code term kind=metrics}（同一索引族里混居探活快照 doc，绝不能串味）；
 * ②timestamp <b>升序</b>（图表要时间正序，与审计/历史的 desc 不同）。
 * 全部过滤落 {@code bool.filter} 非评分上下文（变异锚=产物不含 {@code "must"}）；
 * size 钳 1..3000；空档（无任何日期索引）404 → 空列表。</p>
 *
 * <p><b>服务端聚合</b>（{@link #searchAgg}）：原始 60s 粒度拉 7 天 = 10080 点，超
 * {@link #MAX_SIZE} 钳制且 ASC 只留最旧——图表丢最新段，全错。改走 ES
 * {@code date_histogram} 服务端聚合（ 重构：by_group terms 分组〔cluster→connName/
 * node→nodeName〕+ by_time 桶化 + {@link #AGG_METRIC_FIELDS} 全指标子聚合；三值同返＝
 * 每字段平铺 {@code <field>Avg/Max/Min} + 标量别名 {@code <field>}），
 * 桶数=区间/interval 恒在钳内；桶记录字段名与原始 doc 同名同型，前端零改动兼容
 * （空桶 value=null → 键省略，前端缺值剔点已有）。timestamp 天然升序。</p>
 *
 * <p>R7 起兼读告警（{@link #searchAlerts}）：同一日期族里 kind=alert 的告警/恢复 doc，
 * 倒序供面板。</p>
 *
 * @author aicoding
 */
public class MonitorMetricsStore implements io.github.dengmeiluan.esquerystudio.console.mcp.McpMonitorMetricsStore {

    private static final Logger LOG = LoggerFactory.getLogger(MonitorMetricsStore.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** size 上限（指标图表一屏最多 3000 点，再大由前端缩窗）。 */
    static final int MAX_SIZE = 3000;

    /** 告警面板 size 上限（一屏 100 条，更久远的历史靠时间流逝自然滚出环形）。 */
    static final int MAX_ALERT_SIZE = 100;

    /** 索引时序一次最多返回多少个索引（生产集群实测 567 个，覆盖全量并留余量）。 */
    static final int MAX_INDEX_SERIES = 1000;

    private final java.util.function.Supplier<RestHighLevelClient> client;
    private final String indexPrefix;
    /* R6 环形用量只读查询失败节流计数（首条 WARN+静默，与采集器同口径） */
    private final AtomicLong usageWarnCount = new AtomicLong();

    public MonitorMetricsStore(java.util.function.Supplier<RestHighLevelClient> client, String indexPrefix) {
        this.client = client;
        this.indexPrefix = indexPrefix;
    }

    /**
     * R6 环形治理用量：审计+监控两个日期索引族 store.size 合计与分族占用（只读）。
     * failure → 节流告警 + 返回零值（治理条显示「不可用」，绝不反噬）。
     *
     * @param auditPrefix 审计日期索引前缀（监控族前缀取本店 {@code indexPrefix}）
     */
    public Map<String, Object> usage(String auditPrefix, long capBytes) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("auditPrefix", auditPrefix);
        out.put("monitorPrefix", indexPrefix);
        out.put("capBytes", capBytes);
        long audit = 0;
        long monitor = 0;
        try {
            Request req = new Request("GET", "/_cat/indices/"
                    + auditPrefix + "-*," + indexPrefix + "-*?format=json&bytes=b");
            Response resp = client.get().getLowLevelClient().performRequest(req);
            List<?> rows = MAPPER.readValue(
                    org.apache.http.util.EntityUtils.toString(resp.getEntity()), List.class);
            for (Object o : rows) {
                if (!(o instanceof Map)) continue;
                String name = String.valueOf(((Map<?, ?>) o).get("index"));
                long size;
                try {
                    size = Long.parseLong(String.valueOf(((Map<?, ?>) o).get("store.size")));
                } catch (NumberFormatException ignore) {
                    continue;
                }
                if (name.startsWith(auditPrefix + "-")) {
                    audit += size;
                } else if (name.startsWith(indexPrefix + "-")) {
                    monitor += size;
                }
            }
        } catch (Exception e) {
            warnUsageThrottled("列环形索引族失败", e);
        }
        out.put("auditBytes", audit);
        out.put("monitorBytes", monitor);
        out.put("totalBytes", audit + monitor);
        return out;
    }

    private void warnUsageThrottled(String where, Exception e) {
        usageWarnCount.incrementAndGet();
        if (usageWarnCount.get() == 1) {
            LOG.warn("[esquerystudio-monitor] {}（首次，后续失败仅累计不再打）：{}", where, e.getMessage(), e);
        }
    }

    /**
     * 指标查询（timestamp 升序）。
     *
     * @param connId 连接过滤（null/空=不过滤）
     * @param scope  范围过滤（cluster/node，null/空=不过滤）
     * @param size   最大条数（钳制 1..3000）
     * @param from   起始偏移
     * @param fromMs 时间下界（毫秒 epoch，null=不限）
     * @param toMs   时间上界（毫秒 epoch，null=不限）
     * @return 指标 doc 列表（键与 {@link ClusterMetricsCollector} 落档键一一对应；空档回空列表）
     */
    public List<Map<String, Object>> search(String connId, String scope, int size, int from,
                                            Long fromMs, Long toMs) {
        return search(connId, null, scope, size, from, fromMs, toMs);
    }

    /**
     *  重载：connName 精确过滤——聚合模式按 connName 分组后，前端筛选下拉拿到的是
     * 实名而非 connId，历史缺陷「下拉把实名传进 connId 参数→恒空」在此根治。
     */
    public List<Map<String, Object>> search(String connId, String connName, String scope, int size, int from,
                                            Long fromMs, Long toMs) {
        try {
            String body = buildSearchBody(connId, connName, scope, size, from, fromMs, toMs);
            Request req = new Request("POST", "/" + indexPrefix + "-*/_search");
            req.setJsonEntity(body);
            Response resp = client.get().getLowLevelClient().performRequest(req);
            Map<String, Object> raw = MAPPER.readValue(
                    org.apache.http.util.EntityUtils.toString(resp.getEntity()), Map.class);
            return MonitorHistoryStore.toRecords(raw);
        } catch (ResponseException e) {
            if (e.getResponse().getStatusLine().getStatusCode() == 404) {
                return new ArrayList<>();
            }
            throw new IllegalStateException("监控指标查询失败: " + e.getMessage(), e);
        } catch (Exception e) {
            throw new IllegalStateException("监控指标查询失败: " + e.getMessage(), e);
        }
    }

    /**
     * R7 告警读侧：查 {@code <前缀>-*} 日期族里 kind=alert 的告警/恢复 doc（写入方=
     * {@link ClusterMetricsCollector} 阈值评估，本类纯只读）。
     *
     * <p>与指标查询两处刻意不同：①恒定过滤 {@code term kind=alert}；
     * ②timestamp <b>倒序</b>（面板最新事件打头，与审计/历史同向）；size 钳 1..100；
     * 空档（无任何日期索引）404 → 空列表。</p>
     *
     * @param size 最大条数（钳制 1..100）
     * @return 告警 doc 列表（键与 {@link ClusterMetricsCollector#buildAlertDoc} 落档键一一对应）
     */
    public List<Map<String, Object>> searchAlerts(int size) {
        return searchAlerts(size, null, null);
    }

    /**
     *  时间窗重载：只取 {@code [fromMs,toMs]} 窗口内的告警/恢复 doc（图卡事件标记与
     * 可见时间域对齐用）。窗口缺省=不限。
     */
    public List<Map<String, Object>> searchAlerts(int size, Long fromMs, Long toMs) {
        try {
            Request req = new Request("POST", "/" + indexPrefix + "-*/_search");
            req.setJsonEntity(buildAlertsBody(size, fromMs, toMs));
            Response resp = client.get().getLowLevelClient().performRequest(req);
            Map<String, Object> raw = MAPPER.readValue(
                    org.apache.http.util.EntityUtils.toString(resp.getEntity()), Map.class);
            return MonitorHistoryStore.toRecords(raw);
        } catch (ResponseException e) {
            if (e.getResponse().getStatusLine().getStatusCode() == 404) {
                return new ArrayList<>();
            }
            throw new IllegalStateException("监控告警查询失败: " + e.getMessage(), e);
        } catch (Exception e) {
            throw new IllegalStateException("监控告警查询失败: " + e.getMessage(), e);
        }
    }

    /** 告警查询体组装（包内可见=测点；变异锚：产物不含 {@code "must"}）。 */
    static String buildAlertsBody(int size) {
        return buildAlertsBody(size, null, null);
    }

    /** 告警查询体组装（时间窗重载）。 */
    static String buildAlertsBody(int size, Long fromMs, Long toMs) {
        String range = "";
        if (fromMs != null || toMs != null) {
            StringBuilder inner = new StringBuilder("{");
            if (fromMs != null) {
                inner.append("\"gte\":").append(fromMs);
            }
            if (toMs != null) {
                inner.append(inner.length() > 1 ? "," : "").append("\"lte\":").append(toMs);
            }
            inner.append('}');
            range = ",{\"range\":{\"timestamp\":" + inner + "}}";
        }
        return "{\"size\":" + Math.min(Math.max(size, 1), MAX_ALERT_SIZE)
                + ",\"sort\":[{\"timestamp\":{\"order\":\"desc\"}}]"
                + ",\"query\":{\"bool\":{\"filter\":[{\"term\":{\"kind\":\"alert\"}}" + range + "]}}}";
    }

    /** 查询体组装（包内可见=测点；变异锚：纯过滤场景产物不含 {@code "must"}）。 */
    static String buildSearchBody(String connId, String scope, int size, int from, Long fromMs, Long toMs) {
        return buildSearchBody(connId, null, scope, size, from, fromMs, toMs);
    }

    static String buildSearchBody(String connId, String connName, String scope, int size, int from,
                                  Long fromMs, Long toMs) {
        List<String> filters = new ArrayList<>();
        /* 恒定过滤：同一索引族混居探活快照 doc，指标查询绝不能串味 */
        filters.add("{\"term\":{\"kind\":\"metrics\"}}");
        try {
            if (connId != null && !connId.isEmpty()) {
                filters.add("{\"term\":{\"connId\":" + MAPPER.writeValueAsString(connId) + "}}");
            }
            if (connName != null && !connName.isEmpty()) {
                filters.add("{\"term\":{\"connName\":" + MAPPER.writeValueAsString(connName) + "}}");
            }
            if (scope != null && !scope.isEmpty()) {
                filters.add("{\"term\":{\"scope\":" + MAPPER.writeValueAsString(scope) + "}}");
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        if (fromMs != null || toMs != null) {
            StringBuilder range = new StringBuilder("{");
            if (fromMs != null) {
                range.append("\"gte\":").append(fromMs);
            }
            if (toMs != null) {
                range.append(range.length() > 1 ? "," : "").append("\"lte\":").append(toMs);
            }
            range.append('}');
            filters.add("{\"range\":{\"timestamp\":" + range + "}}");
        }
        return "{\"size\":" + Math.min(Math.max(size, 1), MAX_SIZE)
                + ",\"from\":" + Math.max(from, 0)
                + ",\"sort\":[{\"timestamp\":{\"order\":\"asc\"}}]"
                + ",\"query\":{\"bool\":{\"filter\":[" + String.join(",", filters) + "]}}}";
    }

    /**
     * 指标聚合查询（服务端 date_histogram 桶化）：修 7d 档原始查询截断缺陷
     * （60s 粒度 10080 点 &gt; 3000 钳制，ASC 只留最旧丢最新）。
     *
     * @param connId   连接过滤（null/空=不过滤）
     * @param scope    范围过滤（cluster/node，null/空=不过滤）
     * @param fromMs   时间下界（毫秒 epoch，null=不限）
     * @param toMs     时间上界（毫秒 epoch，null=不限）
     * @param interval 桶宽（形如 {@code 60s/10m/1h/1d}；合法性由 controller 正则校验后传入）
     * @return 桶记录列表（组键 connName/nodeName + timestamp=桶起点毫秒 + 全指标三值同返
     *         〔{@code <field>Avg/Max/Min} + 标量别名 {@code <field>}〕，键与原始 doc 同名同型；
     *         升序；空桶 value=null 的键省略；空档回空列表）
     */
    public List<Map<String, Object>> searchAgg(String connId, String scope,
                                               Long fromMs, Long toMs, String interval) {
        return searchAgg(connId, null, scope, fromMs, toMs, interval, "avg");
    }

    /**
     *  聚合方式重载：{@code agg}="avg"|"max"（合法性由 controller 校验后传入）——
     * 阿里云每卡聚合切换（平均值/最大值）对标：max 桶捕捉瞬时尖峰（heap 突刺等）。
     *
     * <p>三值同返：{@code agg} 仅决定<b>标量别名</b> {@code <field>} 取哪个值；
     * 每字段同时平铺 {@code <field>Avg/<field>Max/<field>Min} 三键，前端逐卡本地切三值零请求。</p>
     */
    public List<Map<String, Object>> searchAgg(String connId, String scope,
                                               Long fromMs, Long toMs, String interval, String agg) {
        return searchAgg(connId, null, scope, fromMs, toMs, interval, agg);
    }

    /**
     * 索引级时序（scope=index）：按 index 分组返回每个索引的 qps/idxRate/latencyMs/storeMb 曲线。
     *
     * <p>用户需求是「看清每个索引的 QPS 与写入 TPS 明细」。厂商侧两条路都堵死：CMS/CES 的
     * Index* 指标实测 series=1/pts=0，E-Mon 传具体 indexName 也返回 0 行；所以这条路建在
     * 我们自己的采集上（{@code ClusterMetricsCollector#buildIndexDocs} 用 /_stats 差分）。</p>
     *
     * <p>{@code limit} 控制返回多少个索引（按最近一段总写入排序，默认 20，上限 100）。</p>
     */
    public List<Map<String, Object>> searchIndexSeries(String connId, String connName,
                                                      Long fromMs, Long toMs, String interval,
                                                      String agg, int limit) {
        return searchIndexSeries(connId, connName, fromMs, toMs, interval, agg, limit, null);
    }

    /** MCP 侧入口（无 connName，索引名包含过滤 q）。 */
    @Override
    public List<Map<String, Object>> searchIndexSeries(String connId, Long fromMs, Long toMs,
                                                       String interval, String agg, int limit, String q) {
        return searchIndexSeries(connId, null, fromMs, toMs, interval, agg, limit, q);
    }

    /** 带索引名过滤（前缀/包含通配）的索引时序；{@code q} 为空等价于不过滤。 */
    public List<Map<String, Object>> searchIndexSeries(String connId, String connName,
                                                      Long fromMs, Long toMs, String interval,
                                                      String agg, int limit, String q) {
        try {
            int size = Math.max(1, Math.min(limit <= 0 ? 20 : limit, MAX_INDEX_SERIES));
            String effAgg = "max".equalsIgnoreCase(agg) ? "max" : "avg";
            /* 存量索引 index 为 text+keyword 子字段；1.0.123 之后新建索引可能是纯
               keyword 主字段。用 _field_caps 选实际可聚合字段，避免升级后空图。 */
            String indexField = resolveKeywordField("index", "index.keyword");
            java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
            body.put("size", 0);
            java.util.List<Object> filters = new java.util.ArrayList<>();
            filters.add(java.util.Collections.singletonMap("term", java.util.Collections.singletonMap("kind", "metrics")));
            filters.add(java.util.Collections.singletonMap("term", java.util.Collections.singletonMap("scope", "index")));
            if (connId != null && !connId.isEmpty()) {
                filters.add(java.util.Collections.singletonMap("term", java.util.Collections.singletonMap("connId", connId)));
            }
            if (connName != null && !connName.isEmpty()) {
                filters.add(java.util.Collections.singletonMap("term", java.util.Collections.singletonMap("connName", connName)));
            }
            if (q != null && !q.trim().isEmpty()) {
                /* 必须用 index.keyword：存量索引的 index 是 text+keyword 子字段，
                   wildcard 打在 text 主字段只能匹配分词碎片。 */
                java.util.Map<String, Object> wc = new java.util.LinkedHashMap<>();
                wc.put(indexField, "*" + q.trim() + "*");
                filters.add(java.util.Collections.singletonMap("wildcard", wc));
            }
            java.util.Map<String, Object> range = new java.util.LinkedHashMap<>();
            java.util.Map<String, Object> bounds = new java.util.LinkedHashMap<>();
            if (fromMs != null) bounds.put("gte", fromMs);
            if (toMs != null) bounds.put("lte", toMs);
            if (!bounds.isEmpty()) {
                range.put("timestamp", bounds);
                filters.add(java.util.Collections.singletonMap("range", range));
            }
            body.put("query", java.util.Collections.singletonMap("bool",
                    java.util.Collections.singletonMap("filter", filters)));
            java.util.Map<String, Object> terms = new java.util.LinkedHashMap<>();
            /* 存量/新索引统一走 keyword 子字段：text 主字段 terms 会按分词返回
               "bond"/"onshore" 等碎片（生产 2026.12.01 实测），不是完整索引名。 */
            terms.put("field", indexField);
            terms.put("size", size);
            /* 按「写入量 + 查询量」优先；两者都为 0 的索引退到存储降序，
               否则空闲索引会把有流量的挤出榜单（实测 539 个索引里只有少数活跃）。 */
            java.util.Map<String, Object> order = new java.util.LinkedHashMap<>();
            order.put("idxSum", "desc");
            order.put("qpsSum", "desc");
            terms.put("order", order);
            java.util.Map<String, Object> byIndex = new java.util.LinkedHashMap<>();
            byIndex.put("terms", terms);
            java.util.Map<String, Object> aggs = new java.util.LinkedHashMap<>();
            java.util.Map<String, Object> qpsSum = new java.util.LinkedHashMap<>();
            qpsSum.put("sum", java.util.Collections.singletonMap("field", "qps"));
            aggs.put("qpsSum", qpsSum);
            java.util.Map<String, Object> idxSum = new java.util.LinkedHashMap<>();
            idxSum.put("sum", java.util.Collections.singletonMap("field", "idxRate"));
            aggs.put("idxSum", idxSum);
            /* 曲线还没成形（刚部署/只采了一轮）时也要给出当前值：
               取该索引最新一条 doc 的原始字段，前端据此先显示数字。
               top_hits 默认按 _score（全相等）取任意一条——必须显式按 timestamp 倒序，
               否则会拿到重启后首轮「无速率」的旧 doc，卡片显示 0 TPS。 */
            java.util.Map<String, Object> latest = new java.util.LinkedHashMap<>();
            java.util.Map<String, Object> latestBody = new java.util.LinkedHashMap<>();
            latestBody.put("size", 1);
            latestBody.put("sort", java.util.Collections.singletonList(
                    java.util.Collections.singletonMap("timestamp", java.util.Collections.singletonMap("order", "desc"))));
            latest.put("top_hits", latestBody);
            aggs.put("latest", latest);
            java.util.Map<String, Object> overTime = new java.util.LinkedHashMap<>();
            java.util.Map<String, Object> dateHist = new java.util.LinkedHashMap<>();
            dateHist.put("field", "timestamp");
            dateHist.put("fixed_interval", interval == null || interval.isEmpty() ? "1m" : interval);
            dateHist.put("min_doc_count", 0);
            overTime.put("date_histogram", dateHist);
            java.util.Map<String, Object> inner = new java.util.LinkedHashMap<>();
            for (String f : new String[]{"qps", "idxRate", "latencyMs", "storeMb", "docCount"}) {
                java.util.Map<String, Object> avg = new java.util.LinkedHashMap<>();
                avg.put("avg", java.util.Collections.singletonMap("field", f));
                java.util.Map<String, Object> max = new java.util.LinkedHashMap<>();
                max.put("max", java.util.Collections.singletonMap("field", f));
                inner.put(f + "Avg", avg);
                inner.put(f + "Max", max);
            }
            overTime.put("aggs", inner);
            aggs.put("overTime", overTime);
            byIndex.put("aggs", aggs);
            body.put("aggs", java.util.Collections.singletonMap("byIndex", byIndex));
            Request req = new Request("POST", "/" + indexPrefix + "-*/_search");
            req.setJsonEntity(MAPPER.writeValueAsString(body));
            Response resp = client.get().getLowLevelClient().performRequest(req);
            @SuppressWarnings("unchecked")
            java.util.Map<String, Object> raw = MAPPER.readValue(
                    org.apache.http.util.EntityUtils.toString(resp.getEntity()), java.util.Map.class);
            return parseIndexSeries(raw, effAgg);
        } catch (ResponseException e) {
            if (e.getResponse().getStatusLine().getStatusCode() == 404) return new ArrayList<>();
            throw new IllegalStateException("索引时序查询失败: " + e.getMessage(), e);
        } catch (Exception e) {
            throw new IllegalStateException("索引时序查询失败: " + e.getMessage(), e);
        }
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> parseIndexSeries(java.util.Map<String, Object> raw, String agg) {
        List<Map<String, Object>> out = new ArrayList<>();
        java.util.Map<String, Object> aggs = (java.util.Map<String, Object>) raw.get("aggregations");
        if (aggs == null) return out;
        java.util.Map<String, Object> byIndex = (java.util.Map<String, Object>) aggs.get("byIndex");
        if (byIndex == null) return out;
        List<Object> buckets = (List<Object>) byIndex.get("buckets");
        if (buckets == null) return out;
        for (Object b : buckets) {
            if (!(b instanceof java.util.Map)) continue;
            java.util.Map<String, Object> bucket = (java.util.Map<String, Object>) b;
            java.util.Map<String, Object> item = new java.util.LinkedHashMap<>();
            item.put("index", bucket.get("key"));
            /* 最新一条 doc 的标量值（曲线未成形时的兜底展示） */
            java.util.Map<String, Object> latestAgg = (java.util.Map<String, Object>) bucket.get("latest");
            if (latestAgg != null) {
                java.util.Map<String, Object> hits = (java.util.Map<String, Object>) latestAgg.get("hits");
                List<Object> hitList = hits == null ? null : (List<Object>) hits.get("hits");
                if (hitList != null && !hitList.isEmpty() && hitList.get(0) instanceof java.util.Map) {
                    java.util.Map<String, Object> src =
                            (java.util.Map<String, Object>) ((java.util.Map<String, Object>) hitList.get(0)).get("_source");
                    if (src != null) {
                        java.util.Map<String, Object> lastVals = new java.util.LinkedHashMap<>();
                        for (String f : new String[]{"qps", "idxRate", "latencyMs", "storeMb", "docCount"}) {
                            Object v = src.get(f);
                            if (v instanceof Number) lastVals.put(f, ((Number) v).doubleValue());
                        }
                        if (!lastVals.isEmpty()) item.put("last", lastVals);
                    }
                }
            }
            java.util.Map<String, Object> overTime = (java.util.Map<String, Object>) bucket.get("overTime");
            List<Object> pts = overTime == null ? null : (List<Object>) overTime.get("buckets");
            if (pts == null) continue;
            for (String f : new String[]{"qps", "idxRate", "latencyMs", "storeMb", "docCount"}) {
                List<java.util.Map<String, Object>> series = new ArrayList<>();
                for (Object p : pts) {
                    java.util.Map<String, Object> pb = (java.util.Map<String, Object>) p;
                    Object key = pb.get("key");
                    /* 指标聚合是 {value: n} 的对象，不是裸数字——直接 instanceof Number
                       永远为假，曲线会一直空（2026-11-30 实测：overTime 桶有值但前端无点）。 */
                    Object aggObj = pb.get(f + ("avg".equals(agg) ? "Avg" : "Max"));
                    Object v = aggObj instanceof java.util.Map ? ((java.util.Map<?, ?>) aggObj).get("value") : aggObj;
                    if (key == null || !(v instanceof Number)) continue;
                    java.util.Map<String, Object> point = new java.util.LinkedHashMap<>();
                    point.put("ts", ((Number) key).longValue());
                    point.put("v", ((Number) v).doubleValue());
                    series.add(point);
                }
                if (!series.isEmpty()) item.put(f, series);
            }
            out.add(item);
        }
        return out;
    }

    /**  重载：connName 精确过滤（聚合分组键=connName，前端筛选下拉传实名）。 */
    public List<Map<String, Object>> searchAgg(String connId, String connName, String scope,
                                               Long fromMs, Long toMs, String interval, String agg) {
        try {
            /* nodeName 有 text+keyword / 纯 keyword 两种存量形状；按实际 mapping 选字段。 */
            String groupField = "node".equals(scope)
                    ? resolveKeywordField("nodeName", "nodeName.keyword") : "connName";
            String body = buildAggBody(connId, connName, scope, fromMs, toMs, interval, agg, groupField);
            Request req = new Request("POST", "/" + indexPrefix + "-*/_search");
            req.setJsonEntity(body);
            Response resp = client.get().getLowLevelClient().performRequest(req);
            Map<String, Object> raw = MAPPER.readValue(
                    org.apache.http.util.EntityUtils.toString(resp.getEntity()), Map.class);
            return parseAggResponse(raw, scope);
        } catch (ResponseException e) {
            if (e.getResponse().getStatusLine().getStatusCode() == 404) {
                return new ArrayList<>();
            }
            throw new IllegalStateException("监控指标聚合查询失败: " + e.getMessage(), e);
        } catch (Exception e) {
            throw new IllegalStateException("监控指标聚合查询失败: " + e.getMessage(), e);
        }
    }

    /**
     *  全指标聚合清单：与 {@link ClusterMetricsCollector} cluster/node doc 数值字段
     * 一一对应——此前只聚合起步期六指标，历史趋势后加的卡（拒绝/GC/耗时/节点深耕七卡）
     * 在聚合模式下恒空的历史缺陷在此根治。
     */
    static final String[] AGG_METRIC_FIELDS = {
            "qps", "indexRate", "heapUsedPct", "cpuPct", "diskUsedPct",
            "nodes", "dataNodes", "indices", "shards", "unassigned",
            "writeRejected", "searchRejected", "searchLatencyMs", "indexingLatencyMs",
            "gcYoungPerMin", "gcOldPerMin", "load1m",
            "diskReadKbS", "diskWriteKbS", "diskReadIops", "diskWriteIops",
            "tpSearchActive", "tpSearchQueue", "netRxKbS", "netTxKbS",
            "tpWriteActive", "tpWriteQueue", "docsDeleted", "fielddataMb",
            "ioUtilPct", "gcYoungTimeMs", "gcOldTimeMs", "heapUsedMb",
            "primaryShards", "nodesMissing",
            "snapshotFailed", "snapshotsTotal", "snapshotFailedDelta",
            "docsTotal", "tpForceMergeActive", "tpForceMergeQueue", "tpForceMergeRejected",
            "osMemUsedPct", "fsAvailMb", "esCpuPct"};

    /**
     * 选择实际可聚合的 keyword 字段：优先 {@code base.keyword} 子字段（存量动态索引），
     * 没有时回落到主字段（1.0.123+ 显式 keyword 索引）。查询失败或无 mapping 时仍用
     * preferred，让真正的 search 请求给出原始错误，不在解析层吞掉。
     */
    private String resolveKeywordField(String base, String preferred) {
        try {
            Request req = new Request("GET", "/" + indexPrefix + "-*/_field_caps?fields="
                    + base + "," + preferred);
            Response resp = client.get().getLowLevelClient().performRequest(req);
            Map<?, ?> raw = MAPPER.readValue(
                    org.apache.http.util.EntityUtils.toString(resp.getEntity()), Map.class);
            Object fields = raw.get("fields");
            if (fields instanceof Map) {
                if (isAggregatable(((Map<?, ?>) fields).get(preferred))) {
                    return preferred;
                }
                if (isAggregatable(((Map<?, ?>) fields).get(base))) {
                    return base;
                }
            }
        } catch (Exception e) {
            LOG.debug("[esquerystudio-monitor] field_caps 解析失败，按默认字段 {}: {}",
                    preferred, e.getMessage());
        }
        return preferred;
    }

    private static boolean isAggregatable(Object capabilities) {
        if (!(capabilities instanceof List)) {
            return false;
        }
        for (Object capability : (List<?>) capabilities) {
            if (!(capability instanceof Map)) {
                continue;
            }
            Map<?, ?> cap = (Map<?, ?>) capability;
            if (Boolean.TRUE.equals(cap.get("aggregatable"))
                    && !"text".equals(String.valueOf(cap.get("type")))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 聚合查询体组装（包内可见=测点；变异锚：纯过滤场景产物不含 {@code "must"}）。
     * filter 顺序：kind 恒定 term 打头，scope/connId 可选 term，timestamp range 收尾；
     * {@code min_doc_count:0} 空桶补齐时间轴（前端缺值剔点，不跳格）。
     *
     * <p><b> 分组重构</b>：by_group terms（scope=node → nodeName，否则 connName）
     * 打头、by_time date_histogram 内嵌——此前聚合体不分组，多集群叠加与节点下钻
     * 在聚合模式下失真（全部序列挤进「未知集群」）；桶记录组键回填 connName/nodeName，
     * 与原始 doc 键名一致，前端 buildSeries 分组零改动。</p>
     *
     * <p><b>637 三值同返（方案 C）</b>：每字段产出<b>平铺三键</b>
     * {@code <field>Avg/<field>Max/<field>Min} + <b>保留原标量别名</b> {@code <field>}
     * （= 请求 {@code agg} 对应的那个值）——老前端读 {@code <field>} 零破坏；
     * {@code AGG_METRIC_FIELDS} 键数不变（改聚合非加卡）。</p>
     */
    static String buildAggBody(String connId, String scope, Long fromMs, Long toMs, String interval) {
        return buildAggBody(connId, null, scope, fromMs, toMs, interval, "avg");
    }

    static String buildAggBody(String connId, String scope, Long fromMs, Long toMs,
                               String interval, String agg) {
        return buildAggBody(connId, null, scope, fromMs, toMs, interval, agg);
    }

    static String buildAggBody(String connId, String connName, String scope, Long fromMs, Long toMs,
                               String interval, String agg) {
        return buildAggBody(connId, connName, scope, fromMs, toMs, interval, agg,
                "node".equals(scope) ? "nodeName.keyword" : "connName");
    }

    static String buildAggBody(String connId, String connName, String scope, Long fromMs, Long toMs,
                               String interval, String agg, String groupField) {
        List<String> filters = new ArrayList<>();
        /* 恒定过滤：同一索引族混居探活快照 doc，指标聚合绝不能串味 */
        filters.add("{\"term\":{\"kind\":\"metrics\"}}");
        try {
            if (scope != null && !scope.isEmpty()) {
                filters.add("{\"term\":{\"scope\":" + MAPPER.writeValueAsString(scope) + "}}");
            }
            if (connId != null && !connId.isEmpty()) {
                filters.add("{\"term\":{\"connId\":" + MAPPER.writeValueAsString(connId) + "}}");
            }
            if (connName != null && !connName.isEmpty()) {
                filters.add("{\"term\":{\"connName\":" + MAPPER.writeValueAsString(connName) + "}}");
            }
            if (fromMs != null || toMs != null) {
                StringBuilder range = new StringBuilder("{");
                if (fromMs != null) {
                    range.append("\"gte\":").append(fromMs);
                }
                if (toMs != null) {
                    range.append(range.length() > 1 ? "," : "").append("\"lte\":").append(toMs);
                }
                range.append('}');
                filters.add("{\"range\":{\"timestamp\":" + range + "}}");
            }
            /* 三值同返（方案 C）：每字段平铺 <field>Avg/Max/Min 三键 + 保留标量别名 <field>
               （= 请求 agg 参数对应的那个值）——老前端读 <field> 照常工作（向后兼容零破坏），
               前端即可逐卡本地切换 avg/max/min 三值零请求放大。 */
            String aggType = "max".equals(agg) ? "max" : "avg";
            /* groupField 由 searchAgg 按 mapping 解析（nodeName.keyword / nodeName）；静态
               构建器默认走子字段，与存量生产索引一致。 */
            StringBuilder metricAggs = new StringBuilder();
            for (String f : AGG_METRIC_FIELDS) {
                if (metricAggs.length() > 0) {
                    metricAggs.append(',');
                }
                metricAggs.append('"').append(f).append("Avg\":{\"avg\":{\"field\":\"").append(f).append("\"}}")
                        .append(",\"").append(f).append("Max\":{\"max\":{\"field\":\"").append(f).append("\"}}")
                        .append(",\"").append(f).append("Min\":{\"min\":{\"field\":\"").append(f).append("\"}}")
                        .append(",\"").append(f).append("\":{\"").append(aggType)
                        .append("\":{\"field\":\"").append(f).append("\"}}");
            }
            return "{\"size\":0"
                    + ",\"query\":{\"bool\":{\"filter\":[" + String.join(",", filters) + "]}}"
                    + ",\"aggs\":{\"by_group\":{\"terms\":{\"field\":\"" + groupField + "\",\"size\":30}"
                    + ",\"aggs\":{\"by_time\":{\"date_histogram\":{\"field\":\"timestamp\""
                    + ",\"fixed_interval\":" + MAPPER.writeValueAsString(interval)
                    + ",\"min_doc_count\":0}"
                    + ",\"aggs\":{" + metricAggs + "}}}}}}";
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * 聚合响应 → 桶记录列表（包内可见=测点）：{@code aggregations.by_group.buckets[]} 每组
     * （key=connName/nodeName 按组键名回填记录）内 {@code by_time.buckets[]} 每桶一条
     * {timestamp=桶 key 毫秒 + 指标值}；637 三值同返＝每字段落 {@code <field>Avg/Max/Min}
     * 三键 + 标量别名 {@code <field>}；value=null（空桶）的键省略（满桶三键齐、空桶三键一并省略）；
     * 桶天然升序；无 aggregations/buckets 回空列表。
     */
    static List<Map<String, Object>> parseAggResponse(Map<String, Object> esResponse, String scope) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (esResponse == null || !(esResponse.get("aggregations") instanceof Map)) {
            return out;
        }
        Object byGroup = ((Map<?, ?>) esResponse.get("aggregations")).get("by_group");
        Object groups = byGroup instanceof Map ? ((Map<?, ?>) byGroup).get("buckets") : null;
        if (!(groups instanceof List)) {
            return out;
        }
        String groupKey = "node".equals(scope) ? "nodeName" : "connName";
        for (Object g : (List<?>) groups) {
            if (!(g instanceof Map)) {
                continue;
            }
            Map<?, ?> group = (Map<?, ?>) g;
            Object groupName = group.get("key");
            Object byTime = group.get("by_time");
            Object buckets = byTime instanceof Map ? ((Map<?, ?>) byTime).get("buckets") : null;
            if (!(buckets instanceof List)) {
                continue;
            }
            for (Object o : (List<?>) buckets) {
                if (!(o instanceof Map)) {
                    continue;
                }
                Map<?, ?> bucket = (Map<?, ?>) o;
                Map<String, Object> rec = new LinkedHashMap<>();
                if (groupName != null) {
                    rec.put(groupKey, String.valueOf(groupName));
                }
                if (bucket.get("key") instanceof Number) {
                    rec.put("timestamp", Long.valueOf(((Number) bucket.get("key")).longValue()));
                }
                for (String f : AGG_METRIC_FIELDS) {
                    /* 三值同返：满桶三键齐（<field>Avg/Max/Min）+ 标量别名 <field>；
                       空桶 value=null → 三键（含别名）一并省略（沿用 putAggValue「Number 才落键」语义） */
                    putAggValue(rec, f + "Avg", bucket);
                    putAggValue(rec, f + "Max", bucket);
                    putAggValue(rec, f + "Min", bucket);
                    putAggValue(rec, f, bucket);
                }
                out.add(rec);
            }
        }
        return out;
    }

    /** 单桶单指标：avg.value 是 Number 才落键（null=空桶省略，与原始 doc 缺字段同形态）。 */
    private static void putAggValue(Map<String, Object> rec, String name, Map<?, ?> bucket) {
        Object sub = bucket.get(name);
        Object v = sub instanceof Map ? ((Map<?, ?>) sub).get("value") : null;
        if (v instanceof Number) {
            rec.put(name, v);
        }
    }

    /**
     *  最新 Top 索引快照（可选连接过滤）：取带 topIndexes 字段的最新 cluster doc，
     * 返回其 topIndexes 数组（index/qps/idxRate/storeMb/latencyMs ×≤limit，limit 参数化+
     * 查询延迟字段）；无快照 → 空列表。
     */
    public List<Map<String, Object>> searchTopIndexes(String connName, int limit) {
        return searchTopIndexes(null, connName, limit);
    }

    /** 重载：connId 优先（显示名经连接目录解析而来；存量文档 connName 为旧 dataId 时按名查不到）。 */
    public List<Map<String, Object>> searchTopIndexes(String connId, String connName, int limit) {
        try {
            Request req = new Request("POST", "/" + indexPrefix + "-*/_search");
            req.setJsonEntity(buildTopBody(connId, connName));
            Response resp = client.get().getLowLevelClient().performRequest(req);
            Map<String, Object> raw = MAPPER.readValue(
                    org.apache.http.util.EntityUtils.toString(resp.getEntity()), Map.class);
            List<Map<String, Object>> records = MonitorHistoryStore.toRecords(raw);
            if (records.isEmpty() || !(records.get(0).get("topIndexes") instanceof List)) {
                return new ArrayList<>();
            }
            Object top = records.get(0).get("topIndexes");
            List<Map<String, Object>> out = new ArrayList<>();
            for (Object o : (List<?>) top) {
                if (o instanceof Map) {
                    out.add((Map<String, Object>) o);
                }
            }
            return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
        } catch (ResponseException e) {
            if (e.getResponse().getStatusLine().getStatusCode() == 404) {
                return new ArrayList<>();
            }
            throw new IllegalStateException("Top 索引快照查询失败: " + e.getMessage(), e);
        } catch (Exception e) {
            throw new IllegalStateException("Top 索引快照查询失败: " + e.getMessage(), e);
        }
    }

    /** Top 索引查询体（包内可见=测点）：最新 1 条 cluster doc 且带 topIndexes 字段。
     *   修正：过滤键用 connName（前端集群下拉持有的是实名； 同款教训不复述）。
     *   connId 优先：显示名先经连接目录解析为 connId，存量文档 connName 为旧 dataId 时按名查不到。 */
    static String buildTopBody(String connName) {
        return buildTopBody(null, connName);
    }

    static String buildTopBody(String connId, String connName) {
        String f = "";
        try {
            if (connId != null && !connId.isEmpty()) {
                f += ",{\"term\":{\"connId\":" + MAPPER.writeValueAsString(connId) + "}}";
            }
            if (connName != null && !connName.isEmpty()) {
                f += ",{\"term\":{\"connName\":" + MAPPER.writeValueAsString(connName) + "}}";
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return "{\"size\":1,\"sort\":[{\"timestamp\":{\"order\":\"desc\"}}]"
                + ",\"query\":{\"bool\":{\"filter\":[{\"term\":{\"kind\":\"metrics\"}}"
                + ",{\"term\":{\"scope\":\"cluster\"}},{\"exists\":{\"field\":\"topIndexes\"}}" + f + "]}}}";
    }
}
