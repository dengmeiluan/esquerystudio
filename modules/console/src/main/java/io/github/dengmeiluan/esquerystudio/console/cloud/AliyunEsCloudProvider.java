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
import com.aliyun.auth.credentials.Credential;
import com.aliyun.auth.credentials.provider.ICredentialProvider;
import com.aliyun.auth.credentials.provider.StaticCredentialProvider;
import com.aliyun.sdk.service.elasticsearch20170613.AsyncClient;
import com.aliyun.sdk.service.elasticsearch20170613.models.DescribeElasticsearchHealthRequest;
import com.aliyun.sdk.service.elasticsearch20170613.models.DescribeElasticsearchHealthResponse;
import com.aliyun.sdk.service.elasticsearch20170613.models.DescribeInstanceRequest;
import com.aliyun.sdk.service.elasticsearch20170613.models.DescribeInstanceResponse;
import com.aliyun.sdk.service.elasticsearch20170613.models.DescribeInstanceResponseBody;
import com.aliyun.sdk.service.elasticsearch20170613.models.ListAllNodeRequest;
import com.aliyun.sdk.service.elasticsearch20170613.models.ListAllNodeResponse;
import com.aliyun.sdk.service.elasticsearch20170613.models.ListAllNodeResponseBody;
import com.aliyun.sdk.service.elasticsearch20170613.models.ListInstanceRequest;
import com.aliyun.sdk.service.elasticsearch20170613.models.ListInstanceResponse;
import com.aliyun.sdk.service.elasticsearch20170613.models.ListInstanceResponseBody;
import darabonba.core.client.ClientOverrideConfiguration;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.util.Base64;
import java.util.UUID;
/**
 * 阿里云 Elasticsearch 资产适配（官方 SDK {@code alibabacloud-elasticsearch20170613}）。
 *
 * <p>只读：ListInstance / DescribeInstance / ListAllNode / DescribeElasticsearchHealth。
 * 监控大屏的时序数据仍由连接档案采集，这里提供实例与节点快照用于“实例→连接”匹配与交叉核对。</p>
 */
public class AliyunEsCloudProvider implements CloudEsProvider {
    private final ESQueryStudioCloudProperties.Aliyun cfg;
    private final List<String> regions;
    private final String ak;
    private final String sk;
    /** 国际站第二账号：另一套 AK/SK 与地域；空 = 未配置，所有国际逻辑短路。 */
    private final ESQueryStudioCloudProperties.AliyunIntl intlCfg;
    private final List<String> intlRegions;
    private final String intlAk;
    private final String intlSk;
    private final Map<String, AsyncClient> clients = new ConcurrentHashMap<>();
    /** 实例 → 地域记忆：老式域名不含地域段，逐地域 describe/health 探测单台要 3~10s；探明一次即可复用。 */
    private final Map<String, String> regionMemory = new ConcurrentHashMap<>();
    /** 账号 UID（E-Mon ProjectId = es-<UID>）：从 CMS 指标标签里自动发现，一次缓存。 */
    private volatile String accountUid;
    /** 已知实例 ID 样本（UID 探测时用来构造一次 CMS 查询）。 */
    private volatile String uidProbeInstanceId;
    private final ExecutorService regionPool;
    private volatile ICredentialProvider credentialProvider;
    private volatile com.aliyun.sdk.service.cms20190101.AsyncClient cmsClient;
    private volatile List<CloudMetricDef> metricCatalog;
    private volatile long metricCatalogAt;
    private volatile List<com.aliyun.sdk.service.cms20190101.models.DescribeMetricRuleListResponseBody.Alarm> alarmRules;
    private volatile long alarmRulesAt;
    private static final long CATALOG_TTL_MS = 10L * 60_000L;
    private static final long ALARM_RULES_TTL_MS = 60_000L;
    private static final String CMS_NAMESPACE = "acs_elasticsearch";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Logger logger = LoggerFactory.getLogger(AliyunEsCloudProvider.class);
    /** 扩展观测整包并发度：9 个面各一次只读 API，8 线程让最慢的真实面决定整包耗时。 */
    private static final int INSIGHTS_FACE_THREADS = 8;
    /** E-Mon 大盘/告警的负结果（未开通/未授权）是稳定状态；缓存 10 分钟，避免每次重付 ~6.5s×2。 */
    private static final long INSIGHTS_NEGATIVE_TTL_MS = 10L * 60_000L;
    private static final String[] INSIGHT_FACE_KEYS = {
            "indices", "shardRecoveries", "events", "logs", "dynamicSettings",
            "diagnose", "emonDashboards", "emonAlerts", "snapshotRepos",
    };
    /** instanceId|face → 上次确认不可用的 state/note。只放负结果，正向结果不缓存。 */
    private final Map<String, InsightNegative> insightsNegative = new ConcurrentHashMap<>();
    /** 列表型云资产面（索引清单/快照仓库）：厂商接口单次 2~3s，60s 内复用；与实例清单 30s 缓存同语义。 */
    private static final long INSIGHTS_ASSET_TTL_MS = 60_000L;
    private final Map<String, InsightAsset> insightsAsset = new ConcurrentHashMap<>();

    private static final class InsightAsset {
        final CloudInsightSnapshot.State state;
        final String note;
        final int total;
        final List<Map<String, Object>> rows;
        final long at;

        InsightAsset(CloudInsightSnapshot.State state, String note, int total,
                     List<Map<String, Object>> rows, long at) {
            this.state = state;
            this.note = note;
            this.total = total;
            this.rows = rows;
            this.at = at;
        }
    }

    private static final class InsightNegative {
        final CloudInsightSnapshot.State state;
        final String note;
        final long at;

