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

import com.tencentcloudapi.common.Credential;
import com.tencentcloudapi.common.exception.TencentCloudSDKException;
import com.tencentcloudapi.common.profile.ClientProfile;
import com.tencentcloudapi.common.profile.HttpProfile;
import com.tencentcloudapi.es.v20180416.EsClient;
import com.tencentcloudapi.es.v20180416.models.ClusterView;
import com.tencentcloudapi.es.v20180416.models.DescribeInstancesRequest;
import com.tencentcloudapi.es.v20180416.models.DescribeInstancesResponse;
import com.tencentcloudapi.es.v20180416.models.DescribeViewsRequest;
import com.tencentcloudapi.es.v20180416.models.DescribeViewsResponse;
import com.tencentcloudapi.es.v20180416.models.InstanceInfo;
import com.tencentcloudapi.es.v20180416.models.NodeView;
import com.tencentcloudapi.monitor.v20180724.MonitorClient;
import com.tencentcloudapi.monitor.v20180724.models.AlarmHistory;
import com.tencentcloudapi.monitor.v20180724.models.AlarmPolicy;
import com.tencentcloudapi.monitor.v20180724.models.AlarmPolicyRule;
import com.tencentcloudapi.monitor.v20180724.models.DataPoint;
import com.tencentcloudapi.monitor.v20180724.models.DescribeAlarmHistoriesRequest;
import com.tencentcloudapi.monitor.v20180724.models.DescribeAlarmHistoriesResponse;
import com.tencentcloudapi.monitor.v20180724.models.DescribeAlarmPoliciesRequest;
import com.tencentcloudapi.monitor.v20180724.models.DescribeAlarmPoliciesResponse;
import com.tencentcloudapi.monitor.v20180724.models.DescribeBaseMetricsRequest;
import com.tencentcloudapi.monitor.v20180724.models.DescribeBaseMetricsResponse;
import com.tencentcloudapi.monitor.v20180724.models.DescribeBasicAlarmListAlarms;
import com.tencentcloudapi.monitor.v20180724.models.DescribeBasicAlarmListRequest;
import com.tencentcloudapi.monitor.v20180724.models.DescribeBasicAlarmListResponse;
import com.tencentcloudapi.monitor.v20180724.models.Dimension;
import com.tencentcloudapi.monitor.v20180724.models.DimensionsDesc;
import com.tencentcloudapi.monitor.v20180724.models.GetMonitorDataRequest;
import com.tencentcloudapi.monitor.v20180724.models.GetMonitorDataResponse;
import com.tencentcloudapi.monitor.v20180724.models.Instance;
import com.tencentcloudapi.monitor.v20180724.models.MetricSet;
import com.tencentcloudapi.monitor.v20180724.models.MonitorTypeNamespace;
import com.tencentcloudapi.monitor.v20180724.models.PeriodsSt;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 腾讯云 Elasticsearch 资产适配（官方 SDK {@code tencentcloud-sdk-java-es}）。
 *
 * <p>只读：DescribeInstances / DescribeViews。DescribeViews 提供集群与节点快照，
 * 用于与本地连接观测交叉核对；大屏时序仍由连接采集器负责。</p>
 */
public class TencentEsCloudProvider implements CloudEsProvider {

