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

package io.github.dengmeiluan.esquerystudio.console.mcp;

import io.github.dengmeiluan.esquerystudio.console.cloud.CloudAlarmEvent;
import io.github.dengmeiluan.esquerystudio.console.cloud.CloudAlarmRule;
import io.github.dengmeiluan.esquerystudio.console.cloud.CloudAlarmSnapshot;
import io.github.dengmeiluan.esquerystudio.console.cloud.CloudInsightSnapshot;
import io.github.dengmeiluan.esquerystudio.console.cloud.CloudInstance;
import io.github.dengmeiluan.esquerystudio.console.cloud.CloudMetricDef;
import io.github.dengmeiluan.esquerystudio.console.cloud.CloudMetricResult;
import io.github.dengmeiluan.esquerystudio.console.cloud.CloudProviderException;
import io.github.dengmeiluan.esquerystudio.console.core.EsIndexAdmin;
import io.github.dengmeiluan.esquerystudio.console.multicluster.ConnStore;
import io.github.dengmeiluan.esquerystudio.console.xmigrate.RemoteClusterConn;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * 云监控 MCP 第 18 组的接线锁（不只数组数）：
 * - es_cloud 组四个 action 全只读，走组面分派，不是「未知 action」；
 * - instances 盘点带匹配结果，resource 与工具同口径；
 * - catalog 支持 kind/query/limit，metrics 把时间窗/周期/聚合/维度透传；
 * - MCP key 只能看到已授权连接匹配上的云实例，直连未授权实例返回 403（MCP_CLOUD_FORBIDDEN）。
 * 桥用进程内 Fake：不触云 SDK，只验证协议面与权限面。
 */
public class CloudTools1127Test {

    private static class FakeAdmin extends EsIndexAdmin {
        FakeAdmin() { super(null); }

        @Override
        public List<Map<String, Object>> listClusterIndices() {
            return Collections.emptyList();
        }
    }