        InsightNegative(CloudInsightSnapshot.State state, String note, long at) {
            this.state = state;
            this.note = note;
            this.at = at;
        }
    }
    public AliyunEsCloudProvider(ESQueryStudioCloudProperties properties) {
        this.cfg = properties.getAliyun();
        this.regions = properties.resolvedAliyunRegions();
        this.ak = properties.resolvedAliyunAccessKeyId();
        this.sk = properties.resolvedAliyunAccessKeySecret();
        this.intlCfg = properties.getAliyunIntl() == null
                ? new ESQueryStudioCloudProperties.AliyunIntl() : properties.getAliyunIntl();
        this.intlRegions = properties.resolvedAliyunIntlRegions();
        this.intlAk = properties.resolvedAliyunIntlAccessKeyId();
        this.intlSk = properties.resolvedAliyunIntlAccessKeySecret();
        this.regionPool = Executors.newFixedThreadPool(4, new ThreadFactory() {
            @Override public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "esq-cloud-aliyun");
                t.setDaemon(true);
                return t;
            }
        });
    }
    @Override public String id() { return "aliyun"; }
    @Override public String label() { return "阿里云 Elasticsearch"; }
    @Override public boolean enabled() { return cfg.isEnabled(); }
    @Override public boolean configured() {
        return (ak != null && sk != null) || intlConfigured();
    }

    /** 国际站第二账号是否可用（有一套完整 AK/SK 且未被显式关闭）。 */
    boolean intlConfigured() {
        return intlCfg != null && intlCfg.isEnabled() && intlAk != null && intlSk != null;
    }
    @Override public String configHint() {
        if (!cfg.isEnabled()) return "阿里云接入已在配置中关闭（esquerystudio.cloud.aliyun.enabled=false）";
        if (ak == null || sk == null) {
            return "未配置阿里云 AK/SK：设置环境变量 ALIBABA_CLOUD_ACCESS_KEY_ID / ALIBABA_CLOUD_ACCESS_KEY_SECRET，"
                    + "或 esquerystudio.cloud.aliyun.access-key-id / access-key-secret";
        }
        return null;
    }
    @Override public List<String> regions() { return regions; }
    private static final long CALL_TIMEOUT_SEC = 25L;
    @Override
    public ListResult listInstances() throws CloudProviderException {
        List<String> regions = this.regions;
        boolean domestic = ak != null && !ak.trim().isEmpty() && sk != null && !sk.trim().isEmpty() && cfg.isEnabled();
        if (domestic && (regions == null || regions.isEmpty())) {
            throw new CloudProviderException(id(), "未配置阿里云地域（esquerystudio.cloud.aliyun.regions / ALIYUN_ES_REGIONS）");
        }
        List<Future<RegionResult>> futures = new ArrayList<>();
        if (domestic) {
            for (final String region : regions) {
                futures.add(regionPool.submit(new java.util.concurrent.Callable<RegionResult>() {
                    @Override public RegionResult call() {
                        try {
                            return new RegionResult(region, fetchRegion(region), null);
                        } catch (Throwable t) {
                            return new RegionResult(region, new ArrayList<CloudInstance>(), rootMessage(t));
                        }
                    }
                }));
            }
        }
        List<CloudInstance> all = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        int failed = 0;
        for (Future<RegionResult> f : futures) {
            try {
                RegionResult rr = f.get(CALL_TIMEOUT_SEC + 10L, TimeUnit.SECONDS);
                all.addAll(rr.instances);
                if (rr.error != null) {
                    failed++;
                    warnings.add(rr.region + "：" + rr.error);
                }
            } catch (TimeoutException te) {
                f.cancel(true);
                failed++;
                warnings.add("地域查询超时");
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new CloudProviderException(id(), "阿里云实例查询被中断", ie);
            } catch (ExecutionException ee) {
                failed++;
                warnings.add(rootMessage(ee.getCause() == null ? ee : ee.getCause()));
            }
        }
        if (failed > 0 && all.isEmpty()) {
            throw new CloudProviderException(id(), "阿里云实例查询失败：" + join(warnings));
        }
        /* 国际站第二账号：ES 控制面 API 未开放公网入口，实例清单改由国际 CMS 的
           DescribeMetricLast 自动发现 clusterId；失败只记 warning，不影响国内结果。 */
        if (intlConfigured()) {
            try {
                all.addAll(intlInstances());
            } catch (Exception e) {
                warnings.add("阿里云国际站：" + rootMessage(e));
            }
        }
        Collections.sort(all, new java.util.Comparator<CloudInstance>() {
            @Override public int compare(CloudInstance a, CloudInstance b) {
                int r = safe(a.getRegion()).compareTo(safe(b.getRegion()));
                return r != 0 ? r : safe(a.getName()).compareToIgnoreCase(safe(b.getName()));
            }
        });
        return new ListResult(all, warnings);
    }
    private static class RegionResult {
        final String region;
        final List<CloudInstance> instances;
        final String error;
        RegionResult(String region, List<CloudInstance> instances, String error) {
            this.region = region; this.instances = instances; this.error = error;
        }
    }

    // ----------------------------------------------------------------------------------
    // 国际站第二账号（独立 AK/SK 与地域）：ES 控制面 API 未开放公网入口，实例发现与指标全走国际 CMS。

    private final Map<String, List<String>> intlClusterCache = new ConcurrentHashMap<>();
    private final Map<String, Long> intlClusterCacheAt = new ConcurrentHashMap<>();
    private static final long INTL_CLUSTER_TTL_MS = 60_000L;
    private org.apache.http.impl.client.CloseableHttpClient intlHttp;

    /** 国际站 CMS 地域 → RPC 域名：metrics.<region>.aliyuncs.com 按账号路由到国际站数据。 */
    private String intlCmsHost(String region) {
        String r = region == null || region.isEmpty()
                ? (intlRegions == null || intlRegions.isEmpty() ? "ap-southeast-1" : intlRegions.get(0))
                : region;
        return "metrics." + r + ".aliyuncs.com";
    }

    /** 国际站 CMS 签名 RPC（POP 风格 HMAC-SHA1，与官方 SDK 同算法；不依赖 SDK 的 endpoint 覆盖能力）。 */
    private Map<String, Object> intlCms(String region, Map<String, String> params) throws Exception {
        Map<String, String> p = new LinkedHashMap<>(params);
        p.put("AccessKeyId", intlAk);
        p.put("Format", "JSON");
        p.put("SignatureMethod", "HMAC-SHA1");
        p.put("SignatureVersion", "1.0");
        p.put("SignatureNonce", UUID.randomUUID().toString().replace("-", ""));
        p.put("Timestamp", DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")
                .withZone(ZoneOffset.UTC).format(java.time.Instant.now()));
        List<String> keys = new ArrayList<>(p.keySet());
        Collections.sort(keys);
        StringBuilder query = new StringBuilder();
        for (String k : keys) {
            if (query.length() > 0) query.append('&');
            query.append(pct(k)).append('=').append(pct(p.get(k)));
        }
        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec((intlSk + "&").getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
        String sig = Base64.getEncoder().encodeToString(mac.doFinal(
                ("GET&%2F&" + pct(query.toString())).getBytes(StandardCharsets.UTF_8)));
        String url = "https://" + intlCmsHost(region) + "/?" + query + "&Signature=" + pct(sig);
        org.apache.http.HttpResponse resp = intlHttp().execute(
                new org.apache.http.client.methods.HttpGet(url));
        try {
            int status = resp.getStatusLine().getStatusCode();
            String bodyText = org.apache.http.util.EntityUtils.toString(resp.getEntity());
            if (status / 100 != 2) {
                throw new CloudProviderException(id(), "阿里云国际站监控查询失败（HTTP " + status + "）："
                        + abbreviate(bodyText, 240));
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> out = MAPPER.readValue(bodyText, Map.class);
            if (Boolean.FALSE.equals(out.get("Success"))) {
                throw new CloudProviderException(id(), "阿里云国际站监控查询失败：" + out.get("Message"));
            }
            return out;
        } finally {
            org.apache.http.util.EntityUtils.consumeQuietly(resp.getEntity());
        }
    }

    private synchronized org.apache.http.impl.client.CloseableHttpClient intlHttp() {
        if (intlHttp == null) {
            intlHttp = org.apache.http.impl.client.HttpClients.custom()
                    .setDefaultRequestConfig(org.apache.http.client.config.RequestConfig.custom()
                            .setConnectTimeout(8_000).setSocketTimeout(25_000).build())
                    .build();
        }
        return intlHttp;
    }

    private static String pct(String s) {
        try {
            return java.net.URLEncoder.encode(s == null ? "" : s, "UTF-8")
                    .replace("+", "%20").replace("*", "%2A").replace("%7E", "~");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String abbreviate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    /** 国际账号可见的 ES 集群（CMS ClusterNodeCount 的 clusterId 维度自动枚举，60s 缓存）。 */
    List<String> intlClusterIds(String region) throws Exception {
        String key = region == null ? "" : region;
        Long at = intlClusterCacheAt.get(key);
        List<String> cached = intlClusterCache.get(key);
        if (cached != null && at != null && System.currentTimeMillis() - at < INTL_CLUSTER_TTL_MS) {
            return cached;
        }
        Map<String, String> params = new LinkedHashMap<>();
        params.put("Action", "DescribeMetricLast");
        params.put("Version", "2019-01-01");
        params.put("Namespace", CMS_NAMESPACE);
        params.put("MetricName", "ClusterNodeCount");
        params.put("Period", "300");
        Map<String, Object> d = intlCms(region, params);
        List<String> ids = new ArrayList<>();
        Object dp = d.get("Datapoints");
        if (dp instanceof String && !((String) dp).trim().isEmpty()) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> rows = MAPPER.readValue((String) dp, List.class);
            java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
            for (Map<String, Object> row : rows) {
                Object id = row == null ? null : row.get("clusterId");
                if (id != null && seen.add(String.valueOf(id))) ids.add(String.valueOf(id));
            }
        }
        intlClusterCache.put(key, ids);
        intlClusterCacheAt.put(key, System.currentTimeMillis());
        return ids;
    }

    /**
     * 国际站实例清单：clusterId 来自 CMS 自动枚举；节点数/运行状态用 CMS 指标补齐，
     * 取不到就留空（不伪造）。域名按厂商约定拼 {@code <clusterId>.elasticsearch.aliyuncs.com}，
     * 与连接档案的主机同形，{@code CloudMonitorService.match} 的 instanceId 包含规则可直接命中。
     */
    List<CloudInstance> intlInstances() throws Exception {
        List<CloudInstance> out = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>();
        for (String region : intlRegions) {
            try {
                all.addAll(intlClusterIds(region));
            } catch (Exception e) {
                warnings.add(region + "：" + rootMessage(e));
            }
        }
        if (all.isEmpty() && !warnings.isEmpty()) {
            throw new CloudProviderException(id(), "阿里云国际站实例发现失败：" + join(warnings));
        }
        for (String id : all) {
            String region = intlRegionOf(id);
            CloudInstance ci = new CloudInstance();
            ci.setProvider(id());
            ci.setInstanceId(id);
            ci.setName(id);
            ci.setRegion(region);
            ci.setEndpoint(id + ".elasticsearch.aliyuncs.com");
            ci.setStatus("active");
            ci.setStatusText("运行中");
            try {
                Map<String, Object> nodes = intlLatest(region, "ClusterNodeCount", id);
                Object n = nodes == null ? null : nodes.get("Maximum");
                if (n instanceof Number) ci.setNodeCount(((Number) n).intValue());
                Map<String, Object> status = intlLatest(region, "ClusterStatus", id);
                Object st = status == null ? null
                        : (status.get("Value") != null ? status.get("Value") : status.get("Maximum"));
                if (st instanceof Number) {
                    int code = ((Number) st).intValue();
                    if (code == 0) {
                        ci.setStatus("active");
                        ci.setStatusText("运行中");
                    } else {
                        ci.setStatus("degraded");
                        ci.setStatusText("状态异常（" + code + "）");
                    }
                }
            } catch (Exception ignored) {
                /* 指标补空不影响实例发现；面板对未知字段如实显示 — */
            }
            out.add(ci);
        }
        return out;
    }

    /** 集群所在地域：取枚举缓存中第一个包含该 clusterId 的配置地域。 */
    private String intlRegionOf(String instanceId) {
        for (String region : intlRegions) {
            List<String> ids = intlClusterCache.get(region == null ? "" : region);
            if (ids != null && ids.contains(instanceId)) return region;
        }
        return intlRegions.isEmpty() ? null : intlRegions.get(0);
    }

    /** 国际站单点最新值（DescribeMetricLast + clusterId 维度）。 */
    private Map<String, Object> intlLatest(String region, String metric, String instanceId) throws Exception {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("Action", "DescribeMetricLast");
        params.put("Version", "2019-01-01");
        params.put("Namespace", CMS_NAMESPACE);
        params.put("MetricName", metric);
        params.put("Period", "300");
        params.put("Dimensions", MAPPER.writeValueAsString(
                Collections.singletonList(Collections.singletonMap("clusterId", instanceId))));
        Map<String, Object> d = intlCms(region, params);
        Object dp = d.get("Datapoints");
        if (!(dp instanceof String) || ((String) dp).trim().isEmpty()) return null;
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = MAPPER.readValue((String) dp, List.class);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** 国际站指标目录（DescribeMetricMetaList；RPC 返回 Resources.Resource 列表）。 */
    List<CloudMetricDef> intlCatalog() throws Exception {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("Action", "DescribeMetricMetaList");
        params.put("Version", "2019-01-01");
        params.put("Namespace", CMS_NAMESPACE);
        params.put("PageNumber", "1");
        params.put("PageSize", "500");
        Map<String, Object> d = intlCms(null, params);
        List<CloudMetricDef> out = new ArrayList<>();
        Object res = d.get("Resources");
        Object list = res instanceof Map ? ((Map<?, ?>) res).get("Resource") : null;
        if (list instanceof List) {
            for (Object o : (List<?>) list) {
                if (!(o instanceof Map)) continue;
                Map<?, ?> r = (Map<?, ?>) o;
                CloudMetricDef def = new CloudMetricDef();
                def.setProvider(id());
                def.setName(strOf(r.get("MetricName")));
                def.setLabel(firstNonBlank(strOf(r.get("Description")), def.getName()));
                def.setUnit(strOf(r.get("Unit")));
                def.setDimensions(splitDims(strOf(r.get("Dimensions"))));
                def.setPeriods(strOf(r.get("Periods")));
                def.setPeriodOptions(periodOptions(def.getPeriods()));
                def.setInstanceScoped(containsIgnoreCase(def.getDimensions(), "clusterId"));
                def.setKind(kindOf(def.getName(), def.getDimensions()));
                if (!def.getName().isEmpty()) out.add(def);
            }
        }
        return out;
    }

    private static String strOf(Object o) { return o == null ? "" : String.valueOf(o); }

    /**
     * 国际站实例详情：ES 控制面 API 不可用，全部事实取自国际 CMS
     * （节点数/运行状态/节点级 CPU·堆·磁盘/负载）。取不到的字段留空，由 UI 显示 —。
     */
    CloudInstanceDetail intlDetail(String instanceId) throws CloudProviderException {
        CloudInstanceDetail out = new CloudInstanceDetail();
        CloudInstance ci = new CloudInstance();
        ci.setProvider(id());
        ci.setInstanceId(instanceId);
        String region = intlRegionOf(instanceId);
        ci.setRegion(region);
        ci.setName(instanceId);
        ci.setEndpoint(instanceId + ".elasticsearch.aliyuncs.com");
        ci.setStatus("active");
        ci.setStatusText("运行中");
        try {
            Map<String, Object> nodes = intlLatest(region, "ClusterNodeCount", instanceId);
            Object n = nodes == null ? null : nodes.get("Maximum");
            if (n instanceof Number) ci.setNodeCount(((Number) n).intValue());
            Map<String, Object> status = intlLatest(region, "ClusterStatus", instanceId);
            Object st = status == null ? null
                    : (status.get("Value") != null ? status.get("Value") : status.get("Maximum"));
            if (st instanceof Number && ((Number) st).intValue() != 0) {
                ci.setStatus("degraded");
                ci.setStatusText("状态异常（" + ((Number) st).intValue() + "）");
            }
        } catch (Exception ignored) {
            /* 指标补空不影响详情骨架 */
        }
        out.setInstance(ci);
        Map<String, Boolean> caps = new LinkedHashMap<>();
        caps.put("nodes", Boolean.TRUE);
        caps.put("providerHealth", Boolean.FALSE);
        out.setCapabilities(caps);
        try {
            out.setNodes(intlNodes(cf(region, instanceId)));
            out.setCpuPct(avg(out.getNodes(), "cpu"));
            out.setDiskPct(avg(out.getNodes(), "disk"));
            out.setHeapPct(avg(out.getNodes(), "heap"));
        } catch (Exception e) {
            out.setMessage("节点快照获取失败：" + rootMessage(e));
        }
        return out;
    }

    private static String cf(String region, String instanceId) {
        return (region == null ? "" : region) + "|" + instanceId;
    }

    /** 国际站节点快照：按 NodeCPUUtilization 等节点族指标的 nodeIP 维度聚合成节点列表。 */
    private List<CloudNode> intlNodes(String regionAndId) throws Exception {
        String[] parts = regionAndId.split("\\|", 2);
        String region = parts[0];
        String instanceId = parts[1];
        java.util.LinkedHashMap<String, CloudNode> byIp = new java.util.LinkedHashMap<>();
        Map<String, String> metricAndField = new LinkedHashMap<>();
        metricAndField.put("NodeCPUUtilization", "cpu");
        metricAndField.put("NodeHeapMemoryUtilization", "heap");
        metricAndField.put("NodeDiskUtilization", "disk");
        metricAndField.put("NodeLoad_1m", "load");
        for (Map.Entry<String, String> e : metricAndField.entrySet()) {
            Map<String, String> params = new LinkedHashMap<>();
            params.put("Action", "DescribeMetricLast");
            params.put("Version", "2019-01-01");
            params.put("Namespace", CMS_NAMESPACE);
            params.put("MetricName", e.getKey());
            params.put("Period", "300");
            params.put("Dimensions", MAPPER.writeValueAsString(
                    Collections.singletonList(Collections.singletonMap("clusterId", instanceId))));
            Map<String, Object> d;
            try {
                d = intlCms(region, params);
            } catch (Exception skip) {
                continue;
            }
            Object dp = d.get("Datapoints");
            if (!(dp instanceof String) || ((String) dp).trim().isEmpty()) continue;
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> rows = MAPPER.readValue((String) dp, List.class);
            for (Map<String, Object> row : rows) {
                Object ip = row == null ? null : row.get("nodeIP");
                if (ip == null) continue;
                String key = String.valueOf(ip);
                CloudNode cn = byIp.get(key);
                if (cn == null) {
                    cn = new CloudNode();
                    cn.setName(key);
                    byIp.put(key, cn);
                }
                Object v = row.get("Average") != null ? row.get("Average") : row.get("Maximum");
                if (!(v instanceof Number)) continue;
                double val = ((Number) v).doubleValue();
                if ("cpu".equals(e.getValue())) cn.setCpuPct(val);
                else if ("heap".equals(e.getValue())) cn.setHeapPct(val);
                else if ("disk".equals(e.getValue())) cn.setDiskPct(val);
                else cn.setLoad(val);
            }
        }
        return new ArrayList<>(byIp.values());
    }

    /** 该 clusterId 是否属于国际第二账号（用 60s 枚举缓存判定，不额外打云 API）。 */
    boolean isIntlInstance(String instanceId) {
        if (!intlConfigured() || instanceId == null || instanceId.isEmpty()) return false;
        for (String region : intlRegions) {
            List<String> ids = intlClusterCache.get(region == null ? "" : region);
            if (ids != null && ids.contains(instanceId)) return true;
        }
        /* 缓存未热（页面先查指标后盘点）：用不带 Dimensions 的集群枚举精确探测归属，
           避免串号到国内账号（带 clusterId 过滤的 DescribeMetricLast 部分账号回空，
           会把国际实例误判成国内，E-Mon 随后用国内 UID 拼出 es-<国内uid> → project id not found）。 */
        for (String region : intlRegions) {
            try {
                if (intlClusterIds(region).contains(instanceId)) {
                    return true; /* 顺带热缓存 */
                }
            } catch (Exception ignored) {
                /* 该地域无该集群或不可用，继续下一个 */
            }
        }
        return false;
    }

    /** 国际站指标时序：DescribeMetricList + clusterId 维度，统计口径与国内同一套（avg/max/min）。 */
    CloudMetricResult intlQueryMetric(String instanceId, String metric, long fromMs, long toMs,
                                      int periodSeconds, String stat, Map<String, String> dims)
            throws CloudProviderException {
        String metricName = metric == null ? "" : metric.trim();
        if (metricName.isEmpty()) throw new CloudProviderException(id(), "metric 不能为空");
        long to = toMs > 0 ? toMs : System.currentTimeMillis();
        long from = fromMs > 0 ? fromMs : to - 3600_000L;
        if (from >= to) throw new CloudProviderException(id(), "时间窗非法：fromMs 必须小于 toMs");
        int period = Math.max(60, periodSeconds <= 0 ? 300 : periodSeconds);
        String requestedStat = CloudMetricFidelity.normalizeStat(stat);
        if (requestedStat.isEmpty()) requestedStat = "avg";
        String region = intlRegionOf(instanceId);
        Map<String, String> dimension = new LinkedHashMap<>();
        dimension.put("clusterId", instanceId);
        if (dims != null) {
            for (Map.Entry<String, String> e : dims.entrySet()) {
                if (e.getKey() == null || e.getKey().trim().isEmpty() || e.getValue() == null) continue;
                dimension.put(e.getKey(), e.getValue());
            }
        }
        CloudMetricResult out = new CloudMetricResult();
        out.setProvider(id());
        out.setInstanceId(instanceId);
        out.setMetric(metricName);
        out.setStat(requestedStat);
        out.setFromMs(from);
        out.setToMs(to);
        out.setPeriod(period);
        out.setRequestedPeriod(period);
        out.setRequestedStat(requestedStat);
        try {
            String dimJson = MAPPER.writeValueAsString(Collections.singletonList(dimension));
            /* 与国内同一预算：单次最多 1440 点，窗口过长按段拉，避免只覆盖前段。 */
            int pointsPerWindow = CloudMetricFidelity.MAX_POINTS;
            long windowMs = Math.max(1L, pointsPerWindow) * (long) period * 1000L;
            List<Map<String, Object>> rows = new ArrayList<>();
            int windows = 0;
            for (long cursor = from; cursor < to; cursor += windowMs) {
                long windowEnd = Math.min(to, cursor + windowMs);
                Map<String, String> params = new LinkedHashMap<>();
                params.put("Action", "DescribeMetricList");
                params.put("Version", "2019-01-01");
                params.put("Namespace", CMS_NAMESPACE);
                params.put("MetricName", metricName);
                params.put("Dimensions", dimJson);
                params.put("StartTime", String.valueOf(cursor));
                params.put("EndTime", String.valueOf(windowEnd));
                params.put("Period", String.valueOf(period));
                params.put("Length", String.valueOf(Math.min(10_000, pointsPerWindow * 8)));
                Map<String, Object> d = intlCms(region, params);
                Object dp = d.get("Datapoints");
                if (dp instanceof String && !((String) dp).trim().isEmpty()) {
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> part = MAPPER.readValue((String) dp, List.class);
                    rows.addAll(part);
                }
                windows++;
            }
            if (rows.isEmpty()) {
                out.setMessage("该时间窗无数据（指标可能存在额外维度要求或采集延迟）");
                return out;
            }
            List<String> available = availableStats(rows);
            out.setAvailableStats(available);
            String effective = CloudMetricFidelity.chooseStat(
                    available.isEmpty() ? Collections.singletonList(requestedStat) : available, requestedStat);
            List<CloudMetricResult.Series> series = parseSeries(rows, effective);
            if (series.isEmpty() && !available.isEmpty()) {
                for (String alt : available) {
                    if (alt.equals(effective)) continue;
                    List<CloudMetricResult.Series> retry = parseSeries(rows, alt);
                    if (!retry.isEmpty()) { effective = alt; series = retry; break; }
                }
            }
            out.setStat(effective);
            out.setSeries(series);
            if (windows > 1) {
                out.setCaliberNote("时间窗超过单次 1440 点，已分 " + windows + " 段拉取");
            }
            return out;
        } catch (Exception e) {
            throw new CloudProviderException(id(), "阿里云国际站监控查询失败：" + rootMessage(e), e);
        }
    }
    private List<CloudInstance> fetchRegion(String region) throws Exception {
        AsyncClient client = client(region);
        List<CloudInstance> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        int page = 1;
        while (page <= 50) {
            ListInstanceResponse resp = client.listInstance(
                    ListInstanceRequest.builder().page(page).size(100).build())
                    .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS);
            ListInstanceResponseBody body = resp.getBody();
            List<ListInstanceResponseBody.Result> rows = body == null ? null : body.getResult();
            if (rows == null || rows.isEmpty()) break;
            int before = out.size();
            for (ListInstanceResponseBody.Result r : rows) {
                if (seen.add(r.getInstanceId())) out.add(fromList(r, region));
            }
            Integer total = body.getHeaders() == null ? null : body.getHeaders().getXTotalCount();
            if (rows.size() < 100 || out.size() == before
                    || (total != null && total > 0 && out.size() >= total)) break;
            page++;
        }
        return out;
    }
    /**
     * Elasticsearch Serverless 应用清单（官方 OpenAPI es-serverless:ListApps，2023-06-27，
     * ROA 风格 GET /openapi/es-serverless/instances）。
     *
     * 为什么要单独调它：CMS 目录里 52 个 userId+appId+... 指标（AppRequestQPS / IndexQueryQPS /
     * UriRequestQPS 等）属于 Serverless 检索增强型应用的「应用/索引/URI」三个维度，不是传统 ES
     * 集群实例的维度；appId 只能从这里拿到。官方文档原话：“检索增强型应用（8.17 版）的监控指标
     * 分为应用维度、索引维度和 URL 维度”。账号没有 Serverless 应用时该清单为空——这就是这批
     * 指标的确定答案，而不是「维度缺失」。
     *
     * 实测（2026-11-29）：cn-shanghai / cn-hangzhou / cn-beijing / cn-shenzhen 全为 totalCount=0。
     */
    /** E-Mon（高级监控 / 引擎指标）指标目录：官方文档《基础指标》里的 metric 名。 */
    static final java.util.LinkedHashMap<String, String> EMON_METRICS = new java.util.LinkedHashMap<>();
    static {
        EMON_METRICS.put("aliyunes.elasticsearch.index.summary.total.indexing.index_total_qps", "集群写入 QPS");
        EMON_METRICS.put("aliyunes.elasticsearch.index.summary.total.search.query_total_qps", "集群查询 QPS");
        EMON_METRICS.put("aliyunes.elasticsearch.cluster.stats.status", "集群状态");
        EMON_METRICS.put("aliyunes.elasticsearch.cluster.stats.indices.total", "索引数");
        EMON_METRICS.put("aliyunes.elasticsearch.cluster.stats.indices.shards.count", "分片数");
        EMON_METRICS.put("aliyunes.elasticsearch.cluster.stats.indices.shards.primaries", "主分片数");
        EMON_METRICS.put("aliyunes.elasticsearch.cluster.stats.nodes.count", "节点数");
        EMON_METRICS.put("aliyunes.elasticsearch.cluster.stats.indices.fielddata.memory.bytes", "Fielddata 内存");
        EMON_METRICS.put("aliyunes.elasticsearch.index.store.size.bytes", "索引存储大小");
        EMON_METRICS.put("aliyunes.elasticsearch.index.segments.count", "Segments 数");
        EMON_METRICS.put("aliyunes.elasticsearch.index.segments.memory.bytes", "Segments 内存");
        EMON_METRICS.put("aliyunes.elasticsearch.node.stats.jvm.mem.heap_used_percent", "节点堆内存使用率");
        /* 官方《基础指标》余下项（2026-11-30 补齐）：快照 / segments / 节点资源与网络 /
           节点磁盘全量 / 节点 JVM 全量 / 线程池。 */
        EMON_METRICS.put("aliyunes.elasticsearch.aliyun_auto_snapshot.latest_duration.ms", "最新快照耗时");
        EMON_METRICS.put("aliyunes.elasticsearch.index.segments.stored_fields_memory.bytes", "Segments 存储字段内存");
        EMON_METRICS.put("aliyunes.ecs.node_stats_process_cpu_percent_raw", "节点 CPU 使用率");
        EMON_METRICS.put("aliyunes.ecs.node_stats_os_cpu_load_average_1m_raw", "节点 1 分钟负载");
        EMON_METRICS.put("aliyunes.ecs.node_stats_os_per_cpu_load_average_1m_raw", "节点单核 1 分钟负载");
        EMON_METRICS.put("aliyunes.ecs.node_stats_system_disk_space_usage", "系统磁盘使用率");
        EMON_METRICS.put("aliyunes.ecs.node_stats_fs_data_disk_total_usage", "数据盘使用率");
        EMON_METRICS.put("aliyunes.ecs.node_stats_networkin_packages", "网络流入包");
        EMON_METRICS.put("aliyunes.ecs.node_stats_networkout_packages", "网络流出包");
        EMON_METRICS.put("aliyunes.ecs.node_stats_networkin_rate", "网络流入率");
        EMON_METRICS.put("aliyunes.ecs.node_stats_networkout_rate", "网络流出率");
        EMON_METRICS.put("aliyunes.ecs.node_stats_tcp_established", "TCP 连接数");
        EMON_METRICS.put("aliyunes.ecs.node_stats_data_disk_r", "磁盘读 IOPS");
        EMON_METRICS.put("aliyunes.ecs.node_stats_data_disk_rm", "磁盘读吞吐");
        EMON_METRICS.put("aliyunes.ecs.node_stats_data_disk_w", "磁盘写 IOPS");
        EMON_METRICS.put("aliyunes.ecs.node_stats_data_disk_wm", "磁盘写吞吐");
        EMON_METRICS.put("aliyunes.ecs.node_stats_data_disk_io", "磁盘 IOPS");
        EMON_METRICS.put("aliyunes.ecs.node_stats_data_disk_io_mb_pre_s", "磁盘带宽");
        EMON_METRICS.put("aliyunes.ecs.node_stats_data_disk_util", "磁盘利用率");
        EMON_METRICS.put("aliyunes.ecs.node_stats_data_disk_avgqu_sz", "磁盘平均队列长度");
        EMON_METRICS.put("aliyunes.ecs.node_stats_data_disk_r_await", "磁盘读等待");
        EMON_METRICS.put("aliyunes.ecs.node_stats_data_disk_w_await", "磁盘写等待");
        EMON_METRICS.put("aliyunes.ecs.node_stats_data_disk_svctm", "磁盘服务时间");
        EMON_METRICS.put("aliyunes.elasticsearch.node.stats.jvm.mem.pools.old.used.bytes", "JVM Old 已用");
        EMON_METRICS.put("aliyunes.elasticsearch.node.stats.jvm.mem.pools.old.peak.bytes", "JVM Old 峰值");
        EMON_METRICS.put("aliyunes.elasticsearch.node.stats.jvm.mem.pools.survivor.used.bytes", "JVM Survivor 已用");
        EMON_METRICS.put("aliyunes.elasticsearch.node.stats.jvm.mem.pools.survivor.max.bytes", "JVM Survivor 上限");
        EMON_METRICS.put("aliyunes.elasticsearch.node.stats.jvm.gc.collectors.old.collection.count", "Old GC 次数");
        EMON_METRICS.put("aliyunes.elasticsearch.node.stats.jvm.gc.collectors.old.collection.ms", "Old GC 耗时");
        EMON_METRICS.put("aliyunes.elasticsearch.node.stats.jvm.gc.collectors.young.collection.count", "Young GC 次数");
        EMON_METRICS.put("aliyunes.elasticsearch.node.stats.jvm.gc.collectors.young.collection.ms", "Young GC 耗时");
        EMON_METRICS.put("aliyunes.elasticsearch.node.stats.thread_pool.search.threads", "查询线程数");
        EMON_METRICS.put("aliyunes.elasticsearch.node.stats.thread_pool.search.queue", "查询队列");
        EMON_METRICS.put("aliyunes.elasticsearch.node.stats.thread_pool.search.rejected", "查询拒绝数");
        EMON_METRICS.put("aliyunes.elasticsearch.node.stats.thread_pool.generic.threads", "通用线程数");
        EMON_METRICS.put("aliyunes.elasticsearch.node.stats.thread_pool.generic.queue", "通用队列");
        EMON_METRICS.put("aliyunes.elasticsearch.node.stats.thread_pool.generic.rejected", "通用拒绝数");
        /* 引擎指标（官方《引擎指标》48 项，2026-11-30 接入）。带 index tag 的
           search_total / bulk_total_operations 就是「索引级 QPS / 写入 TPS」官方真值。 */
        EMON_METRICS.put("elasticsearch-server.search_total", "端到端查询 QPS");
        EMON_METRICS.put("elasticsearch-server.search_time_in_millis.max", "端到端查询延迟");
        EMON_METRICS.put("elasticsearch-server.search_aggregation_total", "聚合查询 QPS");
        EMON_METRICS.put("elasticsearch-server.bulk_total_operations", "bulk 请求 TPS");
        EMON_METRICS.put("elasticsearch-server.bulk_total_time_in_millis.max", "bulk 请求延迟");
        EMON_METRICS.put("elasticsearch-server.bulk_avg_size_in_bytes", "单条 bulk 平均大小");
        EMON_METRICS.put("elasticsearch-server.query_total", "分片查询阶段 QPS");
        EMON_METRICS.put("elasticsearch-server.query_took_in_millis.max", "分片查询阶段延迟");
        EMON_METRICS.put("elasticsearch-server.fetch_total", "分片召回阶段 QPS");
        EMON_METRICS.put("elasticsearch-server.fetch_took_in_millis.max", "分片召回阶段延迟");
        EMON_METRICS.put("elasticsearch-server.allocated_bytes.max", "聚合分配内存");
        EMON_METRICS.put("elasticsearch-server.refresh_total", "refresh 次数");
        EMON_METRICS.put("elasticsearch-server.refresh_took_in_millis.max", "refresh 耗时");
        EMON_METRICS.put("elasticsearch-server.refresh_interval_in_millis.max", "refresh 间隔");
        EMON_METRICS.put("elasticsearch-server.merge_total", "段合并次数");
        EMON_METRICS.put("elasticsearch-server.merge_took_in_millis.max", "段合并耗时");
        EMON_METRICS.put("elasticsearch-server.merge_size_in_bytes.max", "段合并数据量");
        EMON_METRICS.put("elasticsearch-server.query_cache_shard_hit_total", "查询缓存命中");
        EMON_METRICS.put("elasticsearch-server.query_cache_shard_miss_total", "查询缓存未命中");
        EMON_METRICS.put("elasticsearch-server.query_cache_shard_evictions_total", "查询缓存驱逐");
        EMON_METRICS.put("elasticsearch-server.query_cache_shard_cached_total", "查询缓存条目");
        EMON_METRICS.put("elasticsearch-server.query_cache_shard_cached_size_in_bytes.max", "查询缓存大小");
        EMON_METRICS.put("elasticsearch-server.applied_cluster_state_count", "集群元数据 apply 次数");
        EMON_METRICS.put("elasticsearch-server.applied_cluster_state_took_in_millis.max", "集群元数据 apply 耗时");
        EMON_METRICS.put("elasticsearch-server.failed_cluster_state_count", "集群元数据失败次数");
        EMON_METRICS.put("elasticsearch-server.failed_cluster_state_took_in_millis.max", "集群元数据失败耗时");
        EMON_METRICS.put("elasticsearch-server.publish_time_in_millis.max", "集群元数据发布耗时");
        EMON_METRICS.put("elasticsearch-server.task_execution_count", "任务执行数");
        EMON_METRICS.put("elasticsearch-server.task_execution_time_in_millis.max", "任务执行耗时");
        EMON_METRICS.put("elasticsearch-server.task_wait_time_in_millis.max", "任务等待耗时");
        EMON_METRICS.put("elasticsearch-server.isolator_tasks_isolated_total", "隔离任务数");
        EMON_METRICS.put("elasticsearch-server.isolator_tasks_killed_total", "被杀任务数");
        EMON_METRICS.put("elasticsearch-server.isolator_tasks_killed_mem_size_in_bytes.max", "被杀任务内存");
        EMON_METRICS.put("elasticsearch-server.cube.follower_indices_throughput_in_bytes", "Indexing Service 写入吞吐");
        EMON_METRICS.put("elasticsearch-server.cube.follower_indices_store_size_in_bytes", "Indexing Service 写入存储");
        EMON_METRICS.put("elasticsearch-server.openio.block_store_water_mark", "Openstore 水位");
        EMON_METRICS.put("elasticsearch-server.openio.oss_download_throughput", "Openstore 下载吞吐");
        EMON_METRICS.put("elasticsearch-server.openio.oss_upload_throughput", "Openstore 上传吞吐");
        EMON_METRICS.put("elasticsearch-server.segment_replication.merge_count", "物理复制 merge 次数");
        EMON_METRICS.put("elasticsearch-server.segment_replication.merge_error_count", "物理复制 merge 失败");
        EMON_METRICS.put("elasticsearch-server.segment_replication.merge_copy_file_size", "物理复制 merge 文件量");
        EMON_METRICS.put("elasticsearch-server.segment_replication.merge_latencc", "物理复制 merge 延迟");
        EMON_METRICS.put("elasticsearch-server.segment_replication.refresh_count", "物理复制 refresh 次数");
        EMON_METRICS.put("elasticsearch-server.segment_replication.refresh_latency_time", "物理复制 refresh 延迟");
        EMON_METRICS.put("elasticsearch-server.segment_replication.refresh_copy_file_size", "物理复制 refresh 文件量");
        EMON_METRICS.put("elasticsearch-server.segment_replication.checkpoint_gap_count", "物理复制 checkpoint 缺口");
        EMON_METRICS.put("elasticsearch-server.segment_replication.primary_checkpoint_gap.max", "主副本 checkpoint 缺口");
        EMON_METRICS.put("elasticsearch-server.segment_replication.replica_checkpoint_gap", "副本 checkpoint 缺口");
    }

    /** 引擎指标里带 index tag 的逐索引真值（查询 QPS / 写入 TPS / 延迟 / 缓存等）。 */
    static final java.util.LinkedHashSet<String> EMON_INDEX_TAGGED = new java.util.LinkedHashSet<>(
            java.util.Arrays.asList(
                    "elasticsearch-server.search_total",
                    "elasticsearch-server.search_time_in_millis.max",
                    "elasticsearch-server.search_aggregation_total",
                    "elasticsearch-server.bulk_total_operations",
                    "elasticsearch-server.bulk_total_time_in_millis.max",
                    "elasticsearch-server.bulk_avg_size_in_bytes",
                    "elasticsearch-server.refresh_total",
                    "elasticsearch-server.refresh_took_in_millis.max",
                    "elasticsearch-server.merge_total",
                    "elasticsearch-server.merge_took_in_millis.max",
                    "elasticsearch-server.query_cache_shard_hit_total",
                    "elasticsearch-server.query_cache_shard_miss_total"));
    /** E-Mon 用户级流控（HTTP 400 + Throttling.User / user flow control）才值得退避重试。 */
    static boolean isEmonFlowControl(int status, String responseBody) {
        if (status != 400 || responseBody == null) return false;
        String body = responseBody.toLowerCase(java.util.Locale.ROOT);
        return body.contains("throttling.user") || body.contains("user flow control");
    }

    /**
     * E-Mon 实时指标查询（官方 OpenAPI GetEmonMonitorData，SDK 已封装 getEmonMonitorData）。
     *
     * <p>这是「高级监控报警」的数据面：控制台「集群监控 / 引擎指标」大盘就是它。
     * 两条关键事实（2026-11-29 真凭据实测）：</p>
     * <ul>
     *   <li>ProjectId 形如 es-&lt;账号UID&gt;，不是实例 ID —— 传实例 ID 得到「project id not found」。</li>
     *   <li>tags 传空对象才会返回该账号全部序列；传具体 key 且值不匹配会返回 0 行（不是「无数据」）。</li>
     * </ul>
     * 实测空 tags 一次拿到 58–59 个点：写入 QPS 642、查询 QPS 355、存储 1.08TB。
     */
    CloudMetricResult queryEmonMetric(String instanceId, String metric, long fromMs, long toMs, int period,
                                      String stat) throws CloudProviderException {
        return queryEmonMetric(instanceId, metric, fromMs, toMs, period, stat,
                java.util.Collections.<String, String>emptyMap());
    }

    /** E-Mon 查询（tags 即厂商维度：instanceId / index / es_region / ip / shard_id…）。 */
    CloudMetricResult queryEmonMetric(String instanceId, String metric, long fromMs, long toMs, int period,
                                      String stat, java.util.Map<String, String> tagFilters) throws CloudProviderException {
        String uid = accountUid(instanceId);
        if (uid == null || uid.isEmpty()) {
            throw new CloudProviderException(id(), "无法确定账号 UID，E-Mon 指标不可用");
        }
        /* 国际实例的 E-Mon 项目属于国际账号：签名也必须用国际 AK/SK（用国内 AK 会得到 project id not found）。 */
        boolean intlEmon = isIntlInstance(instanceId);
        String emonAk = intlEmon ? intlAk : ak;
        String emonSk = intlEmon ? intlSk : sk;
        long to = toMs > 0 ? toMs : System.currentTimeMillis();
        long from = fromMs > 0 ? fromMs : to - 3600_000L;
        long startBucket = from - (from % 60_000L);
        long endBucket = to - (to % 60_000L);
        String normalized = stat == null || stat.isEmpty() ? "avg" : stat.toLowerCase();
        String aggregator = "max".equals(normalized) ? "max" : "min".equals(normalized) ? "min" : "sum";
        String granularity = period >= 3600 ? "1h" : period >= 300 ? "5m" : "1m";
        java.util.Map<String, Object> query = new java.util.LinkedHashMap<>();
        query.put("metric", metric);
        query.put("aggregator", aggregator);
        query.put("downsample", "avg");
        java.util.LinkedHashMap<String, String> tagMap = new java.util.LinkedHashMap<>();
        if (tagFilters != null) {
            for (java.util.Map.Entry<String, String> e : tagFilters.entrySet()) {
                if (e.getKey() != null && e.getValue() != null && !e.getValue().isEmpty()) {
                    tagMap.put(e.getKey(), e.getValue());
                }
            }
        }
        if (!tagMap.containsKey("instanceId")) tagMap.put("instanceId", instanceId);
        query.put("tags", tagMap);
        query.put("granularity", granularity);
        java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("start", startBucket);
        payload.put("end", endBucket);
        payload.put("limit", "");
        payload.put("queries", java.util.Collections.singletonList(query));
        CloudMetricResult out = new CloudMetricResult();
        out.setProvider(id());
        out.setInstanceId(instanceId);
        out.setMetric(metric);
        out.setLabel(EMON_METRICS.containsKey(metric) ? EMON_METRICS.get(metric) : metric);
        out.setStat(normalized);
        out.setFromMs(startBucket);
        out.setToMs(endBucket);
        out.setPeriod(period);
        out.setRequestedPeriod(period);
        out.setRequestedStat(normalized);
        try {
            /* 直接用 ACS3-HMAC-SHA256 调 ROA 接口：SDK 的 body 字段会被当 query 发，
               服务端报 Required request body is missing（2026-11-29 实测）。
               canonical = METHOD / path / query / headers / signedHeaders / bodyHash；
               V3 签名结果是 hex（base64 会被拒）。
               厂商偶发用户级流控（HTTP 400 Throttling.User）：退避重试 2 次（500ms/1000ms），
               仍失败才落卡片错误；普通业务错误（project not found 等）不重试。 */
            String bodyJson = MAPPER.writeValueAsString(payload);
            String bodyHash = sha256Hex(bodyJson);
            int status = 0;
            String respText = "";
            for (int attempt = 0; ; attempt++) {
                String isoDate = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")
                        .withZone(java.time.ZoneOffset.UTC).format(java.time.Instant.now());
                java.util.TreeMap<String, String> signed = new java.util.TreeMap<>();
                signed.put("accept", "application/json");
                signed.put("content-type", "application/json");
                signed.put("x-acs-access-key", emonAk);
                signed.put("x-acs-date", isoDate);
                signed.put("x-acs-signature-nonce", java.util.UUID.randomUUID().toString());
                signed.put("x-acs-version", "2017-06-13");
                StringBuilder canonicalHeaders = new StringBuilder();
                for (java.util.Map.Entry<String, String> e : signed.entrySet()) {
                    canonicalHeaders.append(e.getKey()).append(':').append(e.getValue()).append(LF);
                }
                String signedHeaders = String.join(";", signed.keySet());
                String emonPath = "/openapi/emon/projects/es-" + uid + "/metrics/query";
                String canonicalRequest = String.join(LF, "POST", emonPath, "",
                        canonicalHeaders.toString(), signedHeaders, bodyHash);
                String stringToSign = "ACS3-HMAC-SHA256" + LF + sha256Hex(canonicalRequest);
                String signature = hexHmacSha256(emonSk, stringToSign);
                /* 国际实例的 E-Mon 端点在国际地域（账号级项目，任一国际地域主机均可）。 */
                String emonRegion = isIntlInstance(instanceId)
                        ? intlRegionOf(instanceId) : regionOfInstance(instanceId);
                if (emonRegion == null || emonRegion.isEmpty()) emonRegion = firstRegion();
                String emonHost = "elasticsearch." + emonRegion + ".aliyuncs.com";
                java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                        java.net.URI.create("https://" + emonHost + emonPath).toURL().openConnection();
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                for (java.util.Map.Entry<String, String> e : signed.entrySet()) {
                    conn.setRequestProperty(e.getKey(), e.getValue());
                }
                conn.setRequestProperty("Authorization", "ACS3-HMAC-SHA256 Credential=" + emonAk
                        + ",SignedHeaders=" + signedHeaders + ",Signature=" + signature);
                java.io.OutputStream os = conn.getOutputStream();
                os.write(bodyJson.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                os.close();
                status = conn.getResponseCode();
                java.io.InputStream stream = status / 100 == 2 ? conn.getInputStream() : conn.getErrorStream();
                StringBuilder sb = new StringBuilder();
                if (stream != null) {
                    java.io.BufferedReader reader = new java.io.BufferedReader(
                            new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8));
                    String line;
                    while ((line = reader.readLine()) != null) sb.append(line);
                    reader.close();
                }
                conn.disconnect();
                respText = sb.toString();
                if (status / 100 == 2 || !isEmonFlowControl(status, respText) || attempt >= 2) break;
                long backoffMs = 500L * (attempt + 1);
                logger.warn("E-Mon 触发阿里云用户级流控，{}ms 后重试（第 {}/2 次） metric={} instance={}",
                        backoffMs, attempt + 1, metric, instanceId);
                try {
                    Thread.sleep(backoffMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            if (status / 100 != 2) {
                String snippet = respText.substring(0, Math.min(200, respText.length()));
                out.setMessage(isEmonFlowControl(status, respText)
                        ? "E-Mon 触发阿里云用户级流控（Throttling.User），已自动重试 2 次仍失败，请稍后刷新（原始响应："
                            + snippet + "）"
                        : "E-Mon 查询失败（HTTP " + status + "）：" + snippet);
                return out;
            }
            @SuppressWarnings("unchecked")
            java.util.Map<String, Object> respJson = MAPPER.readValue(respText, java.util.Map.class);
            Object resultObj = respJson.get("Result");
            java.util.List<CloudMetricResult.Series> seriesList = new ArrayList<>();
            if (resultObj instanceof java.util.List) {
                for (Object item : (java.util.List<?>) resultObj) {
                    if (!(item instanceof java.util.Map)) continue;
                    java.util.Map<?, ?> r = (java.util.Map<?, ?>) item;
                    CloudMetricResult.Series series = new CloudMetricResult.Series();
                    java.util.Map<String, String> tags = new java.util.LinkedHashMap<>();
                    Object tagsObj = r.get("tags");
                    if (tagsObj instanceof java.util.Map) {
                        for (java.util.Map.Entry<?, ?> te : ((java.util.Map<?, ?>) tagsObj).entrySet()) {
                            if (te.getValue() != null) tags.put(String.valueOf(te.getKey()), String.valueOf(te.getValue()));
                        }
                    }
                    series.setTags(tags);
                    java.util.TreeMap<Long, Double> sorted = new java.util.TreeMap<>();
                    Object dpsObj = r.get("dps");
                    if (dpsObj instanceof java.util.Map) {
                        for (java.util.Map.Entry<?, ?> de : ((java.util.Map<?, ?>) dpsObj).entrySet()) {
                            try {
                                long tsMs = Long.parseLong(String.valueOf(de.getKey())) * 1000L;
                                if (de.getValue() instanceof Number) {
                                    sorted.put(tsMs, ((Number) de.getValue()).doubleValue());
                                }
                            } catch (NumberFormatException ignore) {
                                /* 非数字时间戳跳过 */
                            }
                        }
                    }
                    java.util.List<CloudMetricResult.Point> points = new ArrayList<>();
                    for (java.util.Map.Entry<Long, Double> e : sorted.entrySet()) {
                        points.add(new CloudMetricResult.Point(e.getKey(), e.getValue()));
                    }
                    if (!points.isEmpty()) {
                        series.setPoints(points);
                        series.setLast(points.get(points.size() - 1).getValue());
                        seriesList.add(series);
                    }
                }
            }
            out.setSeries(seriesList);
            out.setAvailableStats(java.util.Arrays.asList("avg", "max", "min"));
            out.setCaliberNote("E-Mon 高级监控（GetEmonMonitorData，ProjectId=es-" + uid + "）");
            if (seriesList.isEmpty()) {
                out.setMessage("该时间窗无数据：实例可能未开通高级监控（官方文档：仅引擎增强版支持 index 写入/查询 QPS 类指标）");
            }
            return out;
        } catch (Exception e) {
            throw new CloudProviderException(id(), "E-Mon 指标查询失败：" + rootMessage(e), e);
        }
    }
    /**
     * 「高级监控报警」大盘列表（Grafana 代理 /api/search）。
     * 大盘 JSON 的面板表达式包含全部指标名——这是枚举控制台分组（概览 / 集群指标 /
     * 索引指标 / 节点资源 / 节点网络 / 节点磁盘 / 节点 JVM / 线程池）全量指标的官方来源。
     */
    public List<Map<String, Object>> emonDashboards(String instanceId) throws CloudProviderException {
        String uid = accountUid(instanceId);
        if (uid == null || uid.isEmpty()) {
            throw new CloudProviderException(id(), "无法确定账号 UID，E-Mon 大盘不可用");
        }
        try {
            String text = emonGet(instanceId,
                    "/openapi/emon/projects/es-" + uid + "/grafana/proxy/api/search");
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> list = MAPPER.readValue(text, List.class);
            return list;
        } catch (Exception e) {
            throw new CloudProviderException(id(), "E-Mon 大盘列表读取失败：" + rootMessage(e), e);
        }
    }

    /** 单个大盘 JSON（含 panels/targets/expr，指标名从 expr 中提取）。 */
    public Map<String, Object> emonDashboard(String instanceId, String dashboardUid) throws CloudProviderException {
        String uid = accountUid(instanceId);
        if (uid == null || uid.isEmpty()) {
            throw new CloudProviderException(id(), "无法确定账号 UID，E-Mon 大盘不可用");
        }
        if (dashboardUid == null || !dashboardUid.matches("[A-Za-z0-9_-]{1,128}")) {
            throw new IllegalArgumentException("非法大盘 UID");
        }
        try {
            String text = emonGet(instanceId,
                    "/openapi/emon/projects/es-" + uid + "/grafana/proxy/api/dashboards/uid/" + dashboardUid);
            @SuppressWarnings("unchecked")
            Map<String, Object> map = MAPPER.readValue(text, Map.class);
            return map;
        } catch (Exception e) {
            throw new CloudProviderException(id(), "E-Mon 大盘读取失败：" + rootMessage(e), e);
        }
    }

    /** ACS3 GET（E-Mon Grafana 代理）：空 body 的 canonical request。 */
    private String emonGet(String instanceId, String path) throws Exception {
        boolean intlEmon = isIntlInstance(instanceId);
        String emonAk = intlEmon ? intlAk : ak;
        String emonSk = intlEmon ? intlSk : sk;
        String isoDate = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")
                .withZone(java.time.ZoneOffset.UTC).format(java.time.Instant.now());
        String bodyHash = sha256Hex("");
        java.util.TreeMap<String, String> signed = new java.util.TreeMap<>();
        signed.put("accept", "application/json");
        signed.put("x-acs-access-key", emonAk);
        signed.put("x-acs-date", isoDate);
        signed.put("x-acs-signature-nonce", java.util.UUID.randomUUID().toString());
        signed.put("x-acs-version", "2017-06-13");
        StringBuilder canonicalHeaders = new StringBuilder();
        for (java.util.Map.Entry<String, String> e : signed.entrySet()) {
            canonicalHeaders.append(e.getKey()).append(':').append(e.getValue()).append(LF);
        }
        String signedHeaders = String.join(";", signed.keySet());
        String canonicalRequest = String.join(LF, "GET", path, "",
                canonicalHeaders.toString(), signedHeaders, bodyHash);
        String stringToSign = "ACS3-HMAC-SHA256" + LF + sha256Hex(canonicalRequest);
        String signature = hexHmacSha256(emonSk, stringToSign);
        String emonRegion = isIntlInstance(instanceId)
                ? intlRegionOf(instanceId) : regionOfInstance(instanceId);
        if (emonRegion == null || emonRegion.isEmpty()) emonRegion = firstRegion();
        String host = "elasticsearch." + emonRegion + ".aliyuncs.com";
        java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                java.net.URI.create("https://" + host + path).toURL().openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(15000);
        for (java.util.Map.Entry<String, String> e : signed.entrySet()) {
            conn.setRequestProperty(e.getKey(), e.getValue());
        }
        conn.setRequestProperty("Authorization", "ACS3-HMAC-SHA256 Credential=" + emonAk
                + ",SignedHeaders=" + signedHeaders + ",Signature=" + signature);
        int status = conn.getResponseCode();
        java.io.InputStream stream = status / 100 == 2 ? conn.getInputStream() : conn.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (stream != null) {
            java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
            reader.close();
        }
        conn.disconnect();
        if (status / 100 != 2) {
            throw new CloudProviderException(id(), "E-Mon Grafana 请求失败（HTTP " + status + "）："
                    + sb.substring(0, Math.min(200, sb.length())));
        }
        return sb.toString();
    }

    /**
     * 全索引批量引擎指标：{@code index:'*'} 让 E-Mon 一次返回**所有索引的分序列**
     * （2026-11-30 实测：不带 index 只回 1 条 instanceId 汇总；带 * 回 N 条带 index tag）。
     *
     * <p>这是阿里云官方口径的逐索引 QPS / 写入 TPS / 延迟真值，
     * 用于填补连接侧 {@code /_stats} 被代理截断（10/5 个索引）时看不到明细的缺口。</p>
     */
    public List<Map<String, Object>> emonIndexSeries(String instanceId, String engineMetric,
                                                      long fromMs, long toMs, int period, String stat,
                                                      int limit) throws CloudProviderException {
        java.util.Map<String, String> dims = new java.util.LinkedHashMap<>();
        dims.put("index", "*");
        CloudMetricResult r = queryEmonMetric(instanceId, engineMetric, fromMs, toMs, period, stat, dims);
        List<Map<String, Object>> out = new ArrayList<>();
        int cap = Math.max(1, Math.min(limit <= 0 ? 200 : limit, 1000));
        for (CloudMetricResult.Series s : r.getSeries()) {
            String index = s.getTags() == null ? null : s.getTags().get("index");
            if (index == null || index.isEmpty()) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("index", index);
            List<Map<String, Object>> pts = new ArrayList<>();
            for (CloudMetricResult.Point p : s.getPoints()) {
                Map<String, Object> pt = new LinkedHashMap<>();
                pt.put("ts", p.getTs());
                pt.put("v", p.getValue());
                pts.add(pt);
            }
            row.put("points", pts);
            if (!pts.isEmpty()) {
                Object last = pts.get(pts.size() - 1).get("v");
                Map<String, Object> lastMap = new LinkedHashMap<>();
                lastMap.put("value", last);
                row.put("last", lastMap);
            }
            out.add(row);
        }
        out.sort((a, b) -> Double.compare(lastValueOf(b), lastValueOf(a)));
        return out.size() > cap ? new ArrayList<>(out.subList(0, cap)) : out;
    }

    /** 取序列末值（缺失按 0，仅用于排序）。 */
    private static double lastValueOf(Map<String, Object> row) {
        Object raw = row.get("last");
        if (raw instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) raw;
            Object v = m.get("value");
            return v instanceof Number ? ((Number) v).doubleValue() : 0.0;
        }
        return 0.0;
    }

    /** 账号 UID：从任一集群级 CMS 指标的数据点标签里取 userId（CMS 回包自带）。 */
    /** 国际账号 UID（E-Mon ProjectId 的 es-&lt;uid&gt; 部分）：账号级缓存，取自国际 CMS 数据点 userId。 */
    private volatile String intlAccountUid;

    private String intlAccountUid(String instanceId) {
        String cached = intlAccountUid;
        if (cached != null) return cached;
        synchronized (this) {
            if (intlAccountUid != null) return intlAccountUid;
            for (String region : intlRegions) {
                try {
                    /* 不带 Dimensions：国际 CMS 的全量数据点自带 userId（实测带 clusterId 过滤时
                       部分账号/指标组合回空，拿不到 UID 就会错误回落国内账号）。 */
                    Map<String, String> params = new LinkedHashMap<>();
                    params.put("Action", "DescribeMetricLast");
                    params.put("Version", "2019-01-01");
                    params.put("Namespace", CMS_NAMESPACE);
                    params.put("MetricName", "ClusterNodeCount");
                    params.put("Period", "300");
                    Map<String, Object> d = intlCms(region, params);
                    Object dp = d.get("Datapoints");
                    if (dp instanceof String && !((String) dp).trim().isEmpty()) {
                        @SuppressWarnings("unchecked")
                        List<Map<String, Object>> rows = MAPPER.readValue((String) dp, List.class);
                        for (Map<String, Object> row : rows) {
                            Object uid = row == null ? null : row.get("userId");
                            if (uid != null && !String.valueOf(uid).trim().isEmpty()) {
                                intlAccountUid = String.valueOf(uid).trim();
                                return intlAccountUid;
                            }
                        }
                    }
                } catch (Exception ignored) {
                    /* 换下一个地域 */
                }
            }
            return intlAccountUid;
        }
    }

    private String accountUid(String probeInstanceId) {
        /* 国际实例的 E-Mon 项目属于国际账号：只认国际 CMS 的 userId。
           绝不回落国内缓存——那是另一个账号，会把项目指向 es-<国内uid> 并得到 project id not found。 */
        if (probeInstanceId != null && isIntlInstance(probeInstanceId)) {
            return intlAccountUid(probeInstanceId);
        }
        String cached = accountUid;
        if (cached != null) return cached;
        synchronized (this) {
            if (accountUid != null) return accountUid;
            String probeInstance = probeInstanceId != null && !probeInstanceId.isEmpty()
                    ? probeInstanceId : uidProbeInstanceId;
            if (probeInstance == null || probeInstance.isEmpty()) return null;
            for (String region : regions) {
                try {
                    java.util.Map<String, String> dims = new java.util.LinkedHashMap<>();
                    dims.put("clusterId", probeInstance);
                    com.aliyun.sdk.service.cms20190101.models.DescribeMetricListResponse resp = cms()
                            .describeMetricList(com.aliyun.sdk.service.cms20190101.models.DescribeMetricListRequest.builder()
                                    .namespace(CMS_NAMESPACE).metricName("ClusterStatus")
                                    .dimensions(MAPPER.writeValueAsString(
                                            java.util.Collections.singletonList(dims)))
                                    .startTime(String.valueOf(System.currentTimeMillis() - 3600_000L))
                                    .endTime(String.valueOf(System.currentTimeMillis()))
                                    .period("60").length("10").build())
                            .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS);
                    com.aliyun.sdk.service.cms20190101.models.DescribeMetricListResponseBody cmsBody =
                            resp == null ? null : resp.getBody();
                    if (cmsBody != null && cmsBody.getDatapoints() != null
                            && !cmsBody.getDatapoints().trim().isEmpty()) {
                        @SuppressWarnings("unchecked")
                        java.util.List<java.util.Map<String, Object>> rows =
                                MAPPER.readValue(cmsBody.getDatapoints(), java.util.List.class);
                        for (java.util.Map<String, Object> row : rows) {
                            Object uid = row.get("userId");
                            if (uid != null) {
                                accountUid = String.valueOf(uid);
                                return accountUid;
                            }
                        }
                    }
                } catch (Exception ignore) {
                    /* 换下一个地域 */
                }
            }
            return accountUid;
        }
    }
    @Override
    public java.util.Map<String, Object> capabilityFacts(String instanceId) {
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        /* 传统 ES 集群实例的台账没有 Serverless 应用维度；这里把「账号下是否存在
           Serverless 应用」的官方结论透出，面板据此解释 appId 族为什么不可用。 */
        java.util.List<java.util.Map<String, Object>> apps = serverlessApps(regionOfInstanceSafe(instanceId));
        out.put("serverlessApps", apps.size());
        java.util.List<String> ids = new ArrayList<>();
        for (java.util.Map<String, Object> app : apps) {
            Object id = app.get("appId");
            if (id != null) ids.add(String.valueOf(id));
        }
        out.put("serverlessAppIds", ids);
        out.put("appIdFamily", apps.isEmpty()
                ? "该账号没有 Elasticsearch Serverless 应用：App*/Index*/Uri* 指标属于 Serverless 应用维度，"
                  + "传统 ES 集群实例不存在这些维度"
                : "该账号有 Serverless 应用，可在对应应用中查看 App*/Index*/Uri* 指标");
        return out;
    }
    private String regionOfInstanceSafe(String instanceId) {
        try {
            return regionOfInstance(instanceId);
        } catch (Exception e) {
            return firstRegion();
        }
    }
    private java.util.Map<String, java.util.List<java.util.Map<String, Object>>> serverlessAppCache =
            new java.util.concurrent.ConcurrentHashMap<>();
    private java.util.List<java.util.Map<String, Object>> serverlessApps(String region) {
        String key = region == null ? "" : region;
        java.util.List<java.util.Map<String, Object>> cached = serverlessAppCache.get(key);
        if (cached != null) return cached;
        java.util.List<java.util.Map<String, Object>> fetched = listServerlessApps(region);
        serverlessAppCache.put(key, fetched);
        return fetched;
    }
    java.util.List<java.util.Map<String, Object>> listServerlessApps(String region) {
        java.util.List<java.util.Map<String, Object>> out = new ArrayList<>();
        if (ak == null || sk == null || ak.isEmpty() || sk.isEmpty()) return out;
        String host = "es-serverless." + (region == null || region.isEmpty() ? firstRegion() : region) + ".aliyuncs.com";
        String path = "/openapi/es-serverless/instances";
        for (int page = 1; page <= 20; page++) {
            String query = "pageNumber=" + page + "&pageSize=100";
            try {
                String isoDate = java.time.format.DateTimeFormatter
                        .ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")
                        .withZone(java.time.ZoneOffset.UTC)
                        .format(java.time.Instant.now());
                java.util.TreeMap<String, String> signed = new java.util.TreeMap<>();
                signed.put("x-acs-version", SERVERLESS_VERSION);
                signed.put("x-acs-signature-method", "HMAC-SHA1");
                signed.put("x-acs-signature-version", "1.0");
                signed.put("x-acs-signature-nonce", java.util.UUID.randomUUID().toString());
                signed.put("x-acs-access-key", ak);
                signed.put("x-acs-date", isoDate);
                StringBuilder canonicalHeaders = new StringBuilder();
                for (java.util.Map.Entry<String, String> e : signed.entrySet()) {
                    canonicalHeaders.append(e.getKey()).append(':').append(e.getValue()).append(LF);
                }
                /* 服务端回显的 string-to-sign（2026-11-29 实测）为五段：
                     GET / application/json / 空 / 空 / ISO8601 x-acs-date
                   再接 canonicalized x-acs-* 头、最后是 path?query。
                   第五段必须用 x-acs-date（ISO8601），不是 RFC1123 的 Date 头。 */
                String stringToSign = "GET" + LF + "application/json" + LF + LF + LF
                        + isoDate + LF + canonicalHeaders + path + "?" + query;
                String signature = java.util.Base64.getEncoder().encodeToString(hmacSha1(sk, stringToSign));
                /* 用 JDK8 可用的 HttpURLConnection：java.net.http 是 Java11+ 模块，
                   宿主的 Boot 2.7 / Java 8 运行期会抛 NoClassDefFoundError（产线实测）。 */
                java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                        java.net.URI.create("https://" + host + path + "?" + query).toURL().openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("accept", "application/json");
                conn.setRequestProperty("authorization", "acs " + ak + ":" + signature);
                int status = conn.getResponseCode();
                java.io.InputStream stream = status / 100 == 2 ? conn.getInputStream() : conn.getErrorStream();
                String respText = "";
                if (stream != null) {
                    java.io.BufferedReader reader = new java.io.BufferedReader(
                            new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) sb.append(line);
                    respText = sb.toString();
                    reader.close();
                }
                conn.disconnect();
                if (status / 100 != 2) break;
                @SuppressWarnings("unchecked")
                java.util.Map<String, Object> body = MAPPER.readValue(respText, java.util.Map.class);
                Object list = body.get("result");
                if (list instanceof java.util.List) {
                    for (Object o : (java.util.List<?>) list) {
                        if (o instanceof java.util.Map) {
                            @SuppressWarnings("unchecked")
                            java.util.Map<String, Object> app = (java.util.Map<String, Object>) o;
                            out.add(app);
                        }
                    }
                }
                Object total = body.get("totalCount");
                if (!(total instanceof Number) || out.size() >= ((Number) total).intValue()) break;
            } catch (Exception e) {
                break;
            }
        }
        return out;
    }
    /** 各平台一致的换行；显式常量避免模板层把转义折叠成源码换行。 */
    /** SHA-256 → hex（ACS3 的 HashedPayload / HashedCanonicalRequest 都是小写 hex）。 */
    private static String sha256Hex(String data) throws java.security.NoSuchAlgorithmException {
        byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest(data.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) sb.append(String.format("%02x", b));
        return sb.toString();
    }
    /** HMAC-SHA256 → hex。V3 签名结果是 hex，base64 会被服务端拒（2026-11-29 实测）。 */
    private static String hexHmacSha256(String key, String data) throws Exception {
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(
                key.getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] digest = mac.doFinal(data.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) sb.append(String.format("%02x", b));
        return sb.toString();
    }
    private static final String LF = String.valueOf((char) 10);
    private static byte[] hmacSha1(String key, String data) throws java.security.NoSuchAlgorithmException,
            java.security.InvalidKeyException {
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA1");
        mac.init(new javax.crypto.spec.SecretKeySpec(
                key.getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA1"));
        return mac.doFinal(data.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    private static final String SERVERLESS_VERSION = "2023-06-27";
    private CloudInstance fromList(ListInstanceResponseBody.Result r, String region) {
        CloudInstance ci = new CloudInstance();
        ci.setProvider(id());
        ci.setInstanceId(r.getInstanceId());
        if (uidProbeInstanceId == null || uidProbeInstanceId.isEmpty()) uidProbeInstanceId = r.getInstanceId();
        ci.setName(firstNonBlank(r.getDescription(), r.getInstanceId()));
        ci.setStatus(r.getStatus());
        ci.setStatusText(statusText(r.getStatus()));
        ci.setVersion(r.getEsVersion());
        ci.setRegion(region);
        ci.setEndpoint(r.getDomain());
        ci.setKibanaUrl(null); /* ListInstance 不带 Kibana 域名，详情补 */
        ci.setNodeCount(r.getNodeAmount());
        ci.setCreatedAt(r.getCreatedAt());
        ci.setPaymentType(r.getPaymentType());
        return ci;
    }
    @Override
    public CloudInstanceDetail detail(String instanceId) throws CloudProviderException {
        if (isIntlInstance(instanceId)) {
            return intlDetail(instanceId);
        }
        CloudInstanceDetail out = new CloudInstanceDetail();
        CloudInstance ci = new CloudInstance();
        ci.setProvider(id());
        ci.setInstanceId(instanceId);
        String region = null;
        String message = null;
        try {
            DescribeInstanceResponse d = describeFromAnyRegion(instanceId);
            DescribeInstanceResponseBody.Result rr = d == null ? null : d.getBody().getResult();
            if (rr == null) throw new CloudProviderException(id(), "阿里云实例不存在：" + instanceId);
            ci.setName(firstNonBlank(rr.getDescription(), instanceId));
            ci.setStatus(rr.getStatus());
            ci.setStatusText(statusText(rr.getStatus()));
            ci.setVersion(rr.getEsVersion());
            ci.setEndpoint(rr.getDomain());
            ci.setKibanaUrl(urlOrNull(rr.getKibanaDomain()));
            ci.setNodeCount(rr.getNodeAmount());
            ci.setCreatedAt(rr.getCreatedAt());
            ci.setPaymentType(rr.getPaymentType());
        } catch (CloudProviderException ce) {
            throw ce;
        } catch (Exception e) {
            throw new CloudProviderException(id(), "阿里云实例详情查询失败：" + rootMessage(e), e);
        }
        region = inferRegion(ci.getEndpoint());
        /* 老式域名(es-cn-x.elasticsearch.aliyuncs.com)不含地域段，inferRegion 会落空；
           不补这一步就会把所有调用打去首个配置地域(cn-hangzhou)并得到 InstanceNotFound，
           表现为「健康/节点快照全空」——与厂商控制台不一致。 */
        if (region == null || region.isEmpty()) region = regionOfInstance(instanceId);
        ci.setRegion(region);
        out.setInstance(ci);
        Map<String, Boolean> caps = new LinkedHashMap<>();
        caps.put("nodes", Boolean.TRUE);
        caps.put("providerHealth", Boolean.TRUE);
        out.setCapabilities(caps);
        try {
            AsyncClient client = clientForAny(region);
            ListAllNodeResponse n = client.listAllNode(
                    ListAllNodeRequest.builder().instanceId(instanceId).extended(true).build())
                    .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS);
            List<ListAllNodeResponseBody.Result> nodes = n.getBody().getResult();
            List<CloudNode> mapped = new ArrayList<>();
            if (nodes != null) {
                for (ListAllNodeResponseBody.Result node : nodes) {
                    CloudNode cn = new CloudNode();
                    cn.setName(node.getHost());
                    cn.setRole(node.getNodeType());
                    cn.setZone(node.getZoneId());
                    cn.setHealth(node.getHealth());
                    cn.setCpuPct(parsePct(node.getCpuPercent()));
                    cn.setHeapPct(parsePct(node.getHeapPercent()));
                    cn.setDiskPct(parsePct(node.getDiskUsedPercent()));
                    cn.setLoad(parseDouble(node.getLoadOneM()));
                    mapped.add(cn);
                }
            }
            out.setNodes(mapped);
            out.setCpuPct(avg(mapped, "cpu"));
            out.setDiskPct(avg(mapped, "disk"));
            out.setHeapPct(avg(mapped, "heap"));
        } catch (Exception e) {
            message = "节点快照获取失败：" + rootMessage(e);
        }
        try {
            AsyncClient client = clientForAny(region);
            DescribeElasticsearchHealthResponse h = client.describeElasticsearchHealth(
                    DescribeElasticsearchHealthRequest.builder().instanceId(instanceId).build())
                    .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS);
            out.setHealth(h == null || h.getBody() == null ? null : h.getBody().getResult());
        } catch (Exception e) {
            message = append(message, "健康状态获取失败：" + rootMessage(e));
        }
        out.setMessage(message);
        return out;
    }
    private DescribeInstanceResponse describeFromAnyRegion(String instanceId) throws Exception {
        Exception last = null;
        List<String> regions = new ArrayList<>();
        String known = regionMemory.get(instanceId);
        if (known != null) regions.add(known);
        if (this.regions != null) for (String r : this.regions) if (!r.equals(known)) regions.add(r);
        for (String region : regions) {
            try {
                DescribeInstanceResponse resp = client(region).describeInstance(
                        DescribeInstanceRequest.builder().instanceId(instanceId).build())
                        .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS);
                regionMemory.put(instanceId, region);
                return resp;
            } catch (Exception e) {
                last = e;
            }
        }
        if (last != null) throw last;
        throw new IllegalStateException("未配置地域");
    }
    private AsyncClient clientForAny(String region) {
        return client(region == null || region.isEmpty() ? firstRegion() : region);
    }
    private AsyncClient client(String region) {
        AsyncClient c = clients.get(region);
        if (c != null) return c;
        synchronized (clients) {
            c = clients.get(region);
            if (c != null) return c;
            if (credentialProvider == null) {
                credentialProvider = StaticCredentialProvider.create(
                        Credential.builder().accessKeyId(ak).accessKeySecret(sk).build());
            }
            c = AsyncClient.builder()
                    .region(region)
                    .credentialsProvider(credentialProvider)
                    .overrideConfiguration(ClientOverrideConfiguration.create()
                            .setConnectTimeout(Duration.ofSeconds(8))
                            .setResponseTimeout(Duration.ofSeconds(20)))
                    .build();
            clients.put(region, c);
            return c;
        }
    }
    /* ── 国际站控制面客户端（2026-12-02 实测）──
       CMS 只负责指标枚举；索引清单/分片恢复/事件/日志等控制面 API 走
       elasticsearch.<region>.aliyuncs.com，且必须用国际账号 AK/SK。
       实测 es-cn-gh64agi3l0002w6kp 的控制面在 cn-hongkong：ListInstanceIndices /
       DescribeInstance 均 200；CMS 枚举则对所有国际地域返回同一集群，不能当地域依据。 */
    private final java.util.Map<String, AsyncClient> intlClients = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile StaticCredentialProvider intlCredentialProvider;
    private final java.util.Map<String, String> intlControlRegionMemory = new java.util.concurrent.ConcurrentHashMap<>();

    private AsyncClient intlClient(String region) {
        String r = region == null || region.isEmpty()
                ? (intlRegions == null || intlRegions.isEmpty() ? "ap-southeast-1" : intlRegions.get(0))
                : region;
        AsyncClient c = intlClients.get(r);
        if (c != null) return c;
        synchronized (intlClients) {
            c = intlClients.get(r);
            if (c != null) return c;
            if (intlCredentialProvider == null) {
                intlCredentialProvider = StaticCredentialProvider.create(
                        Credential.builder().accessKeyId(intlAk).accessKeySecret(intlSk).build());
            }
            c = AsyncClient.builder()
                    .region(r)
                    .credentialsProvider(intlCredentialProvider)
                    .overrideConfiguration(ClientOverrideConfiguration.create()
                            .setConnectTimeout(Duration.ofSeconds(8))
                            .setResponseTimeout(Duration.ofSeconds(20)))
                    .build();
            intlClients.put(r, c);
            return c;
        }
    }

    /**
     * 国际站控制面直连（ACS3-HMAC-SHA256，与 E-Mon 同款签名）。
     * SDK 的地域端点在国际站不可靠（2026-12-02 实测：同一实例 ap-southeast-1 返回
     * InstanceNotFound，cn-hongkong 返回 200），因此索引清单不依赖 SDK 的地域解析。
     * 返回 Result 行；非 2xx 抛 CloudProviderException（含厂商原文截断）。
     */
    private List<Map<String, Object>> intlIndicesRaw(String region, String instanceId, int page, int size)
            throws Exception {
        String path = "/openapi/instances/" + instanceId + "/indices";
        String query = "page=" + page + "&size=" + size;
        String isoDate = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")
                .withZone(java.time.ZoneOffset.UTC).format(java.time.Instant.now());
        java.util.TreeMap<String, String> signed = new java.util.TreeMap<>();
        signed.put("accept", "application/json");
        signed.put("x-acs-access-key", intlAk);
        signed.put("x-acs-date", isoDate);
        signed.put("x-acs-signature-nonce", java.util.UUID.randomUUID().toString());
        signed.put("x-acs-version", "2017-06-13");
        StringBuilder canonicalHeaders = new StringBuilder();
        for (Map.Entry<String, String> e : signed.entrySet()) {
            canonicalHeaders.append(e.getKey()).append(':').append(e.getValue()).append(LF);
        }
        String signedHeaders = String.join(";", signed.keySet());
        String payloadHash = sha256Hex("");
        String canonicalRequest = String.join(LF, "GET", path, query,
                canonicalHeaders.toString(), signedHeaders, payloadHash);
        String stringToSign = "ACS3-HMAC-SHA256" + LF + sha256Hex(canonicalRequest);
        String signature = hexHmacSha256(intlSk, stringToSign);
        String url = "https://elasticsearch." + region + ".aliyuncs.com" + path + "?" + query;
        java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                java.net.URI.create(url).toURL().openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        for (Map.Entry<String, String> e : signed.entrySet()) {
            conn.setRequestProperty(e.getKey(), e.getValue());
        }
        conn.setRequestProperty("Authorization", "ACS3-HMAC-SHA256 Credential=" + intlAk
                + ",SignedHeaders=" + signedHeaders + ",Signature=" + signature);
        int status = conn.getResponseCode();
        java.io.InputStream stream = status / 100 == 2 ? conn.getInputStream() : conn.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (stream != null) {
            java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
            reader.close();
        }
        conn.disconnect();
        String bodyText = sb.toString();
        if (status / 100 != 2) {
            throw new CloudProviderException(id(), "国际站索引清单读取失败（HTTP " + status + "）："
                    + abbreviate(bodyText, 240));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> body = MAPPER.readValue(bodyText, Map.class);
        List<Map<String, Object>> rows = new ArrayList<>();
        Object result = body.get("Result");
        if (result instanceof List) {
            for (Object o : (List<?>) result) {
                if (!(o instanceof Map)) continue;
                Map<?, ?> r = (Map<?, ?>) o;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("name", r.get("name"));
                m.put("health", r.get("health"));
                m.put("phase", r.get("phase"));
                m.put("managed", r.get("isManaged"));
                m.put("managedStatus", r.get("managedStatus"));
                m.put("size", r.get("size"));
                m.put("createTime", r.get("createTime"));
                rows.add(m);
            }
        }
        return rows;
    }

    /** 国际实例的控制面地域：逐地域直连探测索引清单（size=1），首个成功的即所在地域并缓存。 */
    private String intlControlRegion(String instanceId) {
        String known = intlControlRegionMemory.get(instanceId);
        if (known != null && !known.isEmpty()) return known;
        for (String region : intlRegions) {
            try {
                intlIndicesRaw(region, instanceId, 1, 1);
                intlControlRegionMemory.put(instanceId, region);
                return region;
            } catch (Exception ignored) {
                /* 该地域控制面无此实例，继续下一个 */
            }
        }
        return intlRegions == null || intlRegions.isEmpty() ? "ap-southeast-1" : intlRegions.get(0);
    }

    /** 国际站索引清单（控制面直连）：页大小语义与 SDK 版一致，响应无总数。 */
    private List<Map<String, Object>> intlListIndices(String instanceId, int page, int size) throws Exception {
        return intlIndicesRaw(intlControlRegion(instanceId), instanceId, page, size);
    }

    /** 扩展观测的 SDK 客户端：国际实例走国际账号 + 控制面地域；国内实例维持原路径。 */
    private AsyncClient insightClient(String instanceId) {
        return isIntlInstance(instanceId)
                ? intlClient(intlControlRegion(instanceId))
                : clientForAny(regionOfInstance(instanceId));
    }

    private String firstRegion() {
        return regions == null || regions.isEmpty() ? "cn-hangzhou" : regions.get(0);
    }
    @Override
    public List<CloudMetricDef> metricCatalog() throws CloudProviderException {
        long now = System.currentTimeMillis();
        List<CloudMetricDef> cached = metricCatalog;
        if (cached != null && now - metricCatalogAt < CATALOG_TTL_MS) return cached;
        synchronized (this) {
            cached = metricCatalog;
            if (cached != null && System.currentTimeMillis() - metricCatalogAt < CATALOG_TTL_MS) return cached;
            boolean domestic = ak != null && !ak.trim().isEmpty() && sk != null && !sk.trim().isEmpty();
            try {
                List<CloudMetricDef> out = new ArrayList<>();
                if (domestic) {
                    com.aliyun.sdk.service.cms20190101.models.DescribeMetricMetaListResponse resp = cms()
                            .describeMetricMetaList(com.aliyun.sdk.service.cms20190101.models.DescribeMetricMetaListRequest
                                    .builder().namespace(CMS_NAMESPACE).pageNumber(1).pageSize(500).build())
                            .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS);
                    com.aliyun.sdk.service.cms20190101.models.DescribeMetricMetaListResponseBody body = resp.getBody();
                    if (body == null || !Boolean.TRUE.equals(body.getSuccess())) {
                        throw new CloudProviderException(id(), "阿里云监控指标目录读取失败："
                                + (body == null ? "空响应" : body.getMessage()));
                    }
                    com.aliyun.sdk.service.cms20190101.models.DescribeMetricMetaListResponseBody.Resources res = body.getResources();
                    if (res != null && res.getResource() != null) {
                        for (com.aliyun.sdk.service.cms20190101.models.DescribeMetricMetaListResponseBody.Resource r
                                : res.getResource()) {
                            CloudMetricDef def = new CloudMetricDef();
                            def.setProvider(id());
                            def.setName(r.getMetricName());
                            def.setLabel(firstNonBlank(r.getDescription(), r.getMetricName()));
                            def.setUnit(r.getUnit());
                            def.setDimensions(splitDims(r.getDimensions()));
                            def.setPeriods(r.getPeriods());
                            def.setPeriodOptions(periodOptions(r.getPeriods()));
                            def.setInstanceScoped(containsIgnoreCase(def.getDimensions(), "clusterId"));
                            def.setKind(kindOf(def.getName(), def.getDimensions()));
                            out.add(def);
                        }
                    }
                }
                /* 国际站第二账号：同一命名空间但账号独立，指标集合可能更多/更少；按 name 去重并入。 */
                if (intlConfigured()) {
                    try {
                        java.util.Set<String> have = new java.util.HashSet<>();
                        for (CloudMetricDef d : out) have.add(d.getName());
                        for (CloudMetricDef d : intlCatalog()) {
                            if (have.add(d.getName())) out.add(d);
                        }
                    } catch (Exception e) {
                        if (!domestic) throw e;
                        logger.warn("阿里云国际站指标目录读取失败（保留国内目录）：{}", rootMessage(e));
                    }
                }
                if (out.isEmpty()) {
                    throw new CloudProviderException(id(), "阿里云监控指标目录为空（国内/国际账号均未取到 acs_elasticsearch 指标）");
                }
                Collections.sort(out, new java.util.Comparator<CloudMetricDef>() {
                    @Override public int compare(CloudMetricDef a, CloudMetricDef b) {
                        int k = safe(a.getKind()).compareTo(safe(b.getKind()));
                        return k != 0 ? k : safe(a.getName()).compareToIgnoreCase(safe(b.getName()));
                    }
                });
                metricCatalog = out;
                metricCatalogAt = System.currentTimeMillis();
                return out;
            } catch (CloudProviderException ce) {
                throw ce;
            } catch (Exception e) {
                throw new CloudProviderException(id(), "阿里云监控指标目录读取失败：" + rootMessage(e), e);
            }
        }
    }
    @Override
    public CloudMetricResult queryMetric(String instanceId, String metric, long fromMs, long toMs,
                                         int periodSeconds, String stat, Map<String, String> dims)
            throws CloudProviderException {
        if (isIntlInstance(instanceId)) {
            return intlQueryMetric(instanceId, metric, fromMs, toMs, periodSeconds, stat, dims);
        }
        String metricName = metric == null ? "" : metric.trim();
        if (metricName.isEmpty()) throw new CloudProviderException(id(), "metric 不能为空");
        long to = toMs > 0 ? toMs : System.currentTimeMillis();
        long from = fromMs > 0 ? fromMs : to - 3600_000L;
        if (from >= to) throw new CloudProviderException(id(), "时间窗非法：fromMs 必须小于 toMs");
        int requestedPeriod = periodSeconds <= 0 ? 60 : periodSeconds;
        String requestedStat = CloudMetricFidelity.normalizeStat(stat);
        if (requestedStat.isEmpty()) requestedStat = "avg";
        CloudMetricDef def = null;
        for (CloudMetricDef d : metricCatalog()) {
            if (metricName.equals(d.getName())) { def = d; break; }
        }
        if (def == null) {
            throw new CloudProviderException(id(), "指标不在阿里云 ES 监控目录：" + metricName);
        }
        int period = CloudMetricFidelity.choosePeriod(def, requestedPeriod, to - from);
        /* 目录只声明到 300s，但 CMS 实测接受更大周期：窗口放不进 1440 点时，用阶梯值单次覆盖，
           避免按 300s 分成几十段（7d 曾退化成只覆盖 120 小时）。 */
        if ((to - from) / (period * 1000L) > CloudMetricFidelity.MAX_POINTS) {
            for (Integer p : CloudMetricFidelity.PERIOD_LADDER) {
                if (p > period && (to - from) / (p * 1000L) <= CloudMetricFidelity.MAX_POINTS) {
                    period = p;
                    break;
                }
            }
        }
        String caliberNote = period != requestedPeriod
                ? ("该指标目录采样 " + CloudMetricFidelity.periodsText(CloudMetricFidelity.supportedPeriods(def))
                    + "s，已按 " + period + "s 查询")
                : null;
        Map<String, String> dimensions = new LinkedHashMap<>();
        boolean instanceDim = def.getDimensions().isEmpty() || containsIgnoreCase(def.getDimensions(), "clusterId");
        if (instanceDim) dimensions.put("clusterId", instanceId);
        if (dims != null) {
            for (Map.Entry<String, String> e : dims.entrySet()) {
                if (e.getKey() == null || e.getKey().trim().isEmpty() || e.getValue() == null) continue;
                dimensions.put(e.getKey(), e.getValue());
            }
        }
        /* 实例事实自动补维度：userId 是 CMS 的账号维度，厂商控制台本来就知道；
           我们只填 clusterId 时，声明 userId+clusterId 的指标同样能取（CMS 会从集群归属推出 userId），
           但声明 userId+clusterId+nodeIP 的节点族若显式给了空 nodeIP 会只剩一条序列。
           这里只补「实例信息确定知道」的维度，其余仍交给维度编辑器（appId 等账号侧枚举值不在其中）。 */
        List<String> autoFilled = new ArrayList<>();
        if (def.getDimensions() != null) {
            for (String declared : def.getDimensions()) {
                if (declared == null || declared.trim().isEmpty()) continue;
                if (dimensions.containsKey(declared)) continue;
                if ("clusterId".equalsIgnoreCase(declared)) continue;
                if ("instanceId".equalsIgnoreCase(declared)) {
                    dimensions.put(declared, instanceId);
                    autoFilled.add(declared);
                }
            }
        }
        CloudMetricResult out = baseResult(instanceId, metricName, def, from, to, period, requestedStat);
        out.setRequestedPeriod(requestedPeriod);
        out.setRequestedStat(requestedStat);
        if (!autoFilled.isEmpty()) {
            caliberNote = CloudMetricFidelity.appendNote(caliberNote,
                    "已按实例信息自动补维度：" + join(autoFilled));
        }
        if (dimensions.isEmpty()) {
            out.setCaliberNote("该指标不按实例维度采集");
            out.setMessage("该指标需要维度：" + join(def.getDimensions()) + "；请在维度编辑器补充后再查询");
            return out;
        }
        if (!instanceDim) {
            List<String> missing = missingDims(def.getDimensions(), dimensions.keySet());
            if (!missing.isEmpty()) {
                caliberNote = CloudMetricFidelity.appendNote(caliberNote,
                        "该指标声明维度 " + join(def.getDimensions()) + "；当前未填 " + join(missing));
            }
        }
        try {
            String dimJson = MAPPER.writeValueAsString(Collections.singletonList(dimensions));
            /* 阿里云 CMS 单次最多回 1440 个点，且目录只声明到 300s——7d/14d 必须分段拉，
               否则只覆盖前 120 小时。节点类指标一个时间点回 N 个节点，1440 点预算要按
               序列数均分，否则单段只能覆盖 1440/N 个时间点（实测 9 节点只剩最近 3 小时）。 */
            int expectedSeries = Math.max(1, expectedSeriesCount(def, instanceId, dimensions));
            int pointsPerWindow = (int) Math.max(1L, (long) CloudMetricFidelity.MAX_POINTS / expectedSeries);
            long windowMs = pointsPerWindow * (long) period * 1000L;
            List<Map<String, Object>> rows = new ArrayList<>();
            int windows = 0;
            /* Length 是「行」预算而不是「时间点」预算：一个时间点 N 个节点就占 N 行。
               实测（2026-11-29, 9 节点实例）：Length=1440 + 24h/60s 只回 2 个节点
               （perNode 608/832 点），Length=200 + 1h 只回 4 个节点——多节点指标的
               后 7 个节点被静默截掉，页面上就是「节点数不全」。这里按预估序列数放大预算。 */
            int lengthBudget = (int) Math.min(10_000L,
                    (long) CloudMetricFidelity.MAX_POINTS * Math.max(1, expectedSeries));
            for (long cursor = from; cursor < to; cursor += windowMs) {
                long windowEnd = Math.min(to, cursor + windowMs);
                com.aliyun.sdk.service.cms20190101.models.DescribeMetricListResponse resp = cms()
                        .describeMetricList(com.aliyun.sdk.service.cms20190101.models.DescribeMetricListRequest.builder()
                                .namespace(CMS_NAMESPACE).metricName(metricName).dimensions(dimJson)
                                .startTime(String.valueOf(cursor)).endTime(String.valueOf(windowEnd))
                                .period(String.valueOf(period))
                                .length(String.valueOf(lengthBudget)).build())
                        .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS);
                com.aliyun.sdk.service.cms20190101.models.DescribeMetricListResponseBody body = resp.getBody();
                if (body == null || !Boolean.TRUE.equals(body.getSuccess())) {
                    throw new CloudProviderException(id(), "阿里云监控查询失败："
                            + (body == null ? "空响应" : body.getMessage()));
                }
                String dp = body.getDatapoints();
                if (dp != null && !dp.trim().isEmpty()) {
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> part = MAPPER.readValue(dp, List.class);
                    rows.addAll(part);
                }
                windows++;
            }
            if (rows.isEmpty()) {
                out.setMessage("该时间窗无数据（指标可能存在额外维度要求或采集延迟）");
                out.setCaliberNote(caliberNote);
                return out;
            }
            if (windows > 1) {
                caliberNote = CloudMetricFidelity.appendNote(caliberNote,
                        "时间窗超过单次 1440 点，已分 " + windows + " 段拉取");
            }
            List<String> available = availableStats(rows);
            out.setAvailableStats(available);
            String effective = CloudMetricFidelity.chooseStat(
                    available.isEmpty() ? Collections.singletonList(requestedStat) : available, requestedStat);
            if (!available.isEmpty() && !effective.equals(requestedStat)) {
                caliberNote = CloudMetricFidelity.appendNote(caliberNote,
                        "该指标仅返回 " + statsText(available) + "，已按" + CloudMetricFidelity.statLabel(effective) + "展示");
            }
            List<CloudMetricResult.Series> series = parseSeries(rows, effective);
            if (series.isEmpty() && !available.isEmpty()) {
                for (String alt : available) {
                    if (alt.equals(effective)) continue;
                    List<CloudMetricResult.Series> retry = parseSeries(rows, alt);
                    if (!retry.isEmpty()) {
                        effective = alt;
                        series = retry;
                        caliberNote = CloudMetricFidelity.appendNote(caliberNote,
                                "已按" + CloudMetricFidelity.statLabel(effective) + "展示");
                        break;
                    }
                }
            }
            boolean trimmed = false;
            for (CloudMetricResult.Series s : series) {
                Collections.sort(s.getPoints(), new java.util.Comparator<CloudMetricResult.Point>() {
                    @Override public int compare(CloudMetricResult.Point a, CloudMetricResult.Point b) {
                        return Long.compare(a.getTs(), b.getTs());
                    }
                });
                if (s.getPoints().size() > CloudMetricFidelity.MAX_POINTS) {
                    s.setPoints(new ArrayList<>(s.getPoints()
                            .subList(s.getPoints().size() - CloudMetricFidelity.MAX_POINTS, s.getPoints().size())));
                    trimmed = true;
                }
                if (!s.getPoints().isEmpty()) {
                    s.setLast(s.getPoints().get(s.getPoints().size() - 1).getValue());
                }
            }
            if (trimmed) {
                caliberNote = CloudMetricFidelity.appendNote(caliberNote,
                        "时间窗超过 " + CloudMetricFidelity.MAX_POINTS + " 点，仅展示最近 " + CloudMetricFidelity.MAX_POINTS + " 点");
            }
            out.setStat(effective);
            out.setCaliberNote(caliberNote);
            out.setSeries(series);
            CloudMetricDimensions.apply(out, dims);
            if (out.getSeries() == null || out.getSeries().isEmpty()) {
                if (out.getMessage() == null) out.setMessage("该时间窗无数据（指标可能存在额外维度要求或采集延迟）");
            }
            return out;
        } catch (CloudProviderException ce) {
            throw ce;
        } catch (Exception e) {
            throw new CloudProviderException(id(), "阿里云监控查询失败：" + rootMessage(e), e);
        }
    }
    /** 阿里云目录只给周期，统计类型由实际数据点回传后校准。
     *  同时并入实测可用的更大周期阶梯（目录只声明到 300s，但 900/1800/3600/21600/86400 实测可用），
     *  否则长窗口的「自动」周期会显示成目录封顶值，与实际查询周期不一致。 */
    private static List<CloudMetricPeriod> periodOptions(String periods) {
        List<CloudMetricPeriod> out = new ArrayList<>();
        java.util.LinkedHashSet<Integer> all = new java.util.LinkedHashSet<>(CloudMetricFidelity.parsePeriods(periods));
        all.addAll(CloudMetricFidelity.PERIOD_LADDER);
        List<Integer> sorted = new ArrayList<>(all);
        Collections.sort(sorted);
        for (Integer p : sorted) {
            out.add(new CloudMetricPeriod(p, new ArrayList<String>()));
        }
        return out;
    }
    private static final java.util.Map<String, String> DP_STAT_KEYS = new java.util.LinkedHashMap<>();
    static {
        DP_STAT_KEYS.put("Average", "avg");
        DP_STAT_KEYS.put("Maximum", "max");
        DP_STAT_KEYS.put("Minimum", "min");
        DP_STAT_KEYS.put("Sum", "sum");
        DP_STAT_KEYS.put("Value", "value");
    }
    /** 预估该指标一次回多少条序列：按节点采集的按集群节点数，其余按 1 条。 */
    private int expectedSeriesCount(CloudMetricDef def, String instanceId, Map<String, String> dims) {
        if (def == null || dims == null) return 1;
        boolean perNode = false;
        for (String d : def.getDimensions()) {
            if ("nodeIP".equalsIgnoreCase(d)) { perNode = true; break; }
        }
        if (!perNode || dims.get("nodeIP") != null) return 1;
        int nodes = 0;
        try {
            CloudInstanceDetail detail = instanceId == null ? null : detail(instanceId);
            if (detail != null && detail.getNodes() != null) nodes = detail.getNodes().size();
        } catch (Exception ignored) { }
        return nodes > 0 ? Math.min(nodes, 64) : 8;
    }
    static List<String> availableStats(List<Map<String, Object>> rows) {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        if (rows != null) for (Map<String, Object> row : rows) {
            for (Map.Entry<String, String> e : DP_STAT_KEYS.entrySet()) {
                if (row.get(e.getKey()) instanceof Number) out.add(e.getValue());
            }
        }
        return CloudMetricFidelity.normalizeStats(out);
    }
    private static String statsText(List<String> stats) {
        StringBuilder sb = new StringBuilder();
        for (String s : stats) {
            if (sb.length() > 0) sb.append('/');
            sb.append(CloudMetricFidelity.statLabel(s));
        }
        return sb.toString();
    }
    static List<CloudMetricResult.Series> parseSeries(List<Map<String, Object>> rows, String stat) {
        String key = statKey(stat);
        Map<String, CloudMetricResult.Series> byKey = new LinkedHashMap<>();
        if (rows != null) for (Map<String, Object> row : rows) {
            Object tsObj = row.get("timestamp");
            if (!(tsObj instanceof Number)) continue;
            long ts = ((Number) tsObj).longValue();
            Object raw = row.get(key);
            if (!(raw instanceof Number)) continue;
            double value = ((Number) raw).doubleValue();
            Map<String, String> tags = new LinkedHashMap<>();
            for (Map.Entry<String, Object> e : row.entrySet()) {
                String k = e.getKey();
                if ("timestamp".equals(k) || DP_STAT_KEYS.containsKey(k)
                        || "clusterId".equals(k) || e.getValue() == null) {
                    continue;
                }
                tags.put(k, String.valueOf(e.getValue()));
            }
            String seriesKey = tags.toString();
            CloudMetricResult.Series series = byKey.get(seriesKey);
            if (series == null) {
                series = new CloudMetricResult.Series();
                series.setTags(tags);
                byKey.put(seriesKey, series);
            }
            series.getPoints().add(new CloudMetricResult.Point(ts, value));
        }
        return new ArrayList<>(byKey.values());
    }
    private static CloudMetricResult baseResult(String instanceId, String metric, CloudMetricDef def,
                                                long from, long to, int period, String stat) {
        CloudMetricResult out = new CloudMetricResult();
        out.setProvider(def.getProvider());
        out.setInstanceId(instanceId);
        out.setMetric(metric);
        out.setLabel(def.getLabel());
        out.setUnit(def.getUnit());
        out.setStat(stat == null || stat.trim().isEmpty() ? "avg" : stat.trim().toLowerCase());
        out.setFromMs(from);
        out.setToMs(to);
        out.setPeriod(period);
        return out;
    }
    private static String statKey(String stat) {
        String s = stat == null ? "avg" : stat.trim().toLowerCase();
        if ("max".equals(s)) return "Maximum";
        if ("min".equals(s)) return "Minimum";
        if ("value".equals(s) || "last".equals(s)) return "Value";
        if ("sum".equals(s)) return "Sum";
        return "Average";
    }
    private static List<String> splitDims(String dims) {
        List<String> out = new ArrayList<>();
        if (dims == null) return out;
        for (String s : dims.split(",")) {
            String t = s.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }
    private static boolean containsIgnoreCase(List<String> values, String target) {
        for (String v : values) if (v != null && v.equalsIgnoreCase(target)) return true;
        return false;
    }
    private static List<String> missingDims(List<String> required, java.util.Set<String> provided) {
        List<String> out = new ArrayList<>();
        if (required == null || provided == null) return out;
        for (String r : required) {
            if (r == null || r.trim().isEmpty()) continue;
            boolean found = false;
            for (String p : provided) {
                if (p != null && p.equalsIgnoreCase(r)) { found = true; break; }
            }
            if (!found) out.add(r);
        }
        return out;
    }
    /* 归组按「能否用实例自身维度取到数」判定，不按指标名的字面语义：
       CMS 的 IndexQueryQPS/IndexPrimaryDocs 等 10 个指标全靠 appId（应用维度）才能查，
       而 appId 是账号侧枚举值、无法从实例信息推出；把它们放在「索引指标」里，
       用户看到的就是一整组永远空白的图（产线截图实况）。
       但 IndexSearchQPS / IndexSearchDelayMax 声明的是 userId+clusterId——实例可达，
       按控制台语义就该在「索引指标」组里。因此：clusterId 可达的按名字进 index/cluster/node，
       只有账号侧维度（appId/appType/action/hotwarm）的才进 app。 */
    static String kindOf(String name, List<String> dims) {
        String n = name == null ? "" : name.toLowerCase();
        boolean clusterScoped = containsIgnoreCase(dims, "clusterId");
        if (clusterScoped) {
            if (n.startsWith("cluster")) return "cluster";
            if (n.contains("node") || n.startsWith("master") || n.startsWith("warm")
                    || n.startsWith("jvm") || n.contains("threadpool") || n.contains("gc")) {
                return "node";
            }
            if (n.startsWith("index")) return "index";
            return "cluster";
        }
        if (containsIgnoreCase(dims, "instanceId")) return "node";
        return "app";
    }
    private ICredentialProvider credentials() {
        if (credentialProvider == null) {
            synchronized (this) {
                if (credentialProvider == null) {
                    credentialProvider = StaticCredentialProvider.create(
                            Credential.builder().accessKeyId(ak).accessKeySecret(sk).build());
                }
            }
        }
        return credentialProvider;
    }
    private com.aliyun.sdk.service.cms20190101.AsyncClient cms() {
        if (cmsClient != null) return cmsClient;
        synchronized (this) {
            if (cmsClient != null) return cmsClient;
            cmsClient = com.aliyun.sdk.service.cms20190101.AsyncClient.builder()
                    .region("cn-hangzhou")
                    .credentialsProvider(credentials())
                    .overrideConfiguration(ClientOverrideConfiguration.create()
                            .setConnectTimeout(Duration.ofSeconds(8))
                            .setResponseTimeout(Duration.ofSeconds(20)))
                    .build();
            return cmsClient;
        }
    }
    /**
     * 单面分页：只打该面一次请求（offset/limit 生效），避免「总数 525、只看得到 100 条」。
     * 索引清单的响应头没有总数（只有托管/OOS 计数），用「满页即还有更多」推断；
     * 日志/事件/诊断有 XTotalCount，按精确总数翻页。
     */
    @Override
    public CloudInsightSnapshot.Section insightPage(String instanceId, String section, int offset, int limit)
            throws CloudProviderException {
        String key = section == null ? "" : section.trim();
        int size = Math.max(1, Math.min(limit <= 0 ? 100 : limit, 500));
        int start = Math.max(0, offset);
        int page = start / size + 1;
        AsyncClient client = insightClient(instanceId);
        CloudInsightSnapshot tmp = new CloudInsightSnapshot();
        tmp.setProvider(id());
        tmp.setInstanceId(instanceId);
        tmp.setGeneratedAt(System.currentTimeMillis());
        if ("indices".equals(key)) {
            CloudInsightSnapshot.Section out = tmp.section("indices", "索引清单");
            /* 国际实例：控制面 SDK 的地域端点不可靠，走直连（与快照面同一实现）。 */
            if (isIntlInstance(instanceId)) {
                try {
                    List<Map<String, Object>> rows = intlListIndices(instanceId, page, size);
                    out.rows(rows, -1, start);
                    out.setMore(rows.size() >= size);
                    out.setNote("ListInstanceIndices（国际站控制面） · 第 " + page
                            + " 页（该接口不返回总数，按满页判断是否还有更多）");
                } catch (Exception e) {
                    out.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                    out.setNote("读取失败：" + rootMessage(e));
                }
                return out;
            }
            try {
                com.aliyun.sdk.service.elasticsearch20170613.models.ListInstanceIndicesResponseBody body =
                        client.listInstanceIndices(com.aliyun.sdk.service.elasticsearch20170613.models
                                .ListInstanceIndicesRequest.builder().instanceId(instanceId)
                                .page(page).size(size).build())
                                .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS).getBody();
                List<Map<String, Object>> rows = new ArrayList<>();
                if (body != null && body.getResult() != null) {
                    for (com.aliyun.sdk.service.elasticsearch20170613.models
                            .ListInstanceIndicesResponseBody.Result r : body.getResult()) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("name", r.getName());
                        m.put("health", r.getHealth());
                        m.put("phase", r.getPhase());
                        m.put("managed", r.getIsManaged());
                        m.put("managedStatus", r.getManagedStatus());
                        m.put("size", r.getSize());
                        m.put("createTime", r.getCreateTime());
                        rows.add(m);
                    }
                }
                out.rows(rows, -1, start);
                out.setMore(rows.size() >= size);
                out.setNote("ListInstanceIndices · 第 " + page + " 页（该接口不返回总数，按满页判断是否还有更多）");
            } catch (Exception e) {
                out.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                out.setNote("读取失败：" + rootMessage(e));
            }
            return out;
        }
        if ("logs".equals(key)) {
            CloudInsightSnapshot.Section out = tmp.section("logs", "运行日志");
            try {
                long now = System.currentTimeMillis();
                com.aliyun.sdk.service.elasticsearch20170613.models.ListSearchLogResponseBody body =
                        client.listSearchLog(com.aliyun.sdk.service.elasticsearch20170613.models
                                .ListSearchLogRequest.builder().instanceId(instanceId).type("INSTANCELOG")
                                .query("_all").size(size).page(page)
                                .beginTime(now - 6L * 3600_000L).endTime(now).build())
                                .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS).getBody();
                List<Map<String, Object>> rows = new ArrayList<>();
                if (body != null && body.getResult() != null) {
                    for (com.aliyun.sdk.service.elasticsearch20170613.models
                            .ListSearchLogResponseBody.Result r : body.getResult()) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("timestamp", r.getTimestamp());
                        m.put("level", r.getLevel());
                        m.put("host", r.getHost());
                        String content = r.getContent();
                        m.put("content", content != null && content.length() > 400 ? content.substring(0, 400) : content);
                        rows.add(m);
                    }
                }
                int total = totalOf(body == null ? null : body.getHeaders());
                out.rows(rows, total > 0 ? total : rows.size(), start);
                out.setNote("最近 6 小时 · ListSearchLog");
            } catch (Exception e) {
                out.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                out.setNote("读取失败：" + rootMessage(e));
            }
            return out;
        }
        if ("events".equals(key)) {
            CloudInsightSnapshot.Section out = tmp.section("events", "运维事件");
            try {
                com.aliyun.sdk.service.elasticsearch20170613.models.ListInstanceHistoryEventsResponseBody body =
                        client.listInstanceHistoryEvents(com.aliyun.sdk.service.elasticsearch20170613.models
                                .ListInstanceHistoryEventsRequest.builder().instanceId(instanceId)
                                .size(size).page(page).build())
                                .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS).getBody();
                List<Map<String, Object>> rows = new ArrayList<>();
                if (body != null && body.getResult() != null) {
                    for (com.aliyun.sdk.service.elasticsearch20170613.models
                            .ListInstanceHistoryEventsResponseBody.Result r : body.getResult()) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("eventType", r.getEventType());
                        m.put("level", r.getEventLevel());
                        m.put("status", r.getEventCycleStatus());
                        m.put("nodeIp", r.getNodeIP());
                        m.put("createTime", r.getEventCreateTime());
                        m.put("executeTime", r.getEventExecuteTime());
                        m.put("finishTime", r.getEventFinashTime());
                        rows.add(m);
                    }
                }
                int total = totalOf(body == null ? null : body.getHeaders());
                out.rows(rows, total > 0 ? total : rows.size(), start);
                out.setNote("ListInstanceHistoryEvents");
            } catch (Exception e) {
                out.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                out.setNote("读取失败：" + rootMessage(e));
            }
            return out;
        }
        if ("diagnose".equals(key)) {
            CloudInsightSnapshot.Section out = tmp.section("diagnose", "诊断报告");
            try {
                long now = System.currentTimeMillis();
                com.aliyun.sdk.service.elasticsearch20170613.models.ListDiagnoseReportResponseBody body =
                        client.listDiagnoseReport(com.aliyun.sdk.service.elasticsearch20170613.models
                                .ListDiagnoseReportRequest.builder().instanceId(instanceId).size(size).page(page)
                                .startTime(now - 7L * 24 * 3600_000L).endTime(now).build())
                                .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS).getBody();
                List<Map<String, Object>> rows = new ArrayList<>();
                if (body != null && body.getResult() != null) {
                    for (com.aliyun.sdk.service.elasticsearch20170613.models
                            .ListDiagnoseReportResponseBody.Result r : body.getResult()) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("reportId", r.getReportId());
                        m.put("state", r.getState());
                        m.put("trigger", r.getTrigger());
                        m.put("health", r.getHealth());
                        m.put("createTime", r.getCreateTime());
                        rows.add(m);
                    }
                }
                int total = totalOf(body == null ? null : body.getHeaders());
                out.rows(rows, total > 0 ? total : rows.size(), start);
                out.setNote("最近 7 天 · ListDiagnoseReport");
            } catch (Exception e) {
                out.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                out.setNote("需要实例侧诊断能力与 RAM 授权：" + rootMessage(e));
            }
            return out;
        }
        return CloudEsProvider.super.insightPage(instanceId, section, offset, limit);
    }
    @Override
    public CloudInsightSnapshot insights(String instanceId) throws CloudProviderException {
        final CloudInsightSnapshot out = new CloudInsightSnapshot();
        out.setProvider(id());
        out.setInstanceId(instanceId);
        out.setGeneratedAt(System.currentTimeMillis());
        final AsyncClient client = insightClient(instanceId);
        /* 固定面序先建：并发任务各写自己的 Section，Future.get 建立可见性，输出顺序与串行版一致。 */
        final CloudInsightSnapshot.Section idx = out.section("indices", "索引清单");
        final CloudInsightSnapshot.Section shards = out.section("shardRecoveries", "分片恢复");
        final CloudInsightSnapshot.Section events = out.section("events", "运维事件");
        final CloudInsightSnapshot.Section logs = out.section("logs", "运行日志");
        final CloudInsightSnapshot.Section dyn = out.section("dynamicSettings", "动态配置");
        final CloudInsightSnapshot.Section diag = out.section("diagnose", "诊断报告");
        final CloudInsightSnapshot.Section dash = out.section("emonDashboards", "E-Mon 监控大盘");
        final CloudInsightSnapshot.Section emonAlerts = out.section("emonAlerts", "E-Mon 告警");
        final CloudInsightSnapshot.Section snap = out.section("snapshotRepos", "快照仓库");
        /* E-Mon 的 ProjectId 形如 es-<账号UID>，不是实例 ID；国际实例必须用国际账号的 UID。 */
        String emonUid = accountUid(instanceId);
        final String projectId = emonUid == null || emonUid.trim().isEmpty()
                ? null : "es-" + emonUid.trim();
        final Map<String, Long> faceMs = new ConcurrentHashMap<>();
        final long startedAt = System.currentTimeMillis();
        final List<Future<?>> futures = new ArrayList<>();
        final List<CloudInsightSnapshot.Section> sections = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(INSIGHTS_FACE_THREADS, new ThreadFactory() {
            @Override public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "esq-cloud-insights");
                t.setDaemon(true);
                return t;
            }
        });
        try {
            /* 索引清单：控制台「索引管理」的只读口径（健康/阶段/大小/ILM）。 */
            sections.add(idx);
            futures.add(submitInsightFace(pool, faceMs, "indices", idx, () -> {
                if (applyInsightAsset(instanceId + "|indices", idx)) return;
                try {
                    /* 国际实例：控制面 SDK 的地域端点不可靠（实测 ap-southeast-1 404 / cn-hongkong 200），
                       索引清单走国际账号直连（ACS3 签名），与分页面同一实现。 */
                    if (isIntlInstance(instanceId)) {
                        List<Map<String, Object>> rows = intlListIndices(instanceId, 1, 200);
                        idx.rows(rows, rows.size());
                        idx.setNote(rows.isEmpty() ? "该实例当前没有索引"
                                : "来自 ListInstanceIndices（国际站控制面）");
                        rememberInsightAsset(instanceId + "|indices", idx);
                        return;
                    }
                    com.aliyun.sdk.service.elasticsearch20170613.models.ListInstanceIndicesResponseBody body =
                            client.listInstanceIndices(com.aliyun.sdk.service.elasticsearch20170613.models
                                    .ListInstanceIndicesRequest.builder().instanceId(instanceId).page(1).size(200).build())
                                    .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS).getBody();
                    List<Map<String, Object>> rows = new ArrayList<>();
                    int total = 0;
                    if (body != null && body.getResult() != null) {
                        total = body.getResult().size();
                        for (com.aliyun.sdk.service.elasticsearch20170613.models
                                .ListInstanceIndicesResponseBody.Result r : body.getResult()) {
                            Map<String, Object> m = new LinkedHashMap<>();
                            m.put("name", r.getName());
                            m.put("health", r.getHealth());
                            m.put("phase", r.getPhase());
                            m.put("managed", r.getIsManaged());
                            m.put("managedStatus", r.getManagedStatus());
                            m.put("size", r.getSize());
                            m.put("createTime", r.getCreateTime());
                            rows.add(m);
                        }
                    }
                    idx.rows(rows, total);
                    idx.setNote(rows.isEmpty() ? "该实例当前没有索引" : "来自 ListInstanceIndices");
                } catch (Exception e) {
                    idx.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                    idx.setNote("读取失败：" + rootMessage(e));
                }
                rememberInsightAsset(instanceId + "|indices", idx);
            }));
            /* 分片恢复：进行中的迁移/恢复；接口可用但当前无恢复时是真空集。 */
            sections.add(shards);
            futures.add(submitInsightFace(pool, faceMs, "shardRecoveries", shards, () -> {
                try {
                    com.aliyun.sdk.service.elasticsearch20170613.models.ListShardRecoveriesResponseBody body =
                            client.listShardRecoveries(com.aliyun.sdk.service.elasticsearch20170613.models
                                    .ListShardRecoveriesRequest.builder().instanceId(instanceId).build())
                                    .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS).getBody();
                    List<Map<String, Object>> rows = new ArrayList<>();
                    if (body != null && body.getResult() != null) {
                        for (com.aliyun.sdk.service.elasticsearch20170613.models
                                .ListShardRecoveriesResponseBody.Result r : body.getResult()) {
                            Map<String, Object> m = new LinkedHashMap<>();
                            m.put("index", r.getIndex());
                            m.put("stage", r.getStage());
                            m.put("sourceNode", r.getSourceNode());
                            m.put("targetNode", r.getTargetNode());
                            m.put("bytesPercent", r.getBytesPercent());
                            m.put("filesPercent", r.getFilesPercent());
                            m.put("translogOpsPercent", r.getTranslogOpsPercent());
                            rows.add(m);
                        }
                    }
                    shards.rows(rows, rows.size());
                    shards.setNote(rows.isEmpty() ? "当前没有进行中的分片恢复" : "来自 ListShardRecoveries");
                } catch (Exception e) {
                    shards.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                    shards.setNote("读取失败：" + rootMessage(e));
                }
            }));
            /* 运维事件：实例级变更/故障记录（控制台「事件记录」）。 */
            sections.add(events);
            futures.add(submitInsightFace(pool, faceMs, "events", events, () -> {
                try {
                    com.aliyun.sdk.service.elasticsearch20170613.models.ListInstanceHistoryEventsResponseBody body =
                            client.listInstanceHistoryEvents(com.aliyun.sdk.service.elasticsearch20170613.models
                                    .ListInstanceHistoryEventsRequest.builder().instanceId(instanceId).size(20).build())
                                    .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS).getBody();
                    List<Map<String, Object>> rows = new ArrayList<>();
                    if (body != null && body.getResult() != null) {
                        for (com.aliyun.sdk.service.elasticsearch20170613.models
                                .ListInstanceHistoryEventsResponseBody.Result r : body.getResult()) {
                            Map<String, Object> m = new LinkedHashMap<>();
                            m.put("eventType", r.getEventType());
                            m.put("level", r.getEventLevel());
                            m.put("status", r.getEventCycleStatus());
                            m.put("nodeIp", r.getNodeIP());
                            m.put("createTime", r.getEventCreateTime());
                            m.put("executeTime", r.getEventExecuteTime());
                            m.put("finishTime", r.getEventFinashTime());
                            rows.add(m);
                        }
                    }
                    int total = totalOf(body == null ? null : body.getHeaders());
                    events.rows(rows, total > 0 ? total : rows.size());
                    events.setNote(rows.isEmpty() ? "该时间范围内没有运维事件" : "来自 ListInstanceHistoryEvents");
                } catch (Exception e) {
                    events.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                    events.setNote("读取失败：" + rootMessage(e));
                }
            }));
            /* 运行日志：控制台「日志查询」的 INSTANCELOG。 */
            sections.add(logs);
            futures.add(submitInsightFace(pool, faceMs, "logs", logs, () -> {
                try {
                    long now = System.currentTimeMillis();
                    com.aliyun.sdk.service.elasticsearch20170613.models.ListSearchLogResponseBody body =
                            client.listSearchLog(com.aliyun.sdk.service.elasticsearch20170613.models
                                    .ListSearchLogRequest.builder().instanceId(instanceId).type("INSTANCELOG")
                                    .query("_all").size(20).beginTime(now - 6L * 3600_000L).endTime(now).build())
                                    .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS).getBody();
                    List<Map<String, Object>> rows = new ArrayList<>();
                    if (body != null && body.getResult() != null) {
                        for (com.aliyun.sdk.service.elasticsearch20170613.models
                                .ListSearchLogResponseBody.Result r : body.getResult()) {
                            Map<String, Object> m = new LinkedHashMap<>();
                            m.put("timestamp", r.getTimestamp());
                            m.put("level", r.getLevel());
                            m.put("host", r.getHost());
                            String content = r.getContent();
                            m.put("content", content != null && content.length() > 400 ? content.substring(0, 400) : content);
                            rows.add(m);
                        }
                    }
                    int total = totalOf(body == null ? null : body.getHeaders());
                    logs.rows(rows, total > 0 ? total : rows.size());
                    logs.setNote(rows.isEmpty() ? "最近 6 小时的运行日志为空" : "最近 6 小时 · 来自 ListSearchLog");
                } catch (Exception e) {
                    logs.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                    logs.setNote(needSome(instanceId) + rootMessage(e));
                }
            }));
            /* 动态配置：控制台「集群配置」里可读的 transient/persistent 设置。 */
            sections.add(dyn);
            futures.add(submitInsightFace(pool, faceMs, "dynamicSettings", dyn, () -> {
                try {
                    com.aliyun.sdk.service.elasticsearch20170613.models.DescribeDynamicSettingsResponseBody body =
                            client.describeDynamicSettings(com.aliyun.sdk.service.elasticsearch20170613.models
                                    .DescribeDynamicSettingsRequest.builder().instanceId(instanceId).build())
                                    .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS).getBody();
                    Map<String, Object> m = new LinkedHashMap<>();
                    List<Map<String, Object>> rows = new ArrayList<>();
                    if (body != null && body.getResult() != null) {
                        m.put("raw", body.getResult());
                        rows.add(m);
                    }
                    dyn.rows(rows, rows.size());
                    dyn.setNote(rows.isEmpty() ? "无可读的动态配置" : "transient + persistent");
                } catch (Exception e) {
                    dyn.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                    dyn.setNote("读取失败：" + rootMessage(e));
                }
            }));
            /* 诊断报告：控制台「智能诊断」。需要实例侧诊断能力与授权。 */
            sections.add(diag);
            futures.add(submitInsightFace(pool, faceMs, "diagnose", diag, () -> {
                try {
                    long now = System.currentTimeMillis();
                    com.aliyun.sdk.service.elasticsearch20170613.models.ListDiagnoseReportResponseBody body =
                            client.listDiagnoseReport(com.aliyun.sdk.service.elasticsearch20170613.models
                                    .ListDiagnoseReportRequest.builder().instanceId(instanceId).size(10)
                                    .startTime(now - 7L * 24 * 3600_000L).endTime(now).build())
                                    .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS).getBody();
                    List<Map<String, Object>> rows = new ArrayList<>();
                    if (body != null && body.getResult() != null) {
                        for (com.aliyun.sdk.service.elasticsearch20170613.models
                                .ListDiagnoseReportResponseBody.Result r : body.getResult()) {
                            Map<String, Object> m = new LinkedHashMap<>();
                            m.put("reportId", r.getReportId());
                            m.put("state", r.getState());
                            m.put("trigger", r.getTrigger());
                            m.put("health", r.getHealth());
                            m.put("createTime", r.getCreateTime());
                            rows.add(m);
                        }
                    }
                    int total = totalOf(body == null ? null : body.getHeaders());
                    diag.rows(rows, total > 0 ? total : rows.size());
                    diag.setNote(rows.isEmpty() ? "最近 7 天没有诊断报告（可在控制台手动触发一次）" : "最近 7 天 · ListDiagnoseReport");
                } catch (Exception e) {
                    diag.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                    diag.setNote("需要实例侧诊断能力与 RAM 授权：" + rootMessage(e));
                }
            }));
            /* E-Mon「集群监控」大盘与告警：官方控制台监控页的大盘就是这个接口。
               未开通/未授权是稳定状态，负结果缓存 10 分钟；命中缓存时原样还原 state/note。 */
            sections.add(dash);
            futures.add(submitInsightFace(pool, faceMs, "emonDashboards", dash, () -> {
                if (applyInsightNegative(instanceId + "|emonDashboards", dash)) return;
                if (projectId == null) {
                    dash.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                    dash.setNote("无法确定账号 UID，E-Mon 项目不可定位（ProjectId 形如 es-<账号UID>）");
                    return;
                }
                try {
                    com.aliyun.sdk.service.elasticsearch20170613.models.GetEmonGrafanaDashboardsResponseBody body =
                            client.getEmonGrafanaDashboards(com.aliyun.sdk.service.elasticsearch20170613.models
                                    .GetEmonGrafanaDashboardsRequest.builder().projectId(projectId).build())
                                    .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS).getBody();
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("projectId", projectId);
                    m.put("success", body == null ? null : body.getSuccess());
                    m.put("code", body == null ? null : body.getCode());
                    m.put("message", body == null ? null : body.getMessage());
                    List<Map<String, Object>> rows = new ArrayList<>();
                    if (body != null && Boolean.TRUE.equals(body.getSuccess())) rows.add(m);
                    dash.rows(rows, rows.size());
                    dash.setNote(rows.isEmpty() ? "该实例未开通 E-Mon（控制台集群监控大盘）" : "E-Mon 大盘可用");
                } catch (Exception e) {
                    dash.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                    String msg = rootMessage(e);
                    /* 厂商 Grafana 代理实测会 500（InternalServerError）：别把服务端故障写成「未开通/未授权」。 */
                    dash.setNote(msg.contains("InternalServerError") || msg.contains("code: 500")
                            ? "E-Mon 大盘服务暂不可用（厂商 InternalServerError）：" + abbreviate(msg, 160)
                            : "该实例未开通 E-Mon 或 RAM 未授权：" + msg);
                }
                rememberInsightNegative(instanceId + "|emonDashboards", dash);
            }));
            sections.add(emonAlerts);
            futures.add(submitInsightFace(pool, faceMs, "emonAlerts", emonAlerts, () -> {
                if (applyInsightNegative(instanceId + "|emonAlerts", emonAlerts)) return;
                if (projectId == null) {
                    emonAlerts.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                    emonAlerts.setNote("无法确定账号 UID，E-Mon 项目不可定位（ProjectId 形如 es-<账号UID>）");
                    return;
                }
                try {
                    com.aliyun.sdk.service.elasticsearch20170613.models.GetEmonGrafanaAlertsResponseBody body =
                            client.getEmonGrafanaAlerts(com.aliyun.sdk.service.elasticsearch20170613.models
                                    .GetEmonGrafanaAlertsRequest.builder().projectId(projectId).build())
                                    .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS).getBody();
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("projectId", projectId);
                    m.put("success", body == null ? null : body.getSuccess());
                    m.put("code", body == null ? null : body.getCode());
                    m.put("message", body == null ? null : body.getMessage());
                    List<Map<String, Object>> rows = new ArrayList<>();
                    if (body != null && Boolean.TRUE.equals(body.getSuccess())) rows.add(m);
                    emonAlerts.rows(rows, rows.size());
                    emonAlerts.setNote(rows.isEmpty() ? "该实例未开通 E-Mon 告警" : "E-Mon 告警可用");
                } catch (Exception e) {
                    emonAlerts.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                    String msg = rootMessage(e);
                    emonAlerts.setNote(msg.contains("InternalServerError") || msg.contains("code: 500")
                            ? "E-Mon 告警服务暂不可用（厂商 InternalServerError）：" + abbreviate(msg, 160)
                            : "该实例未开通 E-Mon 或 RAM 未授权：" + msg);
                }
                rememberInsightNegative(instanceId + "|emonAlerts", emonAlerts);
            }));
            /* 快照仓库：控制台「数据备份」的只读清单。 */
            sections.add(snap);
            futures.add(submitInsightFace(pool, faceMs, "snapshotRepos", snap, () -> {
                if (applyInsightAsset(instanceId + "|snapshotRepos", snap)) return;
                try {
                    com.aliyun.sdk.service.elasticsearch20170613.models.ListSnapshotReposByInstanceIdResponseBody body =
                            client.listSnapshotReposByInstanceId(com.aliyun.sdk.service.elasticsearch20170613.models
                                    .ListSnapshotReposByInstanceIdRequest.builder().instanceId(instanceId).build())
                                    .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS).getBody();
                    List<Map<String, Object>> rows = new ArrayList<>();
                    if (body != null && body.getResult() != null) {
                        for (com.aliyun.sdk.service.elasticsearch20170613.models
                                .ListSnapshotReposByInstanceIdResponseBody.Result r : body.getResult()) {
                            Map<String, Object> m = new LinkedHashMap<>();
                            m.put("repoPath", r.getRepoPath());
                            m.put("snapWarehouse", r.getSnapWarehouse());
                            m.put("instanceId", r.getInstanceId());
                            m.put("status", r.getStatus());
                            rows.add(m);
                        }
                    }
                    snap.rows(rows, rows.size());
                    snap.setNote(rows.isEmpty() ? "未配置自定义快照仓库（自动快照仍由平台执行）" : "来自 ListSnapshotReposByInstanceId");
                } catch (Exception e) {
                    snap.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                    snap.setNote("读取失败：" + rootMessage(e));
                }
                rememberInsightAsset(instanceId + "|snapshotRepos", snap);
            }));
            awaitInsightFaces(id(), futures, sections);
        } finally {
            pool.shutdownNow();
            try {
                pool.awaitTermination(2L, TimeUnit.SECONDS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
        }
        logInsightTiming(instanceId, startedAt, faceMs);
        return out;
    }

    /** 单面任务统一收口：兜底 Throwable、记录面级耗时；正常路径的厂商异常仍由各面自己给出 note。 */
    static Future<?> submitInsightFace(ExecutorService pool, final Map<String, Long> faceMs,
                                       final String key, final CloudInsightSnapshot.Section section,
                                       final Runnable body) {
        return pool.submit(new Runnable() {
            @Override public void run() {
                long t0 = System.nanoTime();
                try {
                    body.run();
                } catch (Throwable t) {
                    section.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                    section.setNote("读取失败：" + rootMessage(t));
                } finally {
                    faceMs.put(key, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0));
                }
            }
        });
    }

    /** 等齐所有面：任务内部已逐面 try/catch，这里兜底超时/中断/Error；单面失败只影响该面。 */
    static void awaitInsightFaces(String providerId, List<Future<?>> futures,
                                  List<CloudInsightSnapshot.Section> sections) throws CloudProviderException {
        for (int i = 0; i < futures.size(); i++) {
            try {
                futures.get(i).get(CALL_TIMEOUT_SEC + 5L, TimeUnit.SECONDS);
            } catch (TimeoutException te) {
                futures.get(i).cancel(true);
                CloudInsightSnapshot.Section s = sections.get(i);
                s.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                s.setNote("读取超时（>" + (CALL_TIMEOUT_SEC + 5L) + "s）");
            } catch (InterruptedException ie) {
                for (Future<?> f : futures) f.cancel(true);
                Thread.currentThread().interrupt();
                throw new CloudProviderException(providerId, "扩展观测面读取被中断", ie);
            } catch (ExecutionException ee) {
                CloudInsightSnapshot.Section s = sections.get(i);
                if (s.getState() == CloudInsightSnapshot.State.UNSUPPORTED) {
                    s.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                    s.setNote("读取失败：" + rootMessage(ee.getCause() == null ? ee : ee.getCause()));
                }
            }
        }
    }

    /** 命中 10 分钟内的负结果时直接还原该面的 state/note（行仍为空，与厂商未开通语义一致）。 */
    boolean applyInsightNegative(String key, CloudInsightSnapshot.Section section) {
        InsightNegative hit = insightsNegative.get(key);
        if (hit == null) return false;
        if (System.currentTimeMillis() - hit.at >= INSIGHTS_NEGATIVE_TTL_MS) {
            insightsNegative.remove(key, hit);
            return false;
        }
        section.setState(hit.state);
        section.setNote(hit.note);
        return true;
    }

    void rememberInsightNegative(String key, CloudInsightSnapshot.Section section) {
        CloudInsightSnapshot.State state = section.getState();
        if (state == CloudInsightSnapshot.State.UNAVAILABLE || state == CloudInsightSnapshot.State.EMPTY) {
            insightsNegative.put(key, new InsightNegative(state, section.getNote(), System.currentTimeMillis()));
        }
    }

    /** 列表型资产面的 60s 复用（只缓存成功结果；行来自厂商原文，不加工）。 */
    boolean applyInsightAsset(String key, CloudInsightSnapshot.Section section) {
        InsightAsset hit = insightsAsset.get(key);
        if (hit == null) return false;
        if (System.currentTimeMillis() - hit.at >= INSIGHTS_ASSET_TTL_MS) {
            insightsAsset.remove(key, hit);
            return false;
        }
        section.setRows(hit.rows);
        section.setTotal(hit.total);
        section.setState(hit.state);
        section.setNote(hit.note);
        return true;
    }

    void rememberInsightAsset(String key, CloudInsightSnapshot.Section section) {
        CloudInsightSnapshot.State state = section.getState();
        if (state == CloudInsightSnapshot.State.DATA || state == CloudInsightSnapshot.State.EMPTY) {
            insightsAsset.put(key, new InsightAsset(state, section.getNote(), section.getTotal(),
                    new ArrayList<>(section.getRows()), System.currentTimeMillis()));
        }
    }

    /** 每轮整包一行 INFO：面级耗时是 P0 验收与后续回归的基线证据（用户触发，量级低）。 */
    private void logInsightTiming(String instanceId, long startedAt, Map<String, Long> faceMs) {
        StringBuilder sb = new StringBuilder();
        for (String key : INSIGHT_FACE_KEYS) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(key).append('=');
            Long ms = faceMs.get(key);
            sb.append(ms == null ? "-" : ms + "ms");
        }
        logger.info("云监控扩展观测 {} 整包 {}ms：{}", instanceId, System.currentTimeMillis() - startedAt, sb);
    }
    /**
     * 实例所在地域：老式域名（es-cn-x.elasticsearch.aliyuncs.com）不含地域段，域推断会落空；
     * 这里用各已配置地域逐个试一次「索引清单」这种轻量只读调用，第一个成功的即为所在地域。
     */
    private String regionOfInstance(String instanceId) {
        String known = regionMemory.get(instanceId);
        if (known != null && !known.isEmpty()) return known;
        try {
            DescribeInstanceResponse d = describeFromAnyRegion(instanceId);
            if (d != null && d.getBody() != null && d.getBody().getResult() != null) {
                String region = inferRegion(d.getBody().getResult().getDomain());
                if (region != null && !region.isEmpty()) return region;
            }
        } catch (Exception ignored) { }
        List<String> candidates = this.regions == null ? Collections.<String>emptyList() : this.regions;
        for (String region : candidates) {
            try {
                com.aliyun.sdk.service.elasticsearch20170613.models.DescribeElasticsearchHealthResponseBody probe =
                        client(region).describeElasticsearchHealth(com.aliyun.sdk.service.elasticsearch20170613.models
                                .DescribeElasticsearchHealthRequest.builder().instanceId(instanceId).build())
                                .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS).getBody();
                if (probe != null && probe.getResult() != null) { regionMemory.put(instanceId, region); return region; }
            } catch (Exception ignored) { }
        }
        return firstRegion();
    }
    /** XTotalCount 是 Integer，可能缺失；缺失或不合理时回落到 0。 */
    private static int totalOf(Object headers) {
        if (headers == null) return 0;
        try {
            Object v = headers.getClass().getMethod("getXTotalCount").invoke(headers);
            if (v instanceof Number) return Math.max(0, ((Number) v).intValue());
        } catch (Exception ignored) { }
        return 0;
    }
    private static String needSome(String instanceId) {
        return instanceId == null || instanceId.isEmpty() ? "实例 ID 为空；" : "";
    }
    /**
     * 国际站告警面：CMS 规则/资源告警/告警日志按 clusterId 过滤。接口返回结构是 RPC 扁平 JSON，
     * 这里只映射 UI 需要的字段，取不到的留空（不伪造「无告警」——读失败会显式记 warning）。
     */
    CloudAlarmSnapshot intlAlarms(String instanceId, int hours) throws CloudProviderException {
        int h = Math.max(1, Math.min(hours <= 0 ? 24 : hours, 24 * 7));
        CloudAlarmSnapshot out = new CloudAlarmSnapshot(id(), instanceId, h);
        out.setSource("cms-intl");
        String region = intlRegionOf(instanceId);
        try {
            Map<String, String> params = new LinkedHashMap<>();
            params.put("Action", "DescribeMetricRuleList");
            params.put("Version", "2019-01-01");
            params.put("Namespace", CMS_NAMESPACE);
            params.put("Page", "1");
            params.put("PageSize", "50");
            Map<String, Object> d = intlCms(region, params);
            Object alarms = d.get("Alarms");
            Object list = alarms instanceof Map ? ((Map<?, ?>) alarms).get("Alarm") : alarms;
            if (list instanceof List) {
                for (Object o : (List<?>) list) {
                    if (!(o instanceof Map)) continue;
                    Map<?, ?> r = (Map<?, ?>) o;
                    String dims = strOf(r.get("Dimensions"));
                    if (!dims.isEmpty() && !dims.contains(instanceId)) continue;
                    CloudAlarmRule rule = new CloudAlarmRule();
                    rule.setProvider(id());
                    rule.setId(strOf(r.get("RuleId")));
                    rule.setName(strOf(r.get("RuleName")));
                    rule.setMetric(strOf(r.get("MetricName")));
                    rule.setState(strOf(r.get("AlertState")));
                    String enable = strOf(r.get("EnableState"));
                    rule.setEnabled(enable.isEmpty() ? null : Boolean.valueOf("true".equalsIgnoreCase(enable)));
                    rule.setPeriod(parseInt(strOf(r.get("Period"))));
                    rule.setDimensions(dims);
                    rule.setScope(dims.trim().isEmpty() ? "namespace" : "instance");
                    rule.setSource("cms-rule-intl");
                    out.getRules().add(rule);
                }
            }
            if (out.getRules().isEmpty()) {
                out.getWarnings().add("国际站账号在 acs_elasticsearch 命名空间下没有匹配该集群的告警规则");
            }
        } catch (Exception e) {
            out.getWarnings().add("国际站告警规则读取失败：" + rootMessage(e));
        }
        return out;
    }

    @Override
    public CloudAlarmSnapshot alarms(String instanceId, int hours) throws CloudProviderException {
        if (isIntlInstance(instanceId)) {
            return intlAlarms(instanceId, hours);
        }
        int h = Math.max(1, Math.min(hours <= 0 ? 24 : hours, 24 * 7));
        CloudAlarmSnapshot out = new CloudAlarmSnapshot(id(), instanceId, h);
        out.setSource("cms");
        List<com.aliyun.sdk.service.cms20190101.models.DescribeMetricRuleListResponseBody.Alarm> rules;
        try {
            rules = alarmRules();
        } catch (Exception e) {
            throw new CloudProviderException(id(), "阿里云告警规则读取失败：" + rootMessage(e), e);
        }
        if (rules.isEmpty()) {
            out.getWarnings().add("当前账号在 acs_elasticsearch 命名空间下没有告警规则");
        }
        Map<String, String> labels = metricLabels();
        for (com.aliyun.sdk.service.cms20190101.models.DescribeMetricRuleListResponseBody.Alarm rule : rules) {
            String rawDims = rule.getDimensions();
            Map<String, String> parsedRuleDims = parseDimensions(rawDims);
            if (!parsedRuleDims.isEmpty()) {
                if (!containsInstance(parsedRuleDims, instanceId)) continue;
            } else if (rawDims != null && !rawDims.trim().isEmpty() && rawDims.indexOf(instanceId) < 0) {
                continue;
            }
            CloudAlarmRule mapped = mapRule(rule, labels);
            out.getRules().add(mapped);
            try {
                for (com.aliyun.sdk.service.cms20190101.models.DescribeAlertingMetricRuleResourcesResponseBody.ResourcesResource r
                        : alertingResources(rule.getRuleId())) {
                    Map<String, String> dims = parseDimensions(r.getDimensions());
                    if (!dims.isEmpty() && !containsInstance(dims, instanceId)) continue;
                    if (dims.isEmpty() && r.getResource() != null && r.getResource().indexOf(instanceId) < 0) continue;
                    CloudAlarmEvent ev = new CloudAlarmEvent();
                    ev.setId(rule.getRuleId() + "|" + r.getResource());
                    ev.setRuleId(rule.getRuleId());
                    ev.setRuleName(rule.getRuleName());
                    ev.setMetric(rule.getMetricName());
                    ev.setMetricLabel(labels.get(rule.getMetricName()));
                    ev.setLevel(resourceLevel(r.getLevel()));
                    ev.setState("ALARM");
                    ev.setActive(true);
                    ev.setValue(r.getMetricValues());
                    ev.setThreshold(r.getThreshold());
                    ev.setContent(r.getRuleName() + " 触发"
                            + (r.getStatistics() == null ? "" : "（" + CloudMetricFidelity.statLabel(
                            CloudMetricFidelity.normalizeStat(r.getStatistics())) + "）"));
                    ev.setStartMs(parseTime(r.getStartTime()));
                    ev.setLastMs(parseTime(r.getLastAlertTime()));
                    ev.setDimensions(dims);
                    ev.setSource("cms-rule");
                    out.getActive().add(ev);
                }
            } catch (Exception e) {
                out.getWarnings().add("规则「" + rule.getRuleName() + "」的资源告警状态读取失败：" + rootMessage(e));
            }
        }
        try {
            out.getHistory().addAll(alertLogs(instanceId, h, labels));
        } catch (Exception e) {
            out.getWarnings().add("告警历史读取失败：" + rootMessage(e));
        }
        sortEvents(out.getActive());
        sortEvents(out.getHistory());
        return out;
    }
    private List<com.aliyun.sdk.service.cms20190101.models.DescribeMetricRuleListResponseBody.Alarm> alarmRules()
            throws Exception {
        long now = System.currentTimeMillis();
        List<com.aliyun.sdk.service.cms20190101.models.DescribeMetricRuleListResponseBody.Alarm> cached = alarmRules;
        if (cached != null && now - alarmRulesAt < ALARM_RULES_TTL_MS) return cached;
        synchronized (this) {
            cached = alarmRules;
            if (cached != null && System.currentTimeMillis() - alarmRulesAt < ALARM_RULES_TTL_MS) return cached;
            com.aliyun.sdk.service.cms20190101.models.DescribeMetricRuleListResponse resp = cms()
                    .describeMetricRuleList(com.aliyun.sdk.service.cms20190101.models.DescribeMetricRuleListRequest.builder()
                            .namespace(CMS_NAMESPACE).page(1).pageSize(50).build())
                    .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS);
            com.aliyun.sdk.service.cms20190101.models.DescribeMetricRuleListResponseBody body = resp.getBody();
            if (body == null || !Boolean.TRUE.equals(body.getSuccess())) {
                throw new CloudProviderException(id(), "阿里云告警规则读取失败："
                        + (body == null ? "空响应" : body.getMessage()));
            }
            List<com.aliyun.sdk.service.cms20190101.models.DescribeMetricRuleListResponseBody.Alarm> out =
                    new ArrayList<>();
            if (body.getAlarms() != null && body.getAlarms().getAlarm() != null) {
                out.addAll(body.getAlarms().getAlarm());
            }
            alarmRules = out;
            alarmRulesAt = System.currentTimeMillis();
            return out;
        }
    }
    private List<com.aliyun.sdk.service.cms20190101.models.DescribeAlertingMetricRuleResourcesResponseBody.ResourcesResource>
    alertingResources(String ruleId) throws Exception {
        com.aliyun.sdk.service.cms20190101.models.DescribeAlertingMetricRuleResourcesResponse resp = cms()
                .describeAlertingMetricRuleResources(
                        com.aliyun.sdk.service.cms20190101.models.DescribeAlertingMetricRuleResourcesRequest.builder()
                                .ruleId(ruleId).page(1).pageSize(50).build())
                .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS);
        com.aliyun.sdk.service.cms20190101.models.DescribeAlertingMetricRuleResourcesResponseBody body = resp.getBody();
        if (body == null || !Boolean.TRUE.equals(body.getSuccess())) {
            throw new CloudProviderException(id(), "阿里云资源告警状态读取失败："
                    + (body == null ? "空响应" : body.getMessage()));
        }
        if (body.getResources() == null || body.getResources().getResource() == null) {
            return new ArrayList<>();
        }
        return body.getResources().getResource();
    }
    private List<CloudAlarmEvent> alertLogs(String instanceId, int hours, Map<String, String> labels) throws Exception {
        long now = System.currentTimeMillis();
        com.aliyun.sdk.service.cms20190101.models.DescribeAlertLogListResponse resp = cms()
                .describeAlertLogList(com.aliyun.sdk.service.cms20190101.models.DescribeAlertLogListRequest.builder()
                        .namespace(CMS_NAMESPACE).startTime(now - hours * 3600_000L).endTime(now)
                        .pageNumber(1).pageSize(50).build())
                .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS);
        com.aliyun.sdk.service.cms20190101.models.DescribeAlertLogListResponseBody body = resp.getBody();
        if (body == null || !Boolean.TRUE.equals(body.getSuccess())) {
            throw new CloudProviderException(id(), "阿里云告警历史读取失败："
                    + (body == null ? "空响应" : body.getMessage()));
        }
        List<CloudAlarmEvent> out = new ArrayList<>();
        if (body.getAlertLogList() == null) return out;
        for (com.aliyun.sdk.service.cms20190101.models.DescribeAlertLogListResponseBody.AlertLogList log
                : body.getAlertLogList()) {
            Map<String, String> dims = new LinkedHashMap<>();
            if (log.getDimensions() != null) {
                for (com.aliyun.sdk.service.cms20190101.models.DescribeAlertLogListResponseBody.Dimensions d
                        : log.getDimensions()) {
                    if (d.getKey() != null && d.getValue() != null) dims.put(d.getKey(), d.getValue());
                }
            }
            boolean matches = instanceId.equals(log.getInstanceId())
                    || containsInstance(dims, instanceId);
            if (!matches) continue;
            CloudAlarmEvent ev = new CloudAlarmEvent();
            ev.setId(log.getLogId());
            ev.setRuleId(log.getRuleId());
            ev.setRuleName(log.getRuleName());
            ev.setMetric(log.getMetricName());
            ev.setMetricLabel(labels.get(log.getMetricName()));
            ev.setLevel(log.getLevel());
            ev.setState(log.getLevelChange());
            ev.setActive(false);
            ev.setContent(log.getMessage());
            ev.setStartMs(parseTime(log.getAlertTime()));
            ev.setLastMs(ev.getStartMs());
            ev.setDimensions(dims);
            ev.setSource("cms-alert-log");
            out.add(ev);
        }
        return out;
    }
    private Map<String, String> metricLabels() {
        Map<String, String> out = new LinkedHashMap<>();
        try {
            for (CloudMetricDef d : metricCatalog()) out.put(d.getName(), d.getLabel());
        } catch (Exception ignored) { }
        return out;
    }
    private CloudAlarmRule mapRule(
            com.aliyun.sdk.service.cms20190101.models.DescribeMetricRuleListResponseBody.Alarm a,
            Map<String, String> labels) {
        CloudAlarmRule cr = new CloudAlarmRule();
        cr.setProvider(id());
        cr.setId(a.getRuleId());
        cr.setName(a.getRuleName());
        cr.setMetric(a.getMetricName());
        cr.setMetricLabel(labels.get(a.getMetricName()));
        cr.setState(a.getAlertState());
        cr.setEnabled(a.getEnableState());
        cr.setPeriod(parseInt(a.getPeriod()));
        cr.setDimensions(a.getDimensions());
        cr.setScope(a.getDimensions() == null || a.getDimensions().trim().isEmpty() ? "namespace" : "instance");
        cr.setSource("cms-rule");
        if (a.getEscalations() != null) {
            com.aliyun.sdk.service.cms20190101.models.DescribeMetricRuleListResponseBody.Critical c =
                    a.getEscalations().getCritical();
            com.aliyun.sdk.service.cms20190101.models.DescribeMetricRuleListResponseBody.Warn w =
                    a.getEscalations().getWarn();
            com.aliyun.sdk.service.cms20190101.models.DescribeMetricRuleListResponseBody.Info i =
                    a.getEscalations().getInfo();
            boolean hasCritical = addLevel(cr, "critical", c == null ? null : c.getStatistics(),
                    c == null ? null : c.getComparisonOperator(), c == null ? null : c.getThreshold(),
                    c == null ? null : c.getTimes());
            boolean hasWarn = addLevel(cr, "warn", w == null ? null : w.getStatistics(),
                    w == null ? null : w.getComparisonOperator(), w == null ? null : w.getThreshold(),
                    w == null ? null : w.getTimes());
            boolean hasInfo = addLevel(cr, "info", i == null ? null : i.getStatistics(),
                    i == null ? null : i.getComparisonOperator(), i == null ? null : i.getThreshold(),
                    i == null ? null : i.getTimes());
            if (hasCritical) cr.setLevel("critical");
            else if (hasWarn) cr.setLevel("warn");
            else if (hasInfo) cr.setLevel("info");
        }
        return cr;
    }
    private static boolean addLevel(CloudAlarmRule cr, String level, String statistics, String operator,
                                    String threshold, Integer times) {
        if (threshold == null && statistics == null && operator == null) return false;
        String text = CloudMetricFidelity.statLabel(CloudMetricFidelity.normalizeStat(statistics))
                + " " + operatorText(operator) + " " + safe(threshold)
                + (times != null && times > 0 ? "（连续 " + times + " 次）" : "");
        cr.getThresholds().put(level, text);
        if (cr.getStatistic() == null) {
            cr.setStatistic(statistics);
            cr.setOperator(operator);
            cr.setThreshold(threshold);
            cr.setTimes(times);
        }
        return true;
    }
    private static String operatorText(String op) {
        if (op == null) return "";
        if (op.contains("GreaterThanOrEqualTo")) return "≥";
        if (op.contains("GreaterThan")) return ">";
        if (op.contains("LessThanOrEqualTo")) return "≤";
        if (op.contains("LessThan")) return "<";
        if (op.contains("EqualTo")) return "=";
        if (op.contains("NotEqualTo")) return "≠";
        return op;
    }
    private static String resourceLevel(Integer level) {
        if (level == null) return null;
        if (level == 1) return "critical";
        if (level == 2) return "warn";
        if (level == 3) return "info";
        return "level-" + level;
    }
    private static Integer parseInt(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
    private static Map<String, String> parseDimensions(String raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null || raw.trim().isEmpty()) return out;
        try {
            Object parsed = MAPPER.readValue(raw, Object.class);
            if (parsed instanceof Map) {
                for (Map.Entry<?, ?> e : ((Map<?, ?>) parsed).entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        out.put(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
                    }
                }
            } else if (parsed instanceof List) {
                for (Object item : (List<?>) parsed) {
                    if (!(item instanceof Map)) continue;
                    for (Map.Entry<?, ?> e : ((Map<?, ?>) item).entrySet()) {
                        if (e.getKey() != null && e.getValue() != null) {
                            out.put(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
                        }
                    }
                }
            }
        } catch (Exception ignored) { }
        return out;
    }
    private static boolean containsInstance(Map<String, String> dims, String instanceId) {
        if (dims == null || instanceId == null) return false;
        for (String v : dims.values()) {
            if (v != null && (v.equals(instanceId) || v.contains(instanceId))) return true;
        }
        return false;
    }
    private static Long parseTime(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        String s = raw.trim();
        try {
            return java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli();
        } catch (Exception ignored) { }
        try {
            String iso = s.replace(' ', 'T');
            return java.time.LocalDateTime.parse(iso)
                    .atZone(java.time.ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli();
        } catch (Exception ignored) { }
        try {
            long v = Long.parseLong(s);
            return v < 1_000_000_000_000L ? v * 1000L : v;
        } catch (Exception ignored) { }
        return null;
    }
    private static void sortEvents(List<CloudAlarmEvent> events) {
        Collections.sort(events, new java.util.Comparator<CloudAlarmEvent>() {
            @Override public int compare(CloudAlarmEvent a, CloudAlarmEvent b) {
                long at = a.getLastMs() != null ? a.getLastMs() : (a.getStartMs() == null ? 0 : a.getStartMs());
                long bt = b.getLastMs() != null ? b.getLastMs() : (b.getStartMs() == null ? 0 : b.getStartMs());
                return Long.compare(bt, at);
            }
        });
    }
    @Override
    public void close() {
        for (AsyncClient c : clients.values()) {
            try { c.close(); } catch (Exception ignored) { }
        }
        clients.clear();
        if (cmsClient != null) {
            try { cmsClient.close(); } catch (Exception ignored) { }
        }
        regionPool.shutdownNow();
    }
    private static String inferRegion(String endpoint) {
        if (endpoint == null) return null;
        /* es-cn-xxx.elasticsearch.cn-shanghai.aliyuncs.com 或 es-cn-xxx.elasticsearch.aliyuncs.com */
        String[] parts = endpoint.split("\\.");
        for (int i = 0; i < parts.length; i++) {
            if ("elasticsearch".equals(parts[i]) && i + 1 < parts.length
                    && parts[i + 1].matches("[a-z]{2}-[a-z0-9-]+")) {
                return parts[i + 1];
            }
        }
        return null;
    }
    private static String statusText(String status) {
        if (status == null) return "未知";
        String s = status.toLowerCase();
        if ("active".equals(s)) return "运行中";
        if ("activating".equals(s)) return "激活中";
        if ("inactive".equals(s)) return "不可用";
        if ("invalid".equals(s)) return "已失效";
        return status;
    }
    private static String urlOrNull(String host) {
        if (host == null || host.trim().isEmpty()) return null;
        String h = host.trim();
        if (h.startsWith("http://") || h.startsWith("https://")) return h;
        return h;
    }
    private static Double parsePct(String v) {
        if (v == null) return null;
        String s = v.trim().replace("%", "");
        Double d = parseDouble(s);
        return d;
    }
    private static Double parseDouble(String v) {
        if (v == null || v.trim().isEmpty()) return null;
        try { return Double.valueOf(v.trim()); } catch (NumberFormatException e) { return null; }
    }
    private static Double avg(List<CloudNode> nodes, String field) {
        double sum = 0; int n = 0;
        for (CloudNode node : nodes) {
            Double v = "cpu".equals(field) ? node.getCpuPct()
                    : "disk".equals(field) ? node.getDiskPct() : node.getHeapPct();
            if (v != null) { sum += v; n++; }
        }
        return n == 0 ? null : Math.round(sum / n * 10.0) / 10.0;
    }
    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.trim().isEmpty()) return v;
        return null;
    }
    private static String safe(String s) { return s == null ? "" : s; }
    private static String join(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (sb.length() > 0) sb.append("；");
            sb.append(p);
        }
        return sb.length() > 300 ? sb.substring(0, 300) : sb.toString();
    }
    private static String append(String current, String extra) {
        return current == null ? extra : current + "；" + extra;
    }
    private static String rootMessage(Throwable t) {
        Throwable cur = t;
        while (cur.getCause() != null && cur.getCause() != cur) cur = cur.getCause();
        String m = cur.getMessage();
        if (m == null || m.trim().isEmpty()) m = cur.getClass().getSimpleName();
        m = m.replace('\n', ' ').replace('\r', ' ').trim();
        return m.length() > 240 ? m.substring(0, 240) + "…" : m;
    }
}