    private final ESQueryStudioCloudProperties.Tencent cfg;
    private final List<String> regions;
    private final String secretId;
    private final String secretKey;
    private final Map<String, EsClient> clients = new ConcurrentHashMap<>();
    private final ExecutorService regionPool;
    private final Map<String, MonitorClient> monitorClients = new ConcurrentHashMap<>();
    private final Map<String, String> regionCache = new ConcurrentHashMap<>();
    private volatile List<CloudMetricDef> metricCatalog;
    private volatile long metricCatalogAt;
    private static final long CATALOG_TTL_MS = 10L * 60_000L;
    private static final String MONITOR_NAMESPACE = "qce/ces";
    /** 告警策略命名空间与指标命名空间不同：腾讯云 ES 告警在 CES 下。 */
    private static final String ALARM_NAMESPACE = "CES";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public TencentEsCloudProvider(ESQueryStudioCloudProperties properties) {
        this.cfg = properties.getTencent();
        this.regions = properties.resolvedTencentRegions();
        this.secretId = properties.resolvedTencentSecretId();
        this.secretKey = properties.resolvedTencentSecretKey();
        this.regionPool = Executors.newFixedThreadPool(4, new ThreadFactory() {
            @Override public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "esq-cloud-tencent");
                t.setDaemon(true);
                return t;
            }
        });
    }

    @Override public String id() { return "tencent"; }
    @Override public String label() { return "腾讯云 Elasticsearch"; }
    @Override public boolean enabled() { return cfg.isEnabled(); }

    @Override public boolean configured() {
        return secretId != null && secretKey != null;
    }

    @Override public String configHint() {
        if (!cfg.isEnabled()) return "腾讯云接入已在配置中关闭（esquerystudio.cloud.tencent.enabled=false）";
        if (secretId == null || secretKey == null) {
            return "未配置腾讯云 SecretId/SecretKey：设置环境变量 TENCENTCLOUD_SECRET_ID / TENCENTCLOUD_SECRET_KEY，"
                    + "或 esquerystudio.cloud.tencent.secret-id / secret-key";
        }
        return null;
    }

    @Override public List<String> regions() { return regions; }

    private static final long CALL_TIMEOUT_SEC = 25L;

    @Override
    public ListResult listInstances() throws CloudProviderException {
        List<String> regions = this.regions;
        if (regions == null || regions.isEmpty()) {
            throw new CloudProviderException(id(), "未配置腾讯云地域（esquerystudio.cloud.tencent.regions / TENCENT_ES_REGIONS）");
        }
        List<Future<RegionResult>> futures = new ArrayList<>();
        for (final String region : regions) {
            futures.add(regionPool.submit(new Callable<RegionResult>() {
                @Override public RegionResult call() {
                    try {
                        return new RegionResult(region, fetchRegion(region), null);
                    } catch (Throwable t) {
                        return new RegionResult(region, new ArrayList<CloudInstance>(), rootMessage(t));
                    }
                }
            }));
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
                throw new CloudProviderException(id(), "腾讯云实例查询被中断", ie);
            } catch (ExecutionException ee) {
                failed++;
                warnings.add(rootMessage(ee.getCause() == null ? ee : ee.getCause()));
            }
        }
        if (failed > 0 && all.isEmpty()) {
            throw new CloudProviderException(id(), "腾讯云实例查询失败：" + join(warnings));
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

    private List<CloudInstance> fetchRegion(String region) throws TencentCloudSDKException {
        EsClient client = client(region);
        List<CloudInstance> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        long offset = 0L;
        while (offset < 10_000L) {
            DescribeInstancesRequest req = new DescribeInstancesRequest();
            req.setOffset(offset);
            req.setLimit(100L);
            DescribeInstancesResponse resp = client.DescribeInstances(req);
            InstanceInfo[] list = resp == null ? null : resp.getInstanceList();
            if (list == null || list.length == 0) break;
            int before = out.size();
            for (InstanceInfo info : list) {
                if (seen.add(info.getInstanceId())) {
                    rememberFacts(info);
                    out.add(fromInfo(info, region));
                }
            }
            Long total = resp.getTotalCount();
            if (list.length < 100 || out.size() == before
                    || (total != null && offset + list.length >= total)) break;
            offset += list.length;
        }
        return out;
    }

    private CloudInstance fromInfo(InstanceInfo info, String region) {
        CloudInstance ci = new CloudInstance();
        ci.setProvider(id());
        ci.setInstanceId(info.getInstanceId());
        ci.setName(firstNonBlank(info.getInstanceName(), info.getInstanceId()));
        Long status = info.getStatus();
        ci.setStatus(status == null ? null : String.valueOf(status));
        ci.setStatusText(statusText(status));
        ci.setVersion(info.getEsVersion());
        ci.setRegion(firstNonBlank(info.getRegion(), region));
        ci.setEndpoint(firstNonBlank(info.getEsDomain(), info.getEsVip()));
        ci.setVip(info.getEsVip());
        ci.setKibanaUrl(firstNonBlank(info.getKibanaUrl()));
        ci.setNodeCount(info.getNodeNum() == null ? null : info.getNodeNum().intValue());
        ci.setCreatedAt(info.getCreateTime());
        ci.setPaymentType(info.getChargeType());
        ci.setAppId(info.getAppId() == null ? null : String.valueOf(info.getAppId()));
        ci.setCapabilities(hotWarmFacts(info));
        return ci;
    }

    @Override
    public CloudInstanceDetail detail(String instanceId) throws CloudProviderException {
        CloudInstanceDetail out = new CloudInstanceDetail();
        CloudInstance ci = null;
        String region = null;
        String message = null;
        List<String> regions = this.regions;
        if (regions == null) regions = Collections.emptyList();
        for (String r : regions) {
            try {
                DescribeInstancesRequest req = new DescribeInstancesRequest();
                req.setInstanceIds(new String[]{instanceId});
                req.setOffset(0L);
                req.setLimit(1L);
                DescribeInstancesResponse resp = client(r).DescribeInstances(req);
                if (resp != null && resp.getInstanceList() != null && resp.getInstanceList().length > 0) {
                    ci = fromInfo(resp.getInstanceList()[0], r);
                    region = r;
                    regionCache.put(instanceId, r);
                    rememberFacts(resp.getInstanceList()[0]);
                    break;
                }
            } catch (TencentCloudSDKException e) {
                message = "实例查询失败（" + r + "）：" + e.getMessage();
            }
        }
        if (ci == null) {
            throw new CloudProviderException(id(), message == null ? "腾讯云实例不存在：" + instanceId : message);
        }
        out.setInstance(ci);
        Map<String, Boolean> caps = new LinkedHashMap<>();
        caps.put("nodes", Boolean.TRUE);
        caps.put("providerHealth", Boolean.TRUE);
        out.setCapabilities(caps);

        try {
            DescribeViewsRequest req = new DescribeViewsRequest();
            req.setInstanceId(instanceId);
            DescribeViewsResponse views = client(region).DescribeViews(req);
            ClusterView cv = views == null ? null : views.getClusterView();
            if (cv != null) {
                out.setHealth(healthText(cv.getHealth()));
                out.setCpuPct(pct(cv.getAvgCpuUsage()));
                out.setMemPct(pct(cv.getAvgMemUsage()));
                out.setDiskPct(pct(cv.getAvgDiskUsage()));
            }
            NodeView[] nodes = views == null ? null : views.getNodesView();
            List<CloudNode> mapped = new ArrayList<>();
            if (nodes != null) {
                for (NodeView n : nodes) {
                    CloudNode cn = new CloudNode();
                    cn.setName(firstNonBlank(n.getNodeId(), n.getNodeIp()));
                    cn.setIp(n.getNodeIp());
                    cn.setRole(n.getNodeRole());
                    cn.setZone(n.getZone());
                    cn.setCpuPct(pct(n.getCpuUsage()));
                    cn.setMemPct(pct(n.getMemUsage()));
                    cn.setHeapPct(pct(n.getJvmMemUsage()));
                    cn.setDiskPct(pct(n.getDiskUsage()));
                    cn.setShards(n.getShardNum() == null ? null : n.getShardNum().intValue());
                    mapped.add(cn);
                }
            }
            out.setNodes(mapped);
        } catch (Exception e) {
            message = append(message, "集群视图获取失败：" + rootMessage(e));
        }
        out.setMessage(message);
        return out;
    }

    private EsClient client(String region) {
        EsClient c = clients.get(region);
        if (c != null) return c;
        synchronized (clients) {
            c = clients.get(region);
            if (c != null) return c;
            HttpProfile http = new HttpProfile();
            http.setConnTimeout(8);
            http.setReadTimeout(20);
            ClientProfile profile = new ClientProfile();
            profile.setHttpProfile(http);
            c = new EsClient(new Credential(secretId, secretKey), region, profile);
            clients.put(region, c);
            return c;
        }
    }

    @Override
    public List<CloudMetricDef> metricCatalog() throws CloudProviderException {
        long now = System.currentTimeMillis();
        List<CloudMetricDef> cached = metricCatalog;
        if (cached != null && now - metricCatalogAt < CATALOG_TTL_MS) return cached;
        synchronized (this) {
            cached = metricCatalog;
            if (cached != null && System.currentTimeMillis() - metricCatalogAt < CATALOG_TTL_MS) return cached;
            try {
                MonitorClient client = monitor(firstRegion());
                DescribeBaseMetricsRequest req = new DescribeBaseMetricsRequest();
                req.setNamespace(MONITOR_NAMESPACE);
                DescribeBaseMetricsResponse resp = client.DescribeBaseMetrics(req);
                MetricSet[] sets = resp == null ? null : resp.getMetricSet();
                List<CloudMetricDef> out = new ArrayList<>();
                if (sets != null) {
                    for (MetricSet ms : sets) {
                        CloudMetricDef def = new CloudMetricDef();
                        def.setProvider(id());
                        def.setName(ms.getMetricName());
                        def.setLabel(firstNonBlank(ms.getMetricCName(), ms.getMetricName()));
                        def.setUnit(ms.getUnit());
                        List<String> dims = new ArrayList<>();
                        List<List<String>> dimGroups = new ArrayList<>();
                        if (ms.getDimensions() != null) {
                            for (DimensionsDesc d : ms.getDimensions()) {
                                if (d.getDimensions() == null) continue;
                                List<String> group = new ArrayList<>();
                                for (String dn : d.getDimensions()) {
                                    if (dn == null || dn.trim().isEmpty()) continue;
                                    if (!dims.contains(dn)) dims.add(dn);
                                    if (!group.contains(dn)) group.add(dn);
                                }
                                if (!group.isEmpty()) dimGroups.add(group);
                            }
                        }
                        def.setDimensions(dims);
                        def.setDimensionGroups(dimGroups);
                        List<CloudMetricPeriod> periodOptions = new ArrayList<>();
                        java.util.LinkedHashSet<String> statUnion = new java.util.LinkedHashSet<>();
                        if (ms.getPeriods() != null) {
                            for (PeriodsSt ps : ms.getPeriods()) {
                                int p = parsePeriod(ps.getPeriod());
                                if (p <= 0) continue;
                                List<String> stats = CloudMetricFidelity.normalizeStats(
                                        ps.getStatType() == null ? null : java.util.Arrays.asList(ps.getStatType()));
                                periodOptions.add(new CloudMetricPeriod(p, stats));
                                statUnion.addAll(stats);
                            }
                        } else if (ms.getPeriod() != null) {
                            for (Long p : ms.getPeriod()) {
                                if (p != null && p > 0) {
                                    periodOptions.add(new CloudMetricPeriod(p.intValue(), new ArrayList<String>()));
                                }
                            }
                        }
                        def.setPeriodOptions(periodOptions);
                        def.setStats(CloudMetricFidelity.normalizeStats(statUnion));
                        def.setPeriods(joinPeriods(ms.getPeriod()));
                        def.setInstanceScoped(containsIgnoreCase(dims, "uInstanceId"));
                        def.setKind(kindOf(def.getName(), dims));
                        out.add(def);
                    }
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
            } catch (Exception e) {
                throw new CloudProviderException(id(), "腾讯云监控指标目录读取失败：" + rootMessage(e), e);
            }
        }
    }

    @Override
    public CloudMetricResult queryMetric(String instanceId, String metric, long fromMs, long toMs,
                                         int periodSeconds, String stat, Map<String, String> dims)
            throws CloudProviderException {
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
            throw new CloudProviderException(id(), "指标不在腾讯云 ES 监控目录：" + metricName);
        }
        int period = CloudMetricFidelity.choosePeriod(def, requestedPeriod, to - from);
        List<String> supported = CloudMetricFidelity.statsForPeriod(def, period);
        if (supported.isEmpty()) supported = CloudMetricFidelity.normalizeStats(def.getStats());
        if (supported.isEmpty()) supported = Collections.singletonList("avg");
        String effective = CloudMetricFidelity.chooseStat(supported, requestedStat);
        String caliberNote = null;
        if (period != requestedPeriod) {
            caliberNote = CloudMetricFidelity.appendNote(caliberNote,
                    "该指标支持 " + CloudMetricFidelity.periodsText(CloudMetricFidelity.supportedPeriods(def))
                            + "s 采样，已按 " + period + "s 查询");
        }
        if (!effective.equals(requestedStat)) {
            caliberNote = CloudMetricFidelity.appendNote(caliberNote,
                    "该指标支持" + statsText(supported) + "，已按" + CloudMetricFidelity.statLabel(effective) + "展示");
        }
        String region = resolveRegion(instanceId);
        Map<String, String> provided = new LinkedHashMap<>();
        if (dims != null) {
            for (Map.Entry<String, String> e : dims.entrySet()) {
                if (e.getKey() == null || e.getKey().trim().isEmpty() || e.getValue() == null) continue;
                if ("uInstanceId".equalsIgnoreCase(e.getKey())) continue;
                provided.put(e.getKey(), e.getValue());
            }
        }
        boolean instanceDim = containsIgnoreCase(def.getDimensions(), "uInstanceId");
        List<Dimension> dimensionList = new ArrayList<>();
        if (instanceDim) dimensionList.add(dimension("uInstanceId", instanceId));
        /* 实例事实自动补维度：厂商控制台能直接出图，是因为它本来就知道 appid/vip；
           我们只认识 uInstanceId 时，任何带 appid+... 组的指标都会「需补充维度」而消失。
           显式传参优先，其次用实例清单里的同名事实，维度名大小写按厂商声明原样回填。 */
        Map<String, String> facts = factsOf(instanceId);
        List<String> autoFilled = new ArrayList<>();
        for (String declared : def.getDimensions()) {
            if (declared == null || declared.trim().isEmpty()) continue;
            if (containsIgnoreCase(provided.keySet(), declared)) continue;
            String key = declared.trim().toLowerCase();
            if ("uinstanceid".equals(key) || "clusterid".equals(key)) continue;
            String value = facts.get(key);
            if (value == null && "uinstanceid".equals(key)) value = instanceId;
            if (value == null || value.isEmpty()) continue;
            provided.put(declared, value);
            autoFilled.add(declared);
        }
        for (Map.Entry<String, String> e : provided.entrySet()) {
            dimensionList.add(dimension(e.getKey(), e.getValue()));
        }
        if (!autoFilled.isEmpty()) {
            caliberNote = CloudMetricFidelity.appendNote(caliberNote,
                    "已按实例信息自动补维度：" + joinStrings(autoFilled, "、"));
        }
        /* 逐索引指标：没有 index_name 就必然空图（CES 不会默认聚合到某个索引）。
           提前给出可操作提示，别让用户对着「无数据」猜。 */
        if (containsIgnoreCase(def.getDimensions(), "index_name")
                && !containsIgnoreCase(provided.keySet(), "index_name")) {
            CloudMetricResult needIndex = baseResult(instanceId, metricName, def, from, to, period, effective);
            needIndex.setRequestedPeriod(requestedPeriod);
            needIndex.setRequestedStat(requestedStat);
            needIndex.setAvailableStats(supported);
            needIndex.setMessage("该指标按索引采集：请在维度编辑器选择 index_name（可搜索候选）后查询");
            return needIndex;
        }
        CloudMetricResult out = baseResult(instanceId, metricName, def, from, to, period, effective);
        out.setRequestedPeriod(requestedPeriod);
        out.setRequestedStat(requestedStat);
        out.setAvailableStats(supported);
        if (dimensionList.isEmpty()) {
            out.setCaliberNote("该指标不按实例维度采集");
            out.setMessage("该指标需要维度：" + dimensionGroupsText(def) + "；请在维度编辑器补充后再查询");
            return out;
        }
        if (!instanceDim && !coversAnyGroup(def, provided.keySet())
                /* index_name 已给时 datastream_name 是可选维度（实测不带也能出数），
                   不再提示「填写可能不完整」误导用户。 */
                && !containsIgnoreCase(provided.keySet(), "index_name")) {
            caliberNote = CloudMetricFidelity.appendNote(caliberNote,
                    "该指标声明维度组合 " + dimensionGroupsText(def) + "；当前填写可能不完整");
        }
        try {
            GetMonitorDataRequest req = new GetMonitorDataRequest();
            req.setNamespace(MONITOR_NAMESPACE);
            req.setMetricName(metricName);
            Instance inst = new Instance();
            inst.setDimensions(dimensionList.toArray(new Dimension[0]));
            req.setInstances(new Instance[]{inst});
            req.setPeriod((long) period);
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");
            ZoneId zone = ZoneId.of("Asia/Shanghai");
            req.setStartTime(java.time.Instant.ofEpochMilli(from).atZone(zone).format(fmt));
            req.setEndTime(java.time.Instant.ofEpochMilli(to).atZone(zone).format(fmt));
            GetMonitorDataResponse resp = monitor(region).GetMonitorData(req);
            DataPoint[] points = resp == null ? null : resp.getDataPoints();
            if (points == null || points.length == 0) {
                out.setMessage("该时间窗无数据（指标可能存在额外维度要求或采集延迟）");
                out.setCaliberNote(caliberNote);
                return out;
            }
            List<CloudMetricResult.Series> seriesList = new ArrayList<>();
            boolean trimmed = false;
            for (DataPoint dp : points) {
                CloudMetricResult.Series series = new CloudMetricResult.Series();
                Map<String, String> tags = new LinkedHashMap<>();
                if (dp.getDimensions() != null) {
                    for (Dimension d : dp.getDimensions()) {
                        if (d.getName() == null || d.getValue() == null) continue;
                        if ("uInstanceId".equalsIgnoreCase(d.getName())) continue;
                        tags.put(d.getName(), d.getValue());
                    }
                }
                series.setTags(tags);
                Long[] ts = dp.getTimestamps();
                Float[] values = statValues(dp, effective);
                if (ts != null && values != null) {
                    int n = Math.min(ts.length, values.length);
                    for (int i = 0; i < n; i++) {
                        if (ts[i] == null || values[i] == null) continue;
                        series.getPoints().add(new CloudMetricResult.Point(toEpochMs(ts[i]), values[i].doubleValue()));
                    }
                }
                if (!series.getPoints().isEmpty()) {
                    Collections.sort(series.getPoints(), new java.util.Comparator<CloudMetricResult.Point>() {
                        @Override public int compare(CloudMetricResult.Point a, CloudMetricResult.Point b) {
                            return Long.compare(a.getTs(), b.getTs());
                        }
                    });
                    if (series.getPoints().size() > CloudMetricFidelity.MAX_POINTS) {
                        series.setPoints(new ArrayList<>(series.getPoints()
                                .subList(series.getPoints().size() - CloudMetricFidelity.MAX_POINTS, series.getPoints().size())));
                        trimmed = true;
                    }
                    series.setLast(series.getPoints().get(series.getPoints().size() - 1).getValue());
                    seriesList.add(series);
                }
            }
            if (trimmed) {
                caliberNote = CloudMetricFidelity.appendNote(caliberNote,
                        "时间窗超过 " + CloudMetricFidelity.MAX_POINTS + " 点，仅展示最近 " + CloudMetricFidelity.MAX_POINTS + " 点");
            }
            out.setSeries(seriesList);
            out.setCaliberNote(caliberNote);
            CloudMetricDimensions.apply(out, dims);
            if (out.getSeries() == null || out.getSeries().isEmpty()) {
                if (out.getMessage() == null) out.setMessage("该时间窗无数据（指标可能存在额外维度要求或采集延迟）");
            }
            return out;
        } catch (Exception e) {
            throw new CloudProviderException(id(), "腾讯云监控查询失败：" + rootMessage(e), e);
        }
    }

    /** 腾讯云按周期声明统计类型；请求的统计口径必须落在周期支持范围内。 */
    static Float[] statValues(DataPoint dp, String stat) {
        if ("avg".equals(stat) && hasData(dp.getAvgValues())) return dp.getAvgValues();
        if ("max".equals(stat) && hasData(dp.getMaxValues())) return dp.getMaxValues();
        if ("min".equals(stat) && hasData(dp.getMinValues())) return dp.getMinValues();
        if (hasData(dp.getValues())) return dp.getValues();
        if (hasData(dp.getAvgValues())) return dp.getAvgValues();
        if (hasData(dp.getMaxValues())) return dp.getMaxValues();
        if (hasData(dp.getMinValues())) return dp.getMinValues();
        return dp.getValues();
    }

    private static boolean hasData(Float[] values) {
        return values != null && values.length > 0;
    }

    private static String statsText(List<String> stats) {
        StringBuilder sb = new StringBuilder();
        for (String s : stats) {
            if (sb.length() > 0) sb.append('/');
            sb.append(CloudMetricFidelity.statLabel(s));
        }
        return sb.toString();
    }

    static String dimensionGroupsText(CloudMetricDef def) {
        StringBuilder sb = new StringBuilder();
        if (def.getDimensionGroups() != null) {
            for (List<String> group : def.getDimensionGroups()) {
                if (group == null || group.isEmpty()) continue;
                if (sb.length() > 0) sb.append(" / ");
                for (int i = 0; i < group.size(); i++) {
                    if (i > 0) sb.append('+');
                    sb.append(group.get(i));
                }
            }
        }
        if (sb.length() == 0) return join(def.getDimensions());
        return sb.toString();
    }

    static boolean coversAnyGroup(CloudMetricDef def, java.util.Set<String> provided) {
        if (def.getDimensionGroups() == null || def.getDimensionGroups().isEmpty()) return true;
        for (List<String> group : def.getDimensionGroups()) {
            if (group == null || group.isEmpty()) continue;
            boolean all = true;
            for (String key : group) {
                boolean found = false;
                for (String p : provided) {
                    if (p != null && p.equalsIgnoreCase(key)) { found = true; break; }
                }
                if (!found) { all = false; break; }
            }
            if (all) return true;
        }
        return false;
    }

    private static int parsePeriod(String raw) {
        if (raw == null || raw.trim().isEmpty()) return 0;
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static CloudMetricResult baseResult(String instanceId, String metric, CloudMetricDef def,
                                                long from, long to, int period, String stat) {
        CloudMetricResult out = new CloudMetricResult();
        out.setProvider(def.getProvider());
        out.setInstanceId(instanceId);
        out.setMetric(metric);
        out.setLabel(def.getLabel());
        out.setUnit(def.getUnit());
        out.setStat(stat);
        out.setFromMs(from);
        out.setToMs(to);
        out.setPeriod(period);
        return out;
    }

    private static Dimension dimension(String name, String value) {
        Dimension d = new Dimension();
        d.setName(name);
        d.setValue(value);
        return d;
    }

    private String resolveRegion(String instanceId) throws CloudProviderException {
        String cached = regionCache.get(instanceId);
        if (cached != null) return cached;
        List<String> regions = this.regions;
        if (regions == null) regions = Collections.emptyList();
        String lastError = null;
        for (String r : regions) {
            try {
                DescribeInstancesRequest req = new DescribeInstancesRequest();
                req.setInstanceIds(new String[]{instanceId});
                req.setOffset(0L);
                req.setLimit(1L);
                DescribeInstancesResponse resp = client(r).DescribeInstances(req);
                if (resp != null && resp.getInstanceList() != null && resp.getInstanceList().length > 0) {
                    regionCache.put(instanceId, r);
                    rememberFacts(resp.getInstanceList()[0]);
                    return r;
                }
            } catch (TencentCloudSDKException e) {
                lastError = e.getMessage();
            }
        }
        throw new CloudProviderException(id(), "无法定位腾讯云实例地域：" + instanceId
                + (lastError == null ? "" : "（" + lastError + "）"));
    }

    /**
     * 厂商台账里的冷热分离事实 → 面板据此回答「为什么 hotwarm 族是空的」。
     * 实测（2026-11-29）：qa2-es-tx / uat2-es-tx 均 EnableHotWarmMode=false、ColdNodeNum=0，
     * DescribeViews 也确认 NodeNum=TotalNodeNum=3 无冷节点——hotwarm 指标本就不存在，
     * 不是我们没接。把这层事实透出，用户才不必逐个试。
     */
    @Override
    public Map<String, Object> capabilityFacts(String instanceId) throws CloudProviderException {
        Map<String, Object> out = new LinkedHashMap<>(factsOf(instanceId));
        Map<String, Object> facts = hotWarmCache.get(instanceId);
        if (facts == null) {
            facts = new LinkedHashMap<>();
            String region = resolveRegion(instanceId);
            try {
                DescribeInstancesRequest req = new DescribeInstancesRequest();
                req.setInstanceIds(new String[]{instanceId});
                req.setOffset(0L);
                req.setLimit(1L);
                DescribeInstancesResponse resp = client(region).DescribeInstances(req);
                if (resp != null && resp.getInstanceList() != null && resp.getInstanceList().length > 0) {
                    facts = hotWarmFacts(resp.getInstanceList()[0]);
                }
            } catch (Exception ignored) {
                /* 事实拿不到就别编：返回空 map，面板退化为「未声明」 */
            }
            hotWarmCache.put(instanceId, facts);
        }
        out.putAll(facts);
        /* 索引级指标的实测结论（2026-11-30 更正）：CES 提供完整的索引级指标族，
           维度为 appid + cluster_name + datastream_name + index_name；其中 cluster_name
           必须填实例 ID（填显示名会 series=0）。IndexSearchQuerySpeedAvg=查询 QPS、
           IndexIndexSpeedAvg=写入 TPS、IndexStoreLast=存储、IndexDocsLast=文档数，
           以及 Index*LatencyAvg / IndexTotalShardsLast / IndexStatus / MergesTotal 等实测出数。
           datastream_name 族（BackingIndex*）需要自治索引数据流，本账号未启用。 */
        out.put("indexLevelSeries", "腾讯云 CES 索引级指标可用：维度 appid + cluster_name(实例ID) + index_name；"
                + "查询 QPS=IndexSearchQuerySpeedAvg，写入 TPS=IndexIndexSpeedAvg；"
                + "自治索引（BackingIndex*）需 datastream_name，未启用时不产生数据");
        return out;
    }

    private final Map<String, Map<String, Object>> hotWarmCache = new ConcurrentHashMap<>();

    private static Map<String, Object> hotWarmFacts(InstanceInfo info) {
        Map<String, Object> caps = new LinkedHashMap<>();
        caps.put("enableHotWarmMode", Boolean.TRUE.equals(info.getEnableHotWarmMode()));
        caps.put("coldNodeNum", info.getColdNodeNum());
        caps.put("frozenNodeNum", info.getFrozenNodeNum());
        caps.put("deployMode", info.getDeployMode());
        caps.put("instanceType", info.getInstanceType());
        return caps;
    }

    /* 实例事实缓存（appId / vip）：监控维度 appid、AppId、vip 全部来自这里，
       厂商控制台之所以能直接画图，是因为它本来就知道这些值。此前我们只缓存了地域，
       于是任何带 appid/vip 维度的指标一律「需补充维度」——面板上等于整组指标消失。 */
    private final Map<String, Map<String, String>> instanceFacts = new ConcurrentHashMap<>();

    private void rememberFacts(InstanceInfo info) {
        if (info == null || info.getInstanceId() == null) return;
        Map<String, String> facts = new LinkedHashMap<>();
        if (info.getAppId() != null) facts.put("appid", String.valueOf(info.getAppId()));
        /* CES 的索引级指标（IndexSearchQuerySpeedAvg / IndexIndexSpeedAvg / IndexStoreLast…）
           声明维度 appid + cluster_name + datastream_name + index_name；实测 cluster_name
           必须填实例 ID（不是显示名，填显示名会 series=0），否则整族指标永远空图。 */
        facts.put("cluster_name", info.getInstanceId());
        String vip = info.getEsVip() == null ? "" : info.getEsVip().trim();
        if (!vip.isEmpty()) {
            facts.put("vip", vip);
            /* 厂商 VipInByte/VipOutByte 组声明 appId+vip+vport：ES 服务的 VIP 端口就是 9200，
               域名带显式端口时以域名为准（部分私有化实例改过端口）。 */
            String domain = info.getEsDomain() == null ? "" : info.getEsDomain().trim();
            int colon = domain.lastIndexOf(':');
            facts.put("vport", colon > 0 && colon < domain.length() - 1 ? domain.substring(colon + 1) : "9200");
        }
        if (!facts.isEmpty()) instanceFacts.put(info.getInstanceId(), facts);
    }

    /* 主动拉一次实例事实。不能只靠 resolveRegion 的副作用：地域一旦被别的路径缓存，
       这里就直接命中返回、永远不查 InstanceInfo——产线上 VIP 流量指标因此缺 vport 变空图
       （2026-11-29 实测）。空结果也缓存，避免每次查询都打云 API。 */
    private Map<String, String> factsOf(String instanceId) {
        Map<String, String> cached = instanceFacts.get(instanceId);
        if (cached != null) return cached;
        synchronized (instanceFacts) {
            cached = instanceFacts.get(instanceId);
            if (cached != null) return cached;
            try {
                String region = resolveRegion(instanceId);
                if (!instanceFacts.containsKey(instanceId)) {
                    DescribeInstancesRequest req = new DescribeInstancesRequest();
                    req.setInstanceIds(new String[]{instanceId});
                    req.setOffset(0L);
                    req.setLimit(1L);
                    DescribeInstancesResponse resp = client(region).DescribeInstances(req);
                    if (resp != null && resp.getInstanceList() != null && resp.getInstanceList().length > 0) {
                        rememberFacts(resp.getInstanceList()[0]);
                    }
                }
            } catch (Exception ignored) {
                /* 事实拿不到只影响可自动补的维度，不阻断监控查询 */
            }
            if (!instanceFacts.containsKey(instanceId)) instanceFacts.put(instanceId, Collections.emptyMap());
            /* 即便实例清单查不到，cluster_name 也一定等于实例 ID（CES 口径），
               否则索引级指标会因缺维度直接空图。 */
            Map<String, String> ensured = instanceFacts.get(instanceId);
            if (ensured != null && !ensured.containsKey("cluster_name")) {
                Map<String, String> copy = new LinkedHashMap<>(ensured);
                copy.put("cluster_name", instanceId);
                instanceFacts.put(instanceId, copy);
            }
            return instanceFacts.get(instanceId);
        }
    }

    /** 监控维度名 → 实例事实值（大小写与厂商声明不一致，统一按小写比对）。 */
    private static final Map<String, String> DIM_FACT_KEYS = new LinkedHashMap<>();
    static {
        DIM_FACT_KEYS.put("appid", "appid");
        DIM_FACT_KEYS.put("uinstanceid", "instanceId");
        DIM_FACT_KEYS.put("vip", "vip");
        DIM_FACT_KEYS.put("vport", "vport");
    }

    private MonitorClient monitor(String region) {
        MonitorClient c = monitorClients.get(region);
        if (c != null) return c;
        synchronized (monitorClients) {
            c = monitorClients.get(region);
            if (c != null) return c;
            HttpProfile http = new HttpProfile();
            http.setConnTimeout(8);
            http.setReadTimeout(20);
            ClientProfile profile = new ClientProfile();
            profile.setHttpProfile(http);
            c = new MonitorClient(new Credential(secretId, secretKey), region, profile);
            monitorClients.put(region, c);
            return c;
        }
    }

    private String firstRegion() {
        return regions == null || regions.isEmpty() ? "ap-guangzhou" : regions.get(0);
    }

    private static String joinPeriods(Long[] periods) {
        if (periods == null || periods.length == 0) return null;
        StringBuilder sb = new StringBuilder();
        for (Long p : periods) {
            if (p == null) continue;
            if (sb.length() > 0) sb.append(",");
            sb.append(p);
        }
        return sb.toString();
    }

    private static boolean containsIgnoreCase(List<String> values, String target) {
        for (String v : values) if (v != null && v.equalsIgnoreCase(target)) return true;
        return false;
    }

    /**
     * 腾讯云 GetMonitorData 的 Timestamps 是「秒」，阿里云 DescribeMetricList 是「毫秒」；
     * 前端统一按毫秒绘图。小于 1e12 的值按秒处理（1e12 ms ≈ 2001 年，真实毫秒时间戳必大于它）。
     */
    static long toEpochMs(long ts) {
        return ts > 0 && ts < 1_000_000_000_000L ? ts * 1000L : ts;
    }

    /* 归组按「实例信息能否自己补全维度」判定：appid/vip 组能（已在 rememberFacts 落值），
       hotwarm/nodeId/datastream_name 组不能——它们要么要求冷热分离部署，要么要求逐数据流枚举。
       把不可达的指标混进「索引指标」，用户看到的就是整组永远空白的图。
       真正的索引聚合在 uInstanceId 组的 Cluster*Index* 里，属集群指标。 */
    static String kindOf(String name, List<String> dims) {
        String n = name == null ? "" : name.toLowerCase();
        /* Kibana 进程指标既不是 ES 集群也不是节点指标，单列 other。 */
        if (n.startsWith("kibana")) return "other";
        /* 以下三族按「厂商台账能否给出维度值」归档，均已用官方 SDK 实证（2026-11-29）：
           · index_name/datastream_name：值可由 DescribeIndexList(IndexType=normal) 的
             IndexMetaFields[].IndexName 枚举（该账号 527 个索引）；但 CES 侧这些索引级
             指标实测 0 点（1h 与 7d 都是 series=1/pts=0，即维度被接受但无样本）——
             属厂商未上报，不是维度缺失。
           · nodeId/setid：InstanceInfo.NodeInfoList 只有 NodeType/NodeNum，没有 setid；
             NodeInfo 也没有该字段，值不可得。
           · hotwarm：InstanceInfo.EnableHotWarmMode=false、ColdNodeNum=0、FrozenNodeNum=0，
             DescribeViews 亦证 NodeNum=TotalNodeNum=3 无冷节点——该族指标在本实例上不存在。
           三族都归 app 并在面板标注，避免「索引指标」组整组空白。 */
        /* 2026-11-30 实测更正：CES 的 index_name 族指标是**可出数**的——
           维度必须同时给 appid + cluster_name（=实例 ID，不是显示名）+ index_name，
           11 个指标各 25 点（IndexSearchQuerySpeedAvg 查询 QPS / IndexIndexSpeedAvg 写入 TPS /
           IndexStoreLast 存储 / IndexDocsLast 文档数 / Index*LatencyAvg 延迟 / IndexTotalShardsLast /
           IndexStatus / MergesTotal / QueryCacheHitCountRate / RequestCacheHitCountRate）。
           早期「series=1/pts=0」是因为 cluster_name 填了显示名，属维度值错误，不是厂商未上报。 */
        if (containsIgnoreCase(dims, "index_name")) return "index";
        if (containsIgnoreCase(dims, "datastream_name")) return "app";
        if (containsIgnoreCase(dims, "nodeid")) return "app";
        if (containsIgnoreCase(dims, "hotwarm")) return "app";
        boolean instanceScoped = containsIgnoreCase(dims, "uinstanceid")
                || containsIgnoreCase(dims, "appid") || containsIgnoreCase(dims, "clustername");
        if (!instanceScoped) {
            return "app";
        }
        if (n.startsWith("clusternode") || n.contains("node")) return "node";
        /* uInstanceId 可达的 Index* 指标（IndexDocs/IndexSpeed/IndexTotalDif/IndexLatency*）
           是控制台「索引」页的主看板，实测全部出数——按名字归 index 组，
           而不是并进集群组让用户以为没有索引视图。 */
        if (n.startsWith("index") || n.contains("backingindex")) return "index";
        return "cluster";
    }

    /**
     * 腾讯云 ES 的实例侧只读观测面（与阿里云同构的面）：
     * DescribeViews（集群/节点/Kibana 视图）、DescribeIndexList、DescribeInstancePluginList、
     * DescribeInstanceLogs、DescribeInstanceOperations、DescribeForceMergeTask、
     * DescribeClusterSnapshot、DescribeEsInstanceEventLists、DescribeDiagnose。
     * 每个面独立状态：未开启（如智能诊断）/无记录/有数据都如实区分。
     */
    /**
     * 单面分页：腾讯个别接口单页硬上限 100 条（实测 Limit=200 仍只回 100），
     * 必须按 Offset 翻页，否则 525 个索引永远只看得到前 100 个。
     */
    @Override
    public CloudInsightSnapshot.Section insightPage(String instanceId, String section, int offset, int limit)
            throws CloudProviderException {
        String key = section == null ? "" : section.trim();
        int size = Math.max(1, Math.min(limit <= 0 ? 100 : limit, 500));
        int start = Math.max(0, offset);
        EsClient client = client(resolveRegion(instanceId));
        CloudInsightSnapshot tmp = new CloudInsightSnapshot();
        tmp.setProvider(id());
        tmp.setInstanceId(instanceId);
        tmp.setGeneratedAt(System.currentTimeMillis());

        if ("indices".equals(key)) {
            CloudInsightSnapshot.Section out = tmp.section("indices", "索引清单");
            try {
                com.tencentcloudapi.es.v20180416.models.DescribeIndexListRequest req =
                        new com.tencentcloudapi.es.v20180416.models.DescribeIndexListRequest();
                req.setInstanceId(instanceId);
                req.setIndexType("normal");
                req.setOffset((long) start);
                req.setLimit((long) size);
                com.tencentcloudapi.es.v20180416.models.DescribeIndexListResponse r = client.DescribeIndexList(req);
                List<Map<String, Object>> rows = new ArrayList<>();
                if (r.getIndexMetaFields() != null) {
                    for (com.tencentcloudapi.es.v20180416.models.IndexMetaField f : r.getIndexMetaFields()) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("name", f.getIndexName());
                        m.put("health", f.getIndexStatus());
                        m.put("docs", f.getIndexDocs());
                        m.put("size", f.getIndexStorage());
                        m.put("createTime", f.getIndexCreateTime());
                        rows.add(m);
                    }
                }
                out.rows(rows, r.getTotalCount() == null ? -1 : r.getTotalCount().intValue(), start);
                out.setNote("DescribeIndexList");
            } catch (Exception e) {
                out.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                out.setNote("读取失败：" + rootMessage(e));
            }
            return out;
        }

        if ("logs".equals(key)) {
            CloudInsightSnapshot.Section out = tmp.section("logs", "运行日志");
            try {
                com.tencentcloudapi.es.v20180416.models.DescribeInstanceLogsRequest req =
                        new com.tencentcloudapi.es.v20180416.models.DescribeInstanceLogsRequest();
                req.setInstanceId(instanceId);
                req.setLogType(1L);
                req.setOffset((long) start);
                req.setLimit((long) size);
                com.tencentcloudapi.es.v20180416.models.DescribeInstanceLogsResponse r = client.DescribeInstanceLogs(req);
                List<Map<String, Object>> rows = new ArrayList<>();
                if (r.getInstanceLogList() != null) {
                    for (com.tencentcloudapi.es.v20180416.models.InstanceLog l : r.getInstanceLogList()) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("time", l.getTime());
                        m.put("level", l.getLevel());
                        m.put("ip", l.getIp());
                        m.put("nodeId", l.getNodeID());
                        String msg = l.getMessage();
                        m.put("content", msg != null && msg.length() > 400 ? msg.substring(0, 400) : msg);
                        rows.add(m);
                    }
                }
                out.rows(rows, r.getTotalCount() == null ? -1 : r.getTotalCount().intValue(), start);
                out.setNote("DescribeInstanceLogs");
            } catch (Exception e) {
                out.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                out.setNote("读取失败：" + rootMessage(e));
            }
            return out;
        }

        if ("operations".equals(key)) {
            CloudInsightSnapshot.Section out = tmp.section("operations", "实例操作记录");
            try {
                com.tencentcloudapi.es.v20180416.models.DescribeInstanceOperationsRequest req =
                        new com.tencentcloudapi.es.v20180416.models.DescribeInstanceOperationsRequest();
                req.setInstanceId(instanceId);
                req.setOffset((long) start);
                req.setLimit((long) size);
                req.setStartTime(txTime(System.currentTimeMillis() - 7L * 24 * 3600_000L));
                req.setEndTime(txTime(System.currentTimeMillis()));
                com.tencentcloudapi.es.v20180416.models.DescribeInstanceOperationsResponse r =
                        client.DescribeInstanceOperations(req);
                List<Map<String, Object>> rows = new ArrayList<>();
                if (r.getOperations() != null) for (Object o : r.getOperations()) rows.add(viewRow("operation", o));
                out.rows(rows, r.getTotalCount() == null ? -1 : r.getTotalCount().intValue(), start);
                out.setNote("DescribeInstanceOperations · 最近 7 天");
            } catch (Exception e) {
                out.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                out.setNote("读取失败：" + rootMessage(e));
            }
            return out;
        }

        if ("events".equals(key)) {
            CloudInsightSnapshot.Section out = tmp.section("events", "运维事件");
            try {
                com.tencentcloudapi.es.v20180416.models.DescribeEsInstanceEventListsRequest req =
                        new com.tencentcloudapi.es.v20180416.models.DescribeEsInstanceEventListsRequest();
                req.setInstanceIds(new String[]{instanceId});
                req.setOffset((long) start);
                req.setLimit((long) size);
                req.setStartTime(txTime(System.currentTimeMillis() - 7L * 24 * 3600_000L));
                req.setEndTime(txTime(System.currentTimeMillis()));
                com.tencentcloudapi.es.v20180416.models.DescribeEsInstanceEventListsResponse r =
                        client.DescribeEsInstanceEventLists(req);
                List<Map<String, Object>> rows = new ArrayList<>();
                if (r.getEventDataInfoList() != null) {
                    for (Object ev : r.getEventDataInfoList()) rows.add(viewRow("event", ev));
                }
                out.rows(rows, r.getTotalCount() == null ? -1 : r.getTotalCount().intValue(), start);
                out.setNote("DescribeEsInstanceEventLists · 最近 7 天");
            } catch (Exception e) {
                out.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                out.setNote("读取失败：" + rootMessage(e));
            }
            return out;
        }

        if ("plugins".equals(key)) {
            CloudInsightSnapshot.Section out = tmp.section("plugins", "插件清单");
            try {
                com.tencentcloudapi.es.v20180416.models.DescribeInstancePluginListRequest req =
                        new com.tencentcloudapi.es.v20180416.models.DescribeInstancePluginListRequest();
                req.setInstanceId(instanceId);
                req.setOffset((long) start);
                req.setLimit((long) size);
                com.tencentcloudapi.es.v20180416.models.DescribeInstancePluginListResponse r =
                        client.DescribeInstancePluginList(req);
                List<Map<String, Object>> rows = new ArrayList<>();
                if (r.getPluginList() != null) {
                    for (com.tencentcloudapi.es.v20180416.models.DescribeInstancePluginInfo p : r.getPluginList()) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("name", p.getPluginName());
                        m.put("version", p.getPluginVersion());
                        m.put("desc", p.getPluginDesc());
                        m.put("removable", p.getRemovable());
                        rows.add(m);
                    }
                }
                out.rows(rows, r.getTotalCount() == null ? -1 : r.getTotalCount().intValue(), start);
                out.setNote("DescribeInstancePluginList");
            } catch (Exception e) {
                out.setState(CloudInsightSnapshot.State.UNAVAILABLE);
                out.setNote("读取失败：" + rootMessage(e));
            }
            return out;
        }

        return CloudEsProvider.super.insightPage(instanceId, section, offset, limit);
    }

    @Override
    public CloudInsightSnapshot insights(String instanceId) throws CloudProviderException {
        CloudInsightSnapshot out = new CloudInsightSnapshot();
        out.setProvider(id());
        out.setInstanceId(instanceId);
        out.setGeneratedAt(System.currentTimeMillis());
        String region = resolveRegion(instanceId);
        EsClient client = client(region);

        CloudInsightSnapshot.Section views = out.section("views", "集群与节点视图");
        try {
            com.tencentcloudapi.es.v20180416.models.DescribeViewsRequest req =
                    new com.tencentcloudapi.es.v20180416.models.DescribeViewsRequest();
            req.setInstanceId(instanceId);
            com.tencentcloudapi.es.v20180416.models.DescribeViewsResponse r = client.DescribeViews(req);
            List<Map<String, Object>> rows = new ArrayList<>();
            if (r.getClusterView() != null) rows.add(viewRow("cluster", r.getClusterView()));
            if (r.getNodesView() != null) for (Object n : r.getNodesView()) rows.add(viewRow("node", n));
            if (r.getKibanasView() != null) for (Object k : r.getKibanasView()) rows.add(viewRow("kibana", k));
            views.rows(rows, rows.size());
            views.setNote(rows.isEmpty() ? "无视图数据" : "DescribeViews · 集群 / 节点 / Kibana");
        } catch (Exception e) {
            views.setState(CloudInsightSnapshot.State.UNAVAILABLE);
            views.setNote("读取失败：" + rootMessage(e));
        }

        CloudInsightSnapshot.Section indices = out.section("indices", "索引清单");
        try {
            com.tencentcloudapi.es.v20180416.models.DescribeIndexListRequest req =
                    new com.tencentcloudapi.es.v20180416.models.DescribeIndexListRequest();
            req.setInstanceId(instanceId);
            req.setIndexType("normal");
            req.setOffset(0L);
            req.setLimit(200L);
            com.tencentcloudapi.es.v20180416.models.DescribeIndexListResponse r = client.DescribeIndexList(req);
            List<Map<String, Object>> rows = new ArrayList<>();
            if (r.getIndexMetaFields() != null) {
                for (com.tencentcloudapi.es.v20180416.models.IndexMetaField f : r.getIndexMetaFields()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("name", f.getIndexName());
                    m.put("health", f.getIndexStatus());
                    m.put("docs", f.getIndexDocs());
                    m.put("size", f.getIndexStorage());
                    m.put("createTime", f.getIndexCreateTime());
                    rows.add(m);
                }
            }
            indices.rows(rows, r.getTotalCount() == null ? rows.size() : r.getTotalCount().intValue());
            indices.setNote(rows.isEmpty() ? "该实例当前没有索引" : "DescribeIndexList");
        } catch (Exception e) {
            indices.setState(CloudInsightSnapshot.State.UNAVAILABLE);
            indices.setNote("读取失败：" + rootMessage(e));
        }

        CloudInsightSnapshot.Section plugins = out.section("plugins", "插件清单");
        try {
            com.tencentcloudapi.es.v20180416.models.DescribeInstancePluginListRequest req =
                    new com.tencentcloudapi.es.v20180416.models.DescribeInstancePluginListRequest();
            req.setInstanceId(instanceId);
            req.setOffset(0L);
            req.setLimit(100L);
            com.tencentcloudapi.es.v20180416.models.DescribeInstancePluginListResponse r =
                    client.DescribeInstancePluginList(req);
            List<Map<String, Object>> rows = new ArrayList<>();
            if (r.getPluginList() != null) {
                for (com.tencentcloudapi.es.v20180416.models.DescribeInstancePluginInfo p : r.getPluginList()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("name", p.getPluginName());
                    m.put("version", p.getPluginVersion());
                    m.put("desc", p.getPluginDesc());
                    m.put("removable", p.getRemovable());
                    rows.add(m);
                }
            }
            plugins.rows(rows, r.getTotalCount() == null ? rows.size() : r.getTotalCount().intValue());
            plugins.setNote(rows.isEmpty() ? "无已安装插件" : "DescribeInstancePluginList");
        } catch (Exception e) {
            plugins.setState(CloudInsightSnapshot.State.UNAVAILABLE);
            plugins.setNote("读取失败：" + rootMessage(e));
        }

        CloudInsightSnapshot.Section logs = out.section("logs", "运行日志");
        try {
            com.tencentcloudapi.es.v20180416.models.DescribeInstanceLogsRequest req =
                    new com.tencentcloudapi.es.v20180416.models.DescribeInstanceLogsRequest();
            req.setInstanceId(instanceId);
            req.setLogType(1L);
            req.setOffset(0L);
            req.setLimit(20L);
            com.tencentcloudapi.es.v20180416.models.DescribeInstanceLogsResponse r = client.DescribeInstanceLogs(req);
            List<Map<String, Object>> rows = new ArrayList<>();
            if (r.getInstanceLogList() != null) {
                for (com.tencentcloudapi.es.v20180416.models.InstanceLog l : r.getInstanceLogList()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("time", l.getTime());
                    m.put("level", l.getLevel());
                    m.put("ip", l.getIp());
                    m.put("nodeId", l.getNodeID());
                    String msg = l.getMessage();
                    m.put("content", msg != null && msg.length() > 400 ? msg.substring(0, 400) : msg);
                    rows.add(m);
                }
            }
            logs.rows(rows, r.getTotalCount() == null ? rows.size() : r.getTotalCount().intValue());
            logs.setNote(rows.isEmpty() ? "暂无运行日志" : "DescribeInstanceLogs · 最近记录");
        } catch (Exception e) {
            logs.setState(CloudInsightSnapshot.State.UNAVAILABLE);
            logs.setNote("读取失败：" + rootMessage(e));
        }

        CloudInsightSnapshot.Section ops = out.section("operations", "实例操作记录");
        try {
            com.tencentcloudapi.es.v20180416.models.DescribeInstanceOperationsRequest req =
                    new com.tencentcloudapi.es.v20180416.models.DescribeInstanceOperationsRequest();
            req.setInstanceId(instanceId);
            req.setOffset(0L);
            req.setLimit(20L);
            req.setStartTime(txTime(System.currentTimeMillis() - 7L * 24 * 3600_000L));
            req.setEndTime(txTime(System.currentTimeMillis()));
            com.tencentcloudapi.es.v20180416.models.DescribeInstanceOperationsResponse r =
                    client.DescribeInstanceOperations(req);
            List<Map<String, Object>> rows = new ArrayList<>();
            if (r.getOperations() != null) {
                for (Object o : r.getOperations()) rows.add(viewRow("operation", o));
            }
            ops.rows(rows, r.getTotalCount() == null ? rows.size() : r.getTotalCount().intValue());
            ops.setNote(rows.isEmpty() ? "最近 7 天没有操作记录" : "DescribeInstanceOperations · 最近 7 天");
        } catch (Exception e) {
            ops.setState(CloudInsightSnapshot.State.UNAVAILABLE);
            ops.setNote("读取失败：" + rootMessage(e));
        }

        CloudInsightSnapshot.Section forceMerge = out.section("forceMerge", "ForceMerge 任务");
        try {
            com.tencentcloudapi.es.v20180416.models.DescribeForceMergeTaskRequest req =
                    new com.tencentcloudapi.es.v20180416.models.DescribeForceMergeTaskRequest();
            req.setInstanceId(instanceId);
            req.setOffset(0L);
            req.setLimit(50L);
            com.tencentcloudapi.es.v20180416.models.DescribeForceMergeTaskResponse r =
                    client.DescribeForceMergeTask(req);
            List<Map<String, Object>> rows = new ArrayList<>();
            if (r.getCrontabTaskInfo() != null) {
                for (Object t : r.getCrontabTaskInfo()) rows.add(viewRow("task", t));
            }
            forceMerge.rows(rows, r.getTotalCount() == null ? rows.size() : r.getTotalCount().intValue());
            forceMerge.setNote(rows.isEmpty() ? "未配置 ForceMerge 计划" : "DescribeForceMergeTask");
        } catch (Exception e) {
            forceMerge.setState(CloudInsightSnapshot.State.UNAVAILABLE);
            forceMerge.setNote("读取失败：" + rootMessage(e));
        }

        CloudInsightSnapshot.Section snapshots = out.section("snapshots", "集群快照");
        try {
            com.tencentcloudapi.es.v20180416.models.DescribeClusterSnapshotRequest req =
                    new com.tencentcloudapi.es.v20180416.models.DescribeClusterSnapshotRequest();
            req.setInstanceId(instanceId);
            com.tencentcloudapi.es.v20180416.models.DescribeClusterSnapshotResponse r =
                    client.DescribeClusterSnapshot(req);
            List<Map<String, Object>> rows = new ArrayList<>();
            if (r.getSnapshots() != null) {
                for (Object sn : r.getSnapshots()) rows.add(viewRow("snapshot", sn));
            }
            snapshots.rows(rows, rows.size());
            snapshots.setNote(rows.isEmpty()
                    ? "仓库 " + (r.getRepositoryName() == null ? "—" : r.getRepositoryName()) + " 暂无快照记录"
                    : "DescribeClusterSnapshot · 仓库 " + r.getRepositoryName());
        } catch (Exception e) {
            snapshots.setState(CloudInsightSnapshot.State.UNAVAILABLE);
            snapshots.setNote("读取失败：" + rootMessage(e));
        }

        CloudInsightSnapshot.Section events = out.section("events", "运维事件");
        try {
            com.tencentcloudapi.es.v20180416.models.DescribeEsInstanceEventListsRequest req =
                    new com.tencentcloudapi.es.v20180416.models.DescribeEsInstanceEventListsRequest();
            req.setInstanceIds(new String[]{instanceId});
            req.setOffset(0L);
            req.setLimit(20L);
            req.setStartTime(txTime(System.currentTimeMillis() - 7L * 24 * 3600_000L));
            req.setEndTime(txTime(System.currentTimeMillis()));
            com.tencentcloudapi.es.v20180416.models.DescribeEsInstanceEventListsResponse r =
                    client.DescribeEsInstanceEventLists(req);
            List<Map<String, Object>> rows = new ArrayList<>();
            if (r.getEventDataInfoList() != null) {
                for (Object ev : r.getEventDataInfoList()) rows.add(viewRow("event", ev));
            }
            events.rows(rows, r.getTotalCount() == null ? rows.size() : r.getTotalCount().intValue());
            events.setNote(rows.isEmpty() ? "最近 7 天没有运维事件" : "DescribeEsInstanceEventLists · 最近 7 天");
        } catch (Exception e) {
            events.setState(CloudInsightSnapshot.State.UNAVAILABLE);
            events.setNote("读取失败：" + rootMessage(e));
        }

        CloudInsightSnapshot.Section diagnose = out.section("diagnose", "诊断报告");
        try {
            com.tencentcloudapi.es.v20180416.models.DescribeDiagnoseRequest req =
                    new com.tencentcloudapi.es.v20180416.models.DescribeDiagnoseRequest();
            req.setInstanceId(instanceId);
            req.setLimit(10L);
            com.tencentcloudapi.es.v20180416.models.DescribeDiagnoseResponse r = client.DescribeDiagnose(req);
            List<Map<String, Object>> rows = new ArrayList<>();
            if (r.getDiagnoseResults() != null) {
                for (Object d : r.getDiagnoseResults()) rows.add(viewRow("diagnose", d));
            }
            diagnose.rows(rows, r.getTotal() == null ? rows.size() : r.getTotal().intValue());
            diagnose.setNote(rows.isEmpty() ? "暂无诊断报告" : "DescribeDiagnose");
        } catch (Exception e) {
            String msg = rootMessage(e);
            diagnose.setState(CloudInsightSnapshot.State.UNAVAILABLE);
            diagnose.setNote(msg != null && msg.contains("DiagnoseNotOpen")
                    ? "该实例未开启智能诊断（控制台「智能诊断」开启后可读）"
                    : "读取失败：" + msg);
        }

        return out;
    }

    /** 腾讯 ES 时间参数格式：yyyy-MM-dd HH:mm:ss。 */
    private static String txTime(long epochMs) {
        return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date(epochMs));
    }

    /** 任意视图对象 → 行（反射读 getter，值只取标量，避免与 SDK 字段名逐一绑定）。 */
    private static Map<String, Object> viewRow(String kind, Object view) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kind", kind);
        if (view == null) return m;
        for (java.lang.reflect.Method method : view.getClass().getMethods()) {
            String n = method.getName();
            if (!n.startsWith("get") || n.equals("getClass") || method.getParameterCount() != 0) continue;
            String key = Character.toLowerCase(n.charAt(3)) + n.substring(4);
            try {
                Object v = method.invoke(view);
                if (v == null) continue;
                if (v instanceof Number || v instanceof String || v instanceof Boolean
                        || v instanceof Long || v instanceof Integer || v instanceof Double) {
                    m.put(key, v);
                }
            } catch (Exception ignored) { }
        }
        return m;
    }

    @Override
    public CloudAlarmSnapshot alarms(String instanceId, int hours) throws CloudProviderException {
        int h = Math.max(1, Math.min(hours <= 0 ? 24 : hours, 24 * 7));
        CloudAlarmSnapshot out = new CloudAlarmSnapshot(id(), instanceId, h);
        out.setSource("ces");
        String region = resolveRegion(instanceId);
        Map<String, String> labels = metricLabels();
        try {
            DescribeAlarmPoliciesRequest req = new DescribeAlarmPoliciesRequest();
            req.setModule("monitor");
            req.setPageNumber(1L);
            req.setPageSize(100L);
            req.setNamespaces(new String[]{ALARM_NAMESPACE});
            DescribeAlarmPoliciesResponse resp = monitor(region).DescribeAlarmPolicies(req);
            AlarmPolicy[] policies = resp == null ? null : resp.getPolicies();
            if (policies == null || policies.length == 0) {
                out.getWarnings().add("当前账号在 " + ALARM_NAMESPACE + " 命名空间下没有告警策略");
            } else {
                for (AlarmPolicy p : policies) mapPolicy(out, p, labels);
            }
        } catch (Exception e) {
            throw new CloudProviderException(id(), "腾讯云告警策略读取失败：" + rootMessage(e), e);
        }
        boolean historyLoaded = false;
        try {
            fetchHistories(out, region, instanceId, h, labels);
            historyLoaded = true;
        } catch (Exception primary) {
            try {
                fetchBasicAlarms(out, region, instanceId, h, labels);
                out.getWarnings().add("DescribeAlarmHistories 不可用（" + rootMessage(primary)
                        + "），已回退 DescribeBasicAlarmList（厂商标记废弃，只保留最近告警）");
                historyLoaded = true;
            } catch (Exception fallback) {
                out.getWarnings().add("告警历史读取失败：" + rootMessage(primary)
                        + "；基础告警列表也失败：" + rootMessage(fallback));
            }
        }
        if (!historyLoaded && out.getRules().isEmpty()) {
            throw new CloudProviderException(id(), "腾讯云告警读取失败：" + join(out.getWarnings()));
        }
        for (CloudAlarmEvent ev : out.getHistory()) if (ev.isActive()) out.getActive().add(ev);
        sortEvents(out.getActive());
        sortEvents(out.getHistory());
        return out;
    }

    private void mapPolicy(CloudAlarmSnapshot out, AlarmPolicy p, Map<String, String> labels) {
        if (p == null) return;
        boolean enabled = p.getEnable() != null && p.getEnable() == 1L;
        String scope = p.getIsDefault() != null && p.getIsDefault() == 1L ? "default-policy" : "policy";
        AlarmPolicyRule[] rules = p.getCondition() == null ? null : p.getCondition().getRules();
        if (rules == null || rules.length == 0) {
            CloudAlarmRule cr = new CloudAlarmRule();
            cr.setProvider(id());
            cr.setId(p.getPolicyId());
            cr.setName(p.getPolicyName());
            cr.setEnabled(enabled);
            cr.setScope(scope);
            cr.setSource("ces-policy");
            cr.setDimensions(p.getInstanceSum() == null ? null : "实例数 " + p.getInstanceSum());
            out.getRules().add(cr);
            return;
        }
        for (int i = 0; i < rules.length; i++) {
            AlarmPolicyRule r = rules[i];
            if (r == null) continue;
            CloudAlarmRule cr = new CloudAlarmRule();
            cr.setProvider(id());
            cr.setId(p.getPolicyId() + ":" + i);
            cr.setName(p.getPolicyName());
            cr.setMetric(r.getMetricName());
            cr.setMetricLabel(labels.get(r.getMetricName()));
            cr.setEnabled(enabled);
            cr.setScope(scope);
            cr.setSource("ces-policy");
            cr.setStatistic(null);
            cr.setOperator(r.getOperator());
            cr.setThreshold(r.getValue());
            cr.setTimes(r.getContinuePeriod() == null ? null : r.getContinuePeriod().intValue());
            cr.setPeriod(r.getPeriod() == null ? null : r.getPeriod().intValue());
            cr.setDimensions(p.getInstanceSum() == null ? null : "实例数 " + p.getInstanceSum());
            String unit = r.getUnit() == null ? "" : r.getUnit();
            cr.getThresholds().put("condition", (r.getMetricName() == null ? "" : r.getMetricName())
                    + " " + operatorText(r.getOperator()) + " " + safe(r.getValue()) + unit
                    + (r.getContinuePeriod() != null && r.getContinuePeriod() > 0
                    ? "（连续 " + r.getContinuePeriod() + " 个周期）" : ""));
            out.getRules().add(cr);
        }
    }

    private void fetchHistories(CloudAlarmSnapshot out, String region, String instanceId, int hours,
                                Map<String, String> labels) throws Exception {
        long now = System.currentTimeMillis();
        DescribeAlarmHistoriesRequest req = new DescribeAlarmHistoriesRequest();
        req.setModule("monitor");
        req.setPageNumber(1L);
        req.setPageSize(50L);
        req.setStartTime(now - hours * 3600_000L);
        req.setEndTime(now);
        req.setMonitorTypes(new String[]{"MT_QCE"});
        MonitorTypeNamespace ns = new MonitorTypeNamespace();
        ns.setMonitorType("MT_QCE");
        ns.setNamespace(ALARM_NAMESPACE);
        req.setNamespaces(new MonitorTypeNamespace[]{ns});
        DescribeAlarmHistoriesResponse resp = monitor(region).DescribeAlarmHistories(req);
        AlarmHistory[] rows = resp == null ? null : resp.getHistories();
        if (rows == null) return;
        for (AlarmHistory row : rows) {
            if (row == null) continue;
            Map<String, String> dims = parseDimensions(row.getDimensions());
            if (!matchesInstance(instanceId, dims, row.getAlarmObject(), row.getDimensions())) continue;
            CloudAlarmEvent ev = new CloudAlarmEvent();
            ev.setId(row.getAlarmId());
            ev.setRuleId(row.getPolicyId());
            ev.setRuleName(row.getPolicyName());
            String metric = "";
            String value = null;
            if (row.getMetricsInfo() != null && row.getMetricsInfo().length > 0
                    && row.getMetricsInfo()[0] != null) {
                metric = row.getMetricsInfo()[0].getMetricName() == null ? "" : row.getMetricsInfo()[0].getMetricName();
                value = row.getMetricsInfo()[0].getValue();
            }
            ev.setMetric(metric);
            ev.setMetricLabel(labels.get(metric));
            ev.setValue(value);
            ev.setLevel(normalizeLevel(row.getAlarmLevel()));
            ev.setState(row.getAlarmStatus());
            ev.setActive("ALARM".equalsIgnoreCase(row.getAlarmStatus()));
            ev.setContent(row.getContent());
            ev.setStartMs(row.getFirstOccurTime());
            ev.setLastMs(row.getLastOccurTime());
            ev.setDimensions(dims);
            ev.setSource("ces-history");
            out.getHistory().add(ev);
        }
    }

    /**
     * 厂商标记废弃的兜底：BasicAlarmList 按 ViewNames=CES 过滤，时间单位是秒（不是毫秒）。
     */
    private void fetchBasicAlarms(CloudAlarmSnapshot out, String region, String instanceId, int hours,
                                  Map<String, String> labels) throws Exception {
        long nowSec = System.currentTimeMillis() / 1000L;
        long offset = 0L;
        int pages = 0;
        while (pages < 5) {
            DescribeBasicAlarmListRequest req = new DescribeBasicAlarmListRequest();
            req.setModule("monitor");
            req.setStartTime(nowSec - hours * 3600L);
            req.setEndTime(nowSec);
            req.setLimit(100L);
            req.setOffset(offset);
            req.setViewNames(new String[]{ALARM_NAMESPACE});
            DescribeBasicAlarmListResponse resp = monitor(region).DescribeBasicAlarmList(req);
            DescribeBasicAlarmListAlarms[] rows = resp == null ? null : resp.getAlarms();
            if (rows == null || rows.length == 0) break;
            for (DescribeBasicAlarmListAlarms row : rows) {
                Map<String, String> dims = parseDimensions(row.getDimensions());
                if (!matchesInstance(instanceId, dims, row.getObjId(), row.getObjName(), row.getDimensions())) {
                    continue;
                }
                CloudAlarmEvent ev = new CloudAlarmEvent();
                ev.setId(row.getId() == null ? null : String.valueOf(row.getId()));
                ev.setRuleId(null);
                ev.setRuleName(row.getViewName());
                ev.setMetric(row.getMetricName());
                ev.setMetricLabel(labels.get(row.getMetricName()));
                ev.setLevel(null);
                ev.setState(row.getAlarmStatus());
                ev.setActive("ALARM".equalsIgnoreCase(row.getAlarmStatus()));
                ev.setContent(row.getContent());
                ev.setStartMs(parseTime(row.getFirstOccurTime()));
                ev.setLastMs(parseTime(row.getLastOccurTime()));
                ev.setDimensions(dims);
                ev.setSource("ces-basic-alarm");
                out.getHistory().add(ev);
            }
            Long total = resp.getTotal();
            offset += rows.length;
            pages++;
            if (total == null || offset >= total) break;
        }
    }

    private Map<String, String> metricLabels() {
        Map<String, String> out = new LinkedHashMap<>();
        try {
            for (CloudMetricDef d : metricCatalog()) out.put(d.getName(), d.getLabel());
        } catch (Exception ignored) { }
        return out;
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
            }
        } catch (Exception ignored) { }
        return out;
    }

    private static boolean matchesInstance(String instanceId, Map<String, String> dims, String... texts) {
        if (containsInstance(dims, instanceId)) return true;
        for (String t : texts) if (t != null && t.indexOf(instanceId) >= 0) return true;
        return false;
    }

    private static boolean containsInstance(Map<String, String> dims, String instanceId) {
        if (dims == null || instanceId == null) return false;
        for (String v : dims.values()) {
            if (v != null && (v.equals(instanceId) || v.contains(instanceId))) return true;
        }
        return false;
    }

    private static String normalizeLevel(String raw) {
        if (raw == null) return null;
        String s = raw.trim().toLowerCase();
        if ("1".equals(s) || s.contains("critical") || s.contains("serious")) return "critical";
        if ("2".equals(s) || s.contains("warn")) return "warn";
        if ("3".equals(s) || s.contains("info")) return "info";
        return raw;
    }

    private static String operatorText(String op) {
        if (op == null) return "";
        String s = op.trim().toLowerCase();
        if ("gt".equals(s) || ">".equals(s)) return ">";
        if ("ge".equals(s) || ">=".equals(s)) return "≥";
        if ("lt".equals(s) || "<".equals(s)) return "<";
        if ("le".equals(s) || "<=".equals(s)) return "≤";
        if ("eq".equals(s) || "=".equals(s)) return "=";
        if ("ne".equals(s) || "!=".equals(s)) return "≠";
        return op;
    }

    private static Long parseTime(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        String s = raw.trim();
        try {
            return java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli();
        } catch (Exception ignored) { }
        try {
            return java.time.LocalDateTime.parse(s.replace(' ', 'T'))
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
        clients.clear();
        monitorClients.clear();
        regionPool.shutdownNow();
    }

    private static String statusText(Long status) {
        if (status == null) return "未知";
        if (status == 1L) return "运行中";
        if (status == 0L) return "处理中";
        return "状态 " + status;
    }

    /** 腾讯云视图健康值按 ES 约定 0/1/2；未知值原样呈现，不臆测。 */
    private static String healthText(Float health) {
        if (health == null) return null;
        if (health == 0f) return "GREEN";
        if (health == 1f) return "YELLOW";
        if (health == 2f) return "RED";
        return "健康值 " + health;
    }

    private static Double pct(Float fraction) {
        if (fraction == null) return null;
        return Math.round(fraction * 1000.0) / 10.0;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.trim().isEmpty()) return v;
        return null;
    }

    private static String safe(String s) { return s == null ? "" : s; }

    private static boolean containsIgnoreCase(java.util.Collection<String> values, String target) {
        if (values == null || target == null) return false;
        for (String v : values) {
            if (v != null && v.equalsIgnoreCase(target)) return true;
        }
        return false;
    }

    private static String joinStrings(List<String> parts, String sep) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (sb.length() > 0) sb.append(sep);
            sb.append(p);
        }
        return sb.length() > 200 ? sb.substring(0, 200) : sb.toString();
    }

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