    private static Map<String, Object> conn(String id, String name, String host) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", id);
        out.put("name", name);
        out.put("host", host);
        out.put("hasPassword", true);
        return out;
    }

    /** 两个连接：conn-1 与云实例端点一致；conn-2 是备胎，不匹配。 */
    private static ConnStore connStore() {
        return new ConnStore() {
            @Override
            public List<Map<String, Object>> list() {
                return Arrays.asList(conn("conn-1", "生产集群", "es-1.hangzhou.aliyuncs.com"),
                        conn("conn-2", "备用集群", "es-2.hangzhou.aliyuncs.com"));
            }

            @Override
            public RemoteClusterConn get(String id) { return null; }

            @Override
            public String getName(String id) {
                return "conn-1".equals(id) ? "生产集群" : "conn-2".equals(id) ? "备用集群" : null;
            }

            @Override
            public String getVersion(String id) { return null; }

            @Override
            public Map<String, Object> save(String id, String name, String url, String username, String password,
                                            String minRole, Integer connectTimeoutMs, Integer socketTimeoutMs, String env) {
                return null;
            }

            @Override
            public void updateVersion(String id, String esVersion) { }

            @Override
            public void delete(String id) { }
        };
    }

    private static CloudInstance instance(String id, String name, boolean linked) {
        CloudInstance ci = new CloudInstance();
        ci.setProvider("aliyun");
        ci.setInstanceId(id);
        ci.setName(name);
        ci.setStatus("active");
        ci.setStatusText("运行中");
        ci.setVersion("7.10.0");
        ci.setRegion("cn-hangzhou");
        ci.setEndpoint("es-1.hangzhou.aliyuncs.com");
        ci.setNodeCount(3);
        if (linked) {
            Map<String, Object> link = new LinkedHashMap<>();
            link.put("connId", "conn-1");
            link.put("connName", "生产集群");
            link.put("connHost", "es-1.hangzhou.aliyuncs.com");
            link.put("matchedBy", "endpoint");
            ci.setLink(link);
        }
        return ci;
    }

    private static class FakeCloud implements McpCloudBridge {
        List<Map<String, Object>> lastConns = new ArrayList<>();
        CloudInsightSnapshot lastInsights;
        String metricStat;
        long metricFrom;
        long metricTo;
        int metricPeriod;
        Map<String, String> metricDims;
        String metricName;

        private boolean visible(List<Map<String, Object>> conns, String id) {
            if (conns == null) return false;
            for (Map<String, Object> c : conns) if (id.equals(String.valueOf(c.get("id")))) return true;
            return false;
        }

        @Override
        public boolean hasProvider(String providerId) {
            return "aliyun".equals(providerId) || "tencent".equals(providerId);
        }

        @Override
        public Map<String, Object> overview(boolean refresh, List<Map<String, Object>> visibleConns) {
            lastConns = visibleConns == null ? new ArrayList<Map<String, Object>>() : new ArrayList<>(visibleConns);
            boolean conn1 = visible(lastConns, "conn-1");
            List<CloudInstance> instances = new ArrayList<>();
            instances.add(instance("es-1", "prod-a", conn1));
            instances.add(instance("es-2", "prod-b", false));
            Map<String, Object> provider = new LinkedHashMap<>();
            provider.put("id", "aliyun");
            provider.put("label", "阿里云 Elasticsearch");
            provider.put("enabled", true);
            provider.put("configured", true);
            provider.put("ok", true);
            provider.put("regions", Arrays.asList("cn-hangzhou"));
            provider.put("instances", instances);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("generatedAt", 1L);
            out.put("cacheTtlMs", 60000L);
            out.put("providers", new ArrayList<>(Collections.singletonList(provider)));
            out.put("totalInstances", instances.size());
            out.put("linkedInstances", conn1 ? 1 : 0);
            return out;
        }

        @Override
        public Map<String, Object> detail(String providerId, String instanceId,
                                          List<Map<String, Object>> visibleConns) throws CloudProviderException {
            lastConns = visibleConns == null ? new ArrayList<Map<String, Object>>() : new ArrayList<>(visibleConns);
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("instance", instance(instanceId, "prod-a", visible(lastConns, "conn-1")));
            detail.put("health", "GREEN");
            detail.put("nodes", Collections.emptyList());
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("detail", detail);
            return out;
        }

        @Override
        public Map<String, Object> metricCatalog(String providerId, String instanceId) {
            CloudMetricDef cluster = new CloudMetricDef();
            cluster.setProvider(providerId);
            cluster.setName("ClusterQueryQPS");
            cluster.setLabel("集群查询 QPS");
            cluster.setUnit("Count/s");
            cluster.setKind("cluster");
            cluster.setInstanceScoped(true);

            CloudMetricDef node = new CloudMetricDef();
            node.setProvider(providerId);
            node.setName("NodeDiskUtilization");
            node.setLabel("节点磁盘使用率");
            node.setUnit("%");
            node.setDimensions(Arrays.asList("nodeIP"));
            node.setKind("node");
            node.setInstanceScoped(false);

            Map<String, Object> out = new LinkedHashMap<>();
            out.put("provider", providerId);
            out.put("instanceId", instanceId);
            out.put("total", 2);
            out.put("instanceScoped", 1);
            out.put("metrics", Arrays.asList(cluster, node));
            return out;
        }

        @Override
        public CloudMetricResult metric(String providerId, String instanceId, String metric,
                                        long fromMs, long toMs, int periodSeconds, String stat,
                                        Map<String, String> dimensions) {
            metricName = metric;
            metricFrom = fromMs;
            metricTo = toMs;
            metricPeriod = periodSeconds;
            metricStat = stat;
            metricDims = dimensions;
            CloudMetricResult r = new CloudMetricResult();
            r.setProvider(providerId);
            r.setInstanceId(instanceId);
            r.setMetric(metric);
            r.setLabel("节点磁盘使用率");
            r.setUnit("%");
            r.setStat(stat);
            r.setFromMs(fromMs);
            r.setToMs(toMs);
            r.setPeriod(periodSeconds);
            CloudMetricResult.Series series = new CloudMetricResult.Series();
            series.setTags(dimensions);
            series.setPoints(Collections.singletonList(new CloudMetricResult.Point(1L, 42.5)));
            series.setLast(42.5);
            r.setSeries(Collections.singletonList(series));
            return r;
        }

        String lastPageSection;
        int lastPageOffset = -1;
        int lastPageLimit = -1;

        @Override
        public CloudInsightSnapshot.Section insightsPage(String providerId, String instanceId,
                                                         String section, int offset, int limit) {
            lastPageSection = section;
            lastPageOffset = offset;
            lastPageLimit = limit;
            CloudInsightSnapshot.Section sec = new CloudInsightSnapshot.Section();
            sec.setKey(section);
            sec.setLabel(section);
            List<Map<String, Object>> rows = new ArrayList<>();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", "page-row-" + offset);
            rows.add(row);
            sec.rows(rows, 525, offset);
            return sec;
        }

        @Override
        public CloudInsightSnapshot insights(String providerId, String instanceId) {
            CloudInsightSnapshot snap = new CloudInsightSnapshot();
            snap.setProvider(providerId);
            snap.setInstanceId(instanceId);
            snap.setGeneratedAt(1L);
            CloudInsightSnapshot.Section idx = snap.section("indices", "索引清单");
            idx.setTotal(1);
            idx.setState(CloudInsightSnapshot.State.DATA);
            List<Map<String, Object>> rows = new ArrayList<>();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", "orders");
            rows.add(row);
            idx.setRows(rows);
            lastInsights = snap;
            return snap;
        }

        @Override
        public CloudAlarmSnapshot alarms(String providerId, String instanceId, int hours) {
            CloudAlarmSnapshot out = new CloudAlarmSnapshot(providerId, instanceId, hours);
            CloudAlarmRule rule = new CloudAlarmRule();
            rule.setProvider(providerId);
            rule.setId("rule-cpu");
            rule.setName("ES_nodeCPU使用率");
            rule.setMetric("NodeCPUUtilization");
            rule.setState("OK");
            rule.setEnabled(true);
            rule.setLevel("warn");
            rule.getThresholds().put("warn", "均值 ≥ 90（连续 3 次）");
            out.getRules().add(rule);
            CloudAlarmEvent ev = new CloudAlarmEvent();
            ev.setId("ev-1");
            ev.setRuleId("rule-cpu");
            ev.setRuleName("ES_nodeCPU使用率");
            ev.setMetric("NodeCPUUtilization");
            ev.setLevel("warn");
            ev.setState("ALARM");
            ev.setActive(true);
            ev.setContent("CPU 使用率持续高于阈值");
            ev.setStartMs(1L);
            ev.setLastMs(2L);
            out.getActive().add(ev);
            out.getHistory().add(ev);
            return out;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> body(McpController c, String auth, Map<String, Object> request) {
        return (Map<String, Object>) c.rpc(auth, request).getBody();
    }

    private Map<String, Object> request(int id, String method, Map<String, Object> params) {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("jsonrpc", "2.0");
        req.put("id", id);
        req.put("method", method);
        if (params != null) req.put("params", params);
        return req;
    }

    private static Map<String, Object> args(Object... pairs) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) out.put(String.valueOf(pairs[i]), pairs[i + 1]);
        return out;
    }

    private Map<String, Object> callTool(McpController c, String auth, String group, String action, Object... pairs) {
        Map<String, Object> arguments = args(pairs);
        arguments.put("action", action);
        Map<String, Object> params = args("name", group, "arguments", arguments);
        Map<String, Object> body = body(c, auth, request(1, "tools/call", params));
        return (Map<String, Object>) body.get("result");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> structured(Map<String, Object> result) {
        return (Map<String, Object>) result.get("structuredContent");
    }

    @Test
    public void cloudInsightsForwardsToBridgeWithRequestedInstance() {
        McpController c = new McpController(new FakeAdmin(), "secret", null, null, connStore());
        FakeCloud cloud = new FakeCloud();
        c.setCloudMonitorService(cloud);
        Map<String, Object> res = callTool(c, "Bearer secret", "cloud", "insights",
                "provider", "aliyun", "instanceId", "es-1");
        assertEquals(Boolean.FALSE, res.get("isError"));
        assertNotNull("扩展观测必须透传到桥", cloud.lastInsights);
        assertEquals("aliyun", cloud.lastInsights.getProvider());
        assertEquals("es-1", cloud.lastInsights.getInstanceId());
        String text = errorText(res);
        assertTrue("返回文本含实例 ID", text.contains("es-1"));
        assertTrue("返回文本含数据面", text.contains("indices"));

    }

    @Test
    public void cloudInsightsPagesOneSurfaceWhenSectionGiven() {
        McpController c = new McpController(new FakeAdmin(), "secret", null, null, connStore());
        FakeCloud cloud = new FakeCloud();
        c.setCloudMonitorService(cloud);
        Map<String, Object> res = callTool(c, "Bearer secret", "cloud", "insights",
                "provider", "tencent", "instanceId", "es-1",
                "section", "indices", "offset", 100, "limit", 100);
        assertEquals(Boolean.FALSE, res.get("isError"));
        assertEquals("indices", cloud.lastPageSection);
        assertEquals(100, cloud.lastPageOffset);
        assertEquals(100, cloud.lastPageLimit);
        String text = errorText(res);
        assertTrue("分页回包带偏移", text.contains("100"));
        assertTrue("分页回包带 hasMore", text.contains("hasMore"));
    }

    private String errorText(Map<String, Object> result) {
        return String.valueOf(((Map<?, ?>) ((List<?>) result.get("content")).get(0)).get("text"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> providerOf(Map<String, Object> data) {
        return (Map<String, Object>) ((List<?>) data.get("providers")).get(0);
    }

    private String issueKey(InMemoryMcpKeyStore store, String role, String connId, String... allowedTools) {
        return (String) store.create("cloud-tools", "tester", role, Arrays.asList(allowedTools),
                Collections.singletonList(connId), Collections.singletonList("read"), null,
                60, 100, 100, null).get("secret");
    }

    @Test
    public void cloudIsEighteenthReadOnlyGroupWithSixActions() throws Exception {
        assertEquals(18, McpController.GROUP_TOOL_NAMES.size());
        Map<String, String> actions = McpController.GROUP_ACTIONS.get("cloud");
        assertNotNull("云监控必须是第 18 个 action 组", actions);
        assertEquals("cloud_instances", actions.get("instances"));
        assertEquals("cloud_instance", actions.get("instance"));
        assertEquals("cloud_metrics_catalog", actions.get("metric_catalog"));
        assertEquals("cloud_metrics", actions.get("metrics"));
        assertEquals("cloud_metrics_batch", actions.get("metric_batch"));
        assertEquals("cloud_alarms", actions.get("alarms"));
        assertEquals("cloud_insights", actions.get("insights"));
        for (String tool : Arrays.asList("cloud_instances", "cloud_instance", "cloud_metrics_catalog", "cloud_metrics",
                "cloud_metrics_batch", "cloud_alarms", "cloud_insights")) {
            assertFalse(tool + " must be read-only", McpController.WRITE_TOOLS.contains(tool));
            assertFalse(tool + " must not be destructive", McpController.DESTRUCTIVE_TOOLS.contains(tool));
            assertFalse(tool + " must not be admin-only", McpController.ADMIN_ONLY_TOOLS.contains(tool));
        }

        McpController c = new McpController(new FakeAdmin(), "secret", null, null, connStore());
        c.setCloudMonitorService(new FakeCloud());
        Map<String, Object> listed = body(c, "Bearer secret", request(2, "tools/list", null));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> tools = (List<Map<String, Object>>) ((Map<?, ?>) listed.get("result")).get("tools");
        Map<String, Object> cloudTool = null;
        for (Map<String, Object> t : tools) if ("cloud".equals(t.get("name"))) cloudTool = t;
        assertNotNull("tools/list 必须暴露 es_cloud", cloudTool);
        @SuppressWarnings("unchecked")
        Map<String, Object> annotations = (Map<String, Object>) cloudTool.get("annotations");
        assertEquals(Boolean.TRUE, annotations.get("readOnlyHint"));
        @SuppressWarnings("unchecked")
        Map<String, Object> schema = (Map<String, Object>) cloudTool.get("inputSchema");
        @SuppressWarnings("unchecked")
        Map<String, Object> props = (Map<String, Object>) schema.get("properties");
        assertTrue("组面保留 action 枚举", String.valueOf(props.get("action")).contains("instances"));
    }

    @Test
    public void instancesDetailAndResourceShareTheMatchedInventory() {
        McpController c = new McpController(new FakeAdmin(), "secret", null, null, connStore());
        FakeCloud cloud = new FakeCloud();
        c.setCloudMonitorService(cloud);

        Map<String, Object> result = callTool(c, "Bearer secret", "cloud", "instances");
        assertEquals(Boolean.FALSE, result.get("isError"));
        Map<String, Object> data = structured(result);
        assertEquals(2, ((Number) data.get("totalInstances")).intValue());
        assertEquals(1, ((Number) data.get("linkedInstances")).intValue());
        assertTrue("MCP 必须拿到连接匹配事实", errorText(result).contains("conn-1"));
        assertEquals(2, ((List<?>) providerOf(data).get("instances")).size());

        Map<String, Object> detail = callTool(c, "Bearer secret", "cloud", "instance",
                "provider", "aliyun", "instanceId", "es-1");
        assertEquals(Boolean.FALSE, detail.get("isError"));
        assertTrue(String.valueOf(structured(detail)).contains("GREEN"));

        Map<String, Object> resource = body(c, "Bearer secret", request(3, "resources/read",
                args("uri", "esquerystudio://cloud/instances")));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> contents = (List<Map<String, Object>>) ((Map<?, ?>) resource.get("result")).get("contents");
        assertEquals(1, contents.size());
        assertTrue("resource 与工具同口径", String.valueOf(contents.get(0).get("text")).contains("prod-a"));
    }

    @Test
    public void catalogFiltersByKindAndQueryAndMetricsForwardWindowStatDimensions() {
        McpController c = new McpController(new FakeAdmin(), "secret", null, null, connStore());
        FakeCloud cloud = new FakeCloud();
        c.setCloudMonitorService(cloud);

        Map<String, Object> full = callTool(c, "Bearer secret", "cloud", "metric_catalog",
                "provider", "aliyun", "instanceId", "es-1");
        Map<String, Object> fullCat = structured(full);
        assertEquals("默认一次拉全目录", 2, ((Number) fullCat.get("returned")).intValue());
        assertEquals(0, ((Number) fullCat.get("offset")).intValue());
        assertNull("两项目录没有下一页", fullCat.get("nextOffset"));

        Map<String, Object> catalog = callTool(c, "Bearer secret", "cloud", "metric_catalog",
                "provider", "aliyun", "instanceId", "es-1", "kind", "node", "query", "disk", "limit", 1);
        assertEquals(Boolean.FALSE, catalog.get("isError"));
        Map<String, Object> cat = structured(catalog);
        assertEquals(1, ((Number) cat.get("returned")).intValue());
        assertEquals(2, ((Number) cat.get("total")).intValue());
        assertEquals(1, ((Number) cat.get("filtered")).intValue());
        @SuppressWarnings("unchecked")
        List<CloudMetricDef> kept = (List<CloudMetricDef>) cat.get("metrics");
        assertEquals(1, kept.size());
        assertEquals("NodeDiskUtilization", kept.get(0).getName());
        assertEquals("node", kept.get(0).getKind());

        Map<String, Object> page = callTool(c, "Bearer secret", "cloud", "metric_catalog",
                "provider", "aliyun", "instanceId", "es-1", "limit", 1, "offset", 1);
        Map<String, Object> pageCat = structured(page);
        assertEquals(1, ((Number) pageCat.get("offset")).intValue());
        assertEquals(1, ((Number) pageCat.get("returned")).intValue());
        @SuppressWarnings("unchecked")
        List<CloudMetricDef> pageRows = (List<CloudMetricDef>) pageCat.get("metrics");
        assertEquals("NodeDiskUtilization", pageRows.get(0).getName());

        Map<String, Object> metric = callTool(c, "Bearer secret", "cloud", "metrics",
                "provider", "aliyun", "instanceId", "es-1", "metric", "NodeDiskUtilization",
                "hours", 6, "period", 120, "stat", "max", "dimensions", args("nodeIP", "es-1-node-0"));
        assertEquals(Boolean.FALSE, metric.get("isError"));
        assertEquals("NodeDiskUtilization", cloud.metricName);
        assertEquals(6 * 3600_000L, cloud.metricTo - cloud.metricFrom);
        assertEquals(120, cloud.metricPeriod);
        assertEquals("max", cloud.metricStat);
        assertEquals("es-1-node-0", cloud.metricDims.get("nodeIP"));
        Object inner = structured(metric).get("result");
        assertTrue("时序结果按结构化返回", inner instanceof CloudMetricResult);
        CloudMetricResult series = (CloudMetricResult) inner;
        assertEquals(42.5, series.getSeries().get(0).getLast(), 0.001);
        assertTrue("原文 JSON 也带节点标签", errorText(metric).contains("es-1-node-0"));

        /* 官方控制台给到 14 天：MCP 也要能取到（hours 上限 336 + 大周期 86400）。 */
        callTool(c, "Bearer secret", "cloud", "metrics",
                "provider", "aliyun", "instanceId", "es-1", "metric", "ClusterQueryQPS",
                "hours", 336, "period", 3600, "stat", "avg");
        assertEquals(336 * 3600_000L, cloud.metricTo - cloud.metricFrom);
        assertEquals(3600, cloud.metricPeriod);

        /* 显式 fromMs/toMs 用于对齐控制台的任意时间窗。 */
        long from = 1_700_000_000_000L;
        long to = from + 7L * 24 * 3600_000L;
        callTool(c, "Bearer secret", "cloud", "metrics",
                "provider", "aliyun", "instanceId", "es-1", "metric", "ClusterQueryQPS",
                "fromMs", from, "toMs", to, "period", 900);
        assertEquals(from, cloud.metricFrom);
        assertEquals(to, cloud.metricTo);
        assertEquals(900, cloud.metricPeriod);
    }

    @Test
    public void batchAndAlarmsForwardRequestAndKeepKeyBoundary() {
        McpController c = new McpController(new FakeAdmin(), "secret", null, null, connStore());
        FakeCloud cloud = new FakeCloud();
        c.setCloudMonitorService(cloud);

        Map<String, Object> batch = callTool(c, "Bearer secret", "cloud", "metric_batch",
                "provider", "aliyun", "instanceId", "es-1", "metrics", "ClusterQueryQPS,NodeDiskUtilization",
                "hours", 3, "period", 120, "stat", "max", "dimensions", args("nodeIP", "node-9"));
        assertEquals(Boolean.FALSE, batch.get("isError"));
        Map<String, Object> batchData = structured(batch);
        assertEquals(2, ((Number) batchData.get("requested")).intValue());
        assertEquals(2, ((Number) batchData.get("okCount")).intValue());
        assertEquals(2, ((List<?>) batchData.get("results")).size());
        assertEquals(3 * 3600_000L, cloud.metricTo - cloud.metricFrom);
        assertEquals(120, cloud.metricPeriod);
        assertEquals("max", cloud.metricStat);
        assertEquals("node-9", cloud.metricDims.get("nodeIP"));

        Map<String, Object> alarms = callTool(c, "Bearer secret", "cloud", "alarms",
                "provider", "aliyun", "instanceId", "es-1", "hours", 12);
        assertEquals(Boolean.FALSE, alarms.get("isError"));
        Object alarmInner = structured(alarms).get("result");
        assertTrue("告警快照按结构化返回", alarmInner instanceof CloudAlarmSnapshot);
        CloudAlarmSnapshot snapshot = (CloudAlarmSnapshot) alarmInner;
        assertEquals(1, snapshot.getRules().size());
        assertEquals(1, snapshot.getActive().size());
        assertEquals(12, snapshot.getHours());
        assertTrue("告警必须带规则与触发事件", errorText(alarms).contains("ES_nodeCPU使用率"));

        InMemoryMcpKeyStore store = new InMemoryMcpKeyStore();
        String conn1Key = issueKey(store, "VIEWER", "conn-1", "cloud:alarms", "cloud:metric_batch");
        String conn2Key = issueKey(store, "VIEWER", "conn-2", "cloud:alarms", "cloud:metric_batch");
        McpController keyed = new McpController(new FakeAdmin(), "", new McpAccessService(store), null, connStore());
        keyed.setCloudMonitorService(new FakeCloud());
        Map<String, Object> allowed = callTool(keyed, "Bearer " + conn1Key, "cloud", "alarms",
                "provider", "aliyun", "instanceId", "es-1");
        assertEquals(Boolean.FALSE, allowed.get("isError"));
        Map<String, Object> allowedBatch = callTool(keyed, "Bearer " + conn1Key, "cloud", "metric_batch",
                "provider", "aliyun", "instanceId", "es-1", "metrics", "ClusterQueryQPS");
        assertEquals(Boolean.FALSE, allowedBatch.get("isError"));
        Map<String, Object> deniedAlarms = callTool(keyed, "Bearer " + conn2Key, "cloud", "alarms",
                "provider", "aliyun", "instanceId", "es-1");
        assertEquals(Boolean.TRUE, deniedAlarms.get("isError"));
        assertTrue(errorText(deniedAlarms).contains("未授权该云实例"));
        Map<String, Object> deniedBatch = callTool(keyed, "Bearer " + conn2Key, "cloud", "metric_batch",
                "provider", "aliyun", "instanceId", "es-1", "metrics", "ClusterQueryQPS");
        assertEquals(Boolean.TRUE, deniedBatch.get("isError"));
        assertTrue(errorText(deniedBatch).contains("未授权该云实例"));
    }

    @Test
    public void keyOnlySeesCloudInstancesMatchedToItsAuthorizedConnection() {
        InMemoryMcpKeyStore store = new InMemoryMcpKeyStore();
        String conn1Key = issueKey(store, "VIEWER", "conn-1",
                "cloud:instances", "cloud:instance", "cloud:metric_catalog", "cloud:metrics");
        String conn2Key = issueKey(store, "VIEWER", "conn-2",
                "cloud:instances", "cloud:instance", "cloud:metric_catalog", "cloud:metrics");
        McpController c = new McpController(new FakeAdmin(), "", new McpAccessService(store), null, connStore());
        c.setCloudMonitorService(new FakeCloud());

        Map<String, Object> visible = callTool(c, "Bearer " + conn1Key, "cloud", "instances");
        assertEquals(Boolean.FALSE, visible.get("isError"));
        Map<String, Object> data = structured(visible);
        assertEquals(1, ((Number) data.get("totalInstances")).intValue());
        assertEquals(1, ((Number) data.get("linkedInstances")).intValue());

        Map<String, Object> hidden = callTool(c, "Bearer " + conn2Key, "cloud", "instances");
        assertEquals(Boolean.FALSE, hidden.get("isError"));
        assertEquals(0, ((Number) structured(hidden).get("totalInstances")).intValue());

        Map<String, Object> denied = callTool(c, "Bearer " + conn2Key, "cloud", "instance",
                "provider", "aliyun", "instanceId", "es-1");
        assertEquals(Boolean.TRUE, denied.get("isError"));
        assertTrue("未授权实例必须拒绝，实际：" + errorText(denied),
                errorText(denied).contains("未授权该云实例"));

        Map<String, Object> allowed = callTool(c, "Bearer " + conn1Key, "cloud", "instance",
                "provider", "aliyun", "instanceId", "es-1");
        assertEquals(Boolean.FALSE, allowed.get("isError"));
    }
}
