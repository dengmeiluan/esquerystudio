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
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 云资产盘点/匹配/缓存/部分失败语义（不联网；真实云口径由官方 SDK 探针单独验证）。 */
public class CloudMonitorServiceTest {

    @Test
    public void matchPrefersEndpointThenInstanceIdThenName() {
        CloudInstance aliyun = instance("aliyun", "es-cn-1", "prd-es", "es-cn-1.elasticsearch.aliyuncs.com");
        List<Map<String, Object>> conns = Arrays.asList(
                conn("c-name", "prd-es", "10.0.0.9"),
                conn("c-id", "other", "https://es-cn-1.private:9200"),
                conn("c-endpoint", "prod", "es-cn-1.elasticsearch.aliyuncs.com"));
        Map<String, Object> link = CloudMonitorService.match(aliyun, conns);
        assertThat(link).isNotNull();
        assertThat(link.get("connId")).isEqualTo("c-endpoint");
        assertThat(link.get("matchedBy")).isEqualTo("endpoint");

        CloudInstance byId = instance("aliyun", "es-cn-2", "another", "es-cn-2.elasticsearch.aliyuncs.com");
        Map<String, Object> idLink = CloudMonitorService.match(byId,
                Collections.singletonList(conn("c2", "whatever", "https://es-cn-2.private:9200")));
        assertThat(idLink).isNotNull();
        assertThat(idLink.get("matchedBy")).isEqualTo("instanceId");

        CloudInstance byName = instance("tencent", "es-abc", "uat-es-tx", "10.1.1.1");
        Map<String, Object> nameLink = CloudMonitorService.match(byName,
                Collections.singletonList(conn("c3", "UAT-ES-TX", "10.9.9.9")));
        assertThat(nameLink).isNotNull();
        assertThat(nameLink.get("matchedBy")).isEqualTo("name");

        assertThat(CloudMonitorService.match(byName, Collections.singletonList(conn("c4", "nope", "10.2.2.2"))))
                .isNull();
    }

    @Test
    public void overviewMergesProvidersAndLinksVisibleConnections() {
        FakeProvider ali = new FakeProvider("aliyun", true);
        ali.instances.add(instance("aliyun", "es-cn-1", "prd-es", "es-cn-1.elasticsearch.aliyuncs.com"));
        FakeProvider tc = new FakeProvider("tencent", true);
        tc.instances.add(instance("tencent", "es-tx-1", "uat-es-tx", "10.69.8.156"));

        CloudMonitorService service = new CloudMonitorService(new ESQueryStudioCloudProperties(), null,
                Arrays.<CloudEsProvider>asList(ali, tc));
        List<Map<String, Object>> conns = Arrays.asList(
                conn("c1", "prd-general", "es-cn-1.elasticsearch.aliyuncs.com"),
                conn("c2", "uat2-es-tx", "10.69.8.156"));

        Map<String, Object> out = service.overview(false, conns);
        assertThat(out.get("totalInstances")).isEqualTo(2);
        assertThat(out.get("linkedInstances")).isEqualTo(2);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> provs = (List<Map<String, Object>>) out.get("providers");
        assertThat(provs).hasSize(2);
        assertThat(provs.get(0).get("id")).isEqualTo("aliyun");
        @SuppressWarnings("unchecked")
        List<CloudInstance> aliInstances = (List<CloudInstance>) provs.get(0).get("instances");
        assertThat(aliInstances.get(0).getLink().get("connId")).isEqualTo("c1");
        @SuppressWarnings("unchecked")
        List<CloudInstance> tcInstances = (List<CloudInstance>) provs.get(1).get("instances");
        assertThat(tcInstances.get(0).getLink().get("connId")).isEqualTo("c2");
    }

    @Test
    public void overviewPartialFailureKeepsTheOtherProvider() {
        FakeProvider fail = new FakeProvider("aliyun", true);
        fail.fail = true;
        FakeProvider ok = new FakeProvider("tencent", true);
        ok.instances.add(instance("tencent", "es-tx-1", "qa", "10.0.0.1"));

        CloudMonitorService service = new CloudMonitorService(new ESQueryStudioCloudProperties(), null,
                Arrays.<CloudEsProvider>asList(fail, ok));
        Map<String, Object> out = service.overview(false, Collections.<Map<String, Object>>emptyList());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> provs = (List<Map<String, Object>>) out.get("providers");
        assertThat(provs.get(0).get("ok")).isEqualTo(false);
        assertThat(String.valueOf(provs.get(0).get("error"))).contains("boom");
        assertThat(provs.get(1).get("ok")).isEqualTo(true);
        @SuppressWarnings("unchecked")
        List<CloudInstance> instances = (List<CloudInstance>) provs.get(1).get("instances");
        assertThat(instances).hasSize(1);
    }

    @Test
    public void staleSnapshotIsKeptWhenRefreshFails() {
        FakeProvider p = new FakeProvider("aliyun", true);
        p.instances.add(instance("aliyun", "es-cn-1", "prd", "es-cn-1.elasticsearch.aliyuncs.com"));
        CloudMonitorService service = new CloudMonitorService(new ESQueryStudioCloudProperties(), null,
                Collections.<CloudEsProvider>singletonList(p));
        service.overview(false, Collections.<Map<String, Object>>emptyList());
        p.fail = true;
        Map<String, Object> out = service.overview(true, Collections.<Map<String, Object>>emptyList());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> provs = (List<Map<String, Object>>) out.get("providers");
        assertThat(provs.get(0).get("ok")).isEqualTo(false);
        assertThat(provs.get(0).get("stale")).isEqualTo(true);
        @SuppressWarnings("unchecked")
        List<CloudInstance> instances = (List<CloudInstance>) provs.get(0).get("instances");
        assertThat(instances).hasSize(1);
    }

    @Test
    public void unconfiguredProviderIsNotCalledAndShowsHint() {
        FakeProvider p = new FakeProvider("aliyun", false);
        CloudMonitorService service = new CloudMonitorService(new ESQueryStudioCloudProperties(), null,
                Collections.<CloudEsProvider>singletonList(p));
        Map<String, Object> out = service.overview(false, Collections.<Map<String, Object>>emptyList());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> provs = (List<Map<String, Object>>) out.get("providers");
        assertThat(provs.get(0).get("configured")).isEqualTo(false);
        assertThat(p.calls).isZero();
        assertThat(String.valueOf(provs.get(0).get("error"))).contains("AK/SK");
    }

    @Test
    public void cacheHonorsTtlAndForceRefresh() {
        FakeProvider p = new FakeProvider("aliyun", true);
        p.instances.add(instance("aliyun", "es-cn-1", "prd", "es-cn-1.elasticsearch.aliyuncs.com"));
        ESQueryStudioCloudProperties props = new ESQueryStudioCloudProperties();
        props.setCacheTtlMs(60_000L);
        CloudMonitorService service = new CloudMonitorService(props, null,
                Collections.<CloudEsProvider>singletonList(p));
        service.overview(false, Collections.<Map<String, Object>>emptyList());
        service.overview(false, Collections.<Map<String, Object>>emptyList());
        assertThat(p.calls).isEqualTo(1);
        service.overview(true, Collections.<Map<String, Object>>emptyList());
        assertThat(p.calls).isEqualTo(2);
    }

    @Test
    public void detailCacheReusesFactsButNeverLeaksAnotherCallersLink() throws Exception {
        FakeProvider p = new FakeProvider("aliyun", true);
        p.instances.add(instance("aliyun", "es-cn-1", "prd", "es-cn-1.elasticsearch.aliyuncs.com"));
        ESQueryStudioCloudProperties props = new ESQueryStudioCloudProperties();
        props.setMetricCacheMs(60_000L);
        CloudMonitorService service = new CloudMonitorService(props, null,
                Collections.<CloudEsProvider>singletonList(p));
        List<Map<String, Object>> alice = Collections.singletonList(conn("c-a", "alice-conn",
                "es-cn-1.elasticsearch.aliyuncs.com"));
        List<Map<String, Object>> bob = Collections.<Map<String, Object>>emptyList();

        Map<String, Object> first = service.detail("aliyun", "es-cn-1", alice);
        CloudInstanceDetail d1 = (CloudInstanceDetail) first.get("detail");
        assertThat(d1.getInstance().getLink()).isNotNull();
        assertThat(p.detailCalls).isEqualTo(1);

        Map<String, Object> second = service.detail("aliyun", "es-cn-1", bob);
        CloudInstanceDetail d2 = (CloudInstanceDetail) second.get("detail");
        /* 命中缓存只省云调用，不省权限判定：B 看不到 A 的连接。 */
        assertThat(p.detailCalls).isEqualTo(1);
        assertThat(d2.getInstance().getLink()).isNull();
        /* 第一次的响应对象也不能被后续调用改掉 */
        assertThat(d1.getInstance().getLink()).isNotNull();
    }

    @Test
    public void metricCacheServesRepeatsWithinTtlAndSkipsOnZero() throws Exception {
        FakeProvider p = new FakeProvider("aliyun", true);
        p.instances.add(instance("aliyun", "es-cn-1", "prd", "es-cn-1.elasticsearch.aliyuncs.com"));
        CloudMetricDef def = new CloudMetricDef();
        def.setProvider("aliyun");
        def.setName("ClusterQueryQPS");
        def.setLabel("集群 QPS");
        def.setKind("cluster");
        def.setInstanceScoped(true);
        p.metrics.add(def);
        ESQueryStudioCloudProperties props = new ESQueryStudioCloudProperties();
        props.setMetricCacheMs(60_000L);
        CloudMonitorService service = new CloudMonitorService(props, null,
                Collections.<CloudEsProvider>singletonList(p));
        Map<String, String> dims = new LinkedHashMap<>();
        dims.put("clusterId", "es-cn-1");

        service.metric("aliyun", "es-cn-1", "ClusterQueryQPS", 1000L, 61_000L, 60, "avg", dims);
        service.metric("aliyun", "es-cn-1", "ClusterQueryQPS", 1000L, 61_000L, 60, "avg", dims);
        assertThat(p.queryCalls).isEqualTo(1);

        /* 任何一个键维度变化都必须重新打云 API，不能把不同统计/周期/时间窗当成同一条。 */
        service.metric("aliyun", "es-cn-1", "ClusterQueryQPS", 1000L, 61_000L, 60, "max", dims);
        service.metric("aliyun", "es-cn-1", "ClusterQueryQPS", 1000L, 61_000L, 300, "avg", dims);
        service.metric("aliyun", "es-cn-1", "ClusterQueryQPS", 2000L, 62_000L, 60, "avg", dims);
        assertThat(p.queryCalls).isEqualTo(4);

        props.setMetricCacheMs(0L);
        service.metric("aliyun", "es-cn-1", "ClusterQueryQPS", 1000L, 61_000L, 60, "avg", dims);
        service.metric("aliyun", "es-cn-1", "ClusterQueryQPS", 1000L, 61_000L, 60, "avg", dims);
        assertThat(p.queryCalls).isEqualTo(6);
    }

    @Test
    public void metricCatalogAndQueryPassThrough() throws Exception {
        FakeProvider p = new FakeProvider("aliyun", true);
        p.instances.add(instance("aliyun", "es-cn-1", "prd", "es-cn-1.elasticsearch.aliyuncs.com"));
        CloudMetricDef def = new CloudMetricDef();
        def.setProvider("aliyun");
        def.setName("ClusterQueryQPS");
        def.setLabel("集群 QPS");
        def.setUnit("count/s");
        def.setKind("cluster");
        def.setInstanceScoped(true);
        p.metrics.add(def);
        CloudMonitorService service = new CloudMonitorService(new ESQueryStudioCloudProperties(), null,
                Collections.<CloudEsProvider>singletonList(p));

        Map<String, Object> catalog = service.metricCatalog("aliyun", "es-cn-1");
        assertThat(catalog.get("total")).isEqualTo(1);
        CloudMetricResult result = service.metric("aliyun", "es-cn-1", "ClusterQueryQPS",
                System.currentTimeMillis() - 60_000L, System.currentTimeMillis(), 60, "avg",
                Collections.singletonMap("nodeIP", "n1"));
        assertThat(result.getMetric()).isEqualTo("ClusterQueryQPS");
        assertThat(result.getProvider()).isEqualTo("aliyun");
        assertThat(p.lastDims).containsEntry("nodeIP", "n1");
    }

    @Test
    public void linksAreRecomputedPerCallerWithoutMutatingCache() {
        FakeProvider p = new FakeProvider("aliyun", true);
        p.instances.add(instance("aliyun", "es-cn-1", "prd", "es-cn-1.elasticsearch.aliyuncs.com"));
        CloudMonitorService service = new CloudMonitorService(new ESQueryStudioCloudProperties(), null,
                Collections.<CloudEsProvider>singletonList(p));
        List<Map<String, Object>> adminConns = Collections.singletonList(
                conn("c1", "prd", "es-cn-1.elasticsearch.aliyuncs.com"));
        Map<String, Object> first = service.overview(false, adminConns);
        assertThat(firstInstanceLink(first)).isNotNull();
        Map<String, Object> restricted = service.overview(false, Collections.<Map<String, Object>>emptyList());
        assertThat(firstInstanceLink(restricted)).isNull();
        Map<String, Object> again = service.overview(false, adminConns);
        assertThat(firstInstanceLink(again)).isNotNull();
    }

    private static Map<String, Object> firstInstanceLink(Map<String, Object> overview) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> provs = (List<Map<String, Object>>) overview.get("providers");
        @SuppressWarnings("unchecked")
        List<CloudInstance> instances = (List<CloudInstance>) provs.get(0).get("instances");
        return instances.isEmpty() ? null : instances.get(0).getLink();
    }

    @Test
    public void unknownProviderIsRejected() {
        CloudMonitorService service = new CloudMonitorService(new ESQueryStudioCloudProperties(), null,
                Collections.<CloudEsProvider>emptyList());
        assertThatThrownBy(() -> service.detail("aws", "x", Collections.<Map<String, Object>>emptyList()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("未知云厂商");
    }

    private static CloudInstance instance(String provider, String id, String name, String endpoint) {
        CloudInstance ci = new CloudInstance();
        ci.setProvider(provider);
        ci.setInstanceId(id);
        ci.setName(name);
        ci.setEndpoint(endpoint);
        ci.setStatus("active");
        ci.setStatusText("运行中");
        ci.setVersion("7.10.1");
        ci.setRegion("cn-shanghai");
        ci.setNodeCount(3);
        return ci;
    }

    private static Map<String, Object> conn(String id, String name, String host) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", id);
        out.put("name", name);
        out.put("host", host);
        return out;
    }

    private static final class FakeProvider implements CloudEsProvider {
        final String id;
        final boolean configured;
        final List<CloudInstance> instances = new ArrayList<>();
        final List<CloudMetricDef> metrics = new ArrayList<>();
        boolean fail;
        int calls;
        int queryCalls;
        int detailCalls;
        Map<String, String> lastDims;

        FakeProvider(String id, boolean configured) {
            this.id = id;
            this.configured = configured;
        }

        @Override public String id() { return id; }
        @Override public String label() { return id; }
        @Override public boolean enabled() { return true; }
        @Override public boolean configured() { return configured; }
        @Override public String configHint() { return configured ? null : "未配置 AK/SK"; }
        @Override public List<String> regions() { return Collections.singletonList("r1"); }

        @Override public ListResult listInstances() throws CloudProviderException {
            calls++;
            if (fail) throw new CloudProviderException(id, id + " boom");
            return new ListResult(new ArrayList<>(instances), Collections.<String>emptyList());
        }

        @Override public CloudInstanceDetail detail(String instanceId) {
            detailCalls++;
            CloudInstanceDetail d = new CloudInstanceDetail();
            d.setInstance(instances.isEmpty() ? null : instances.get(0));
            return d;
        }

        @Override public List<CloudMetricDef> metricCatalog() {
            return new ArrayList<>(metrics);
        }

        @Override public CloudMetricResult queryMetric(String instanceId, String metric, long fromMs, long toMs,
                                                       int periodSeconds, String stat, Map<String, String> dims) {
            lastDims = dims;
            queryCalls++;
            CloudMetricResult r = new CloudMetricResult();
            r.setProvider(id);
            r.setInstanceId(instanceId);
            r.setMetric(metric);
            r.setStat(stat == null ? "avg" : stat);
            return r;
        }

        CloudAlarmSnapshot alarmSnapshot;
        int alarmHours = -1;

        @Override public CloudAlarmSnapshot alarms(String instanceId, int hours) throws CloudProviderException {
            alarmHours = hours;
            if (alarmSnapshot != null) return alarmSnapshot;
            return CloudEsProvider.super.alarms(instanceId, hours);
        }

        CloudInsightSnapshot insightSnapshot;

        @Override public CloudInsightSnapshot insights(String instanceId) throws CloudProviderException {
            if (insightSnapshot != null) return insightSnapshot;
            return CloudEsProvider.super.insights(instanceId);
        }

        @Override public void close() { }
    }

    @Test
    public void alarmsDelegateToProviderWithRequestedWindow() {
        FakeProvider p = new FakeProvider("aliyun", true);
        CloudAlarmSnapshot snap = new CloudAlarmSnapshot("aliyun", "es-cn-1", 48);
        CloudAlarmRule rule = new CloudAlarmRule();
        rule.setId("rule-1");
        rule.setName("CPU");
        snap.getRules().add(rule);
        p.alarmSnapshot = snap;
        CloudMonitorService service = new CloudMonitorService(new ESQueryStudioCloudProperties(), null,
                Collections.<CloudEsProvider>singletonList(p));

        try {
            assertThat(service.alarms("aliyun", "es-cn-1", 48)).isSameAs(snap);
        } catch (CloudProviderException e) {
            throw new AssertionError(e);
        }
        assertThat(p.alarmHours).isEqualTo(48);
        assertThat(snap.getRules()).hasSize(1);

        assertThatThrownBy(() -> service.alarms("unknown", "es-cn-1", 24))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("未知云厂商");
        FakeProvider unconfigured = new FakeProvider("tencent", false);
        CloudMonitorService service2 = new CloudMonitorService(new ESQueryStudioCloudProperties(), null,
                Collections.<CloudEsProvider>singletonList(unconfigured));
        assertThatThrownBy(() -> service2.alarms("tencent", "es-tx-1", 24))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("未配置");
    }

    /** 只为 list() 提供数据的 ConnStore 替身：其余方法不会在云匹配路径被调用。 */
    @SuppressWarnings("unused")
    private static ConnStore connStore(List<Map<String, Object>> rows) {
        return (ConnStore) Proxy.newProxyInstance(ConnStore.class.getClassLoader(),
                new Class<?>[]{ConnStore.class}, (proxy, method, args) -> {
                    if ("list".equals(method.getName())) return rows;
                    Class<?> rt = method.getReturnType();
                    if (rt == boolean.class) return false;
                    if (rt == int.class) return 0;
                    if (rt.isPrimitive()) return 0;
                    return null;
                });
    }

    @Test
    public void insightPagingFieldsSerializeForTheUi() throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        CloudInsightSnapshot.Section sec = new CloudInsightSnapshot.Section();
        sec.setKey("indices");
        sec.setLabel("索引清单");
        java.util.List<java.util.Map<String, Object>> rows = new java.util.ArrayList<>();
        java.util.Map<String, Object> row = new java.util.LinkedHashMap<>();
        row.put("name", "a");
        rows.add(row);
        sec.rows(rows, 525, 100);

        String json = mapper.writeValueAsString(sec);
        // 前端靠 offset/hasMore 决定要不要继续翻页：必须是可读属性，不能是普通方法。
        assertThat(json).contains("\"offset\":100");
        assertThat(json).contains("\"hasMore\":true");
        assertThat(sec.isHasMore()).isTrue();

        // 最后一页：offset 524 + 1 行 = 525，正好取满
        sec.rows(rows, 525, 524);
        assertThat(mapper.writeValueAsString(sec)).contains("\"hasMore\":false");

        // 厂商不给总数（total=-1）时按满页信号判断。
        CloudInsightSnapshot.Section unknown = new CloudInsightSnapshot.Section();
        unknown.rows(rows, -1, 0);
        assertThat(unknown.isHasMore()).isFalse();
        unknown.setMore(true);
        assertThat(unknown.isHasMore()).isTrue();
    }

    @Test
    public void insightStateSerializesLowercaseForTheUi() throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        CloudInsightSnapshot snap = new CloudInsightSnapshot();
        snap.setProvider("aliyun");
        snap.setInstanceId("es-1");
        snap.setGeneratedAt(1L);
        snap.section("indices", "索引清单").setState(CloudInsightSnapshot.State.DATA);
        snap.section("emonDashboards", "E-Mon 监控大盘").setState(CloudInsightSnapshot.State.UNAVAILABLE);
        String json = mapper.writeValueAsString(snap);
        assertThat(json).contains("\"state\":\"data\"");
        assertThat(json).contains("\"state\":\"unavailable\"");
        assertThat(json).doesNotContain("\"state\":\"DATA\"");
        assertThat(json).doesNotContain("\"state\":\"UNAVAILABLE\"");
    }

    @Test
    public void insightsReportEachSectionStateAndRequireConfiguredProvider() {
        FakeProvider p = new FakeProvider("aliyun", true);
        CloudInsightSnapshot snap = new CloudInsightSnapshot();
        snap.setProvider("aliyun");
        snap.setInstanceId("es-1");
        snap.setGeneratedAt(1L);
        CloudInsightSnapshot.Section idx = snap.section("indices", "索引清单");
        java.util.Map<String, Object> row = new java.util.LinkedHashMap<>();
        row.put("name", "orders");
        row.put("health", "green");
        java.util.List<java.util.Map<String, Object>> rows = new java.util.ArrayList<>();
        rows.add(row);
        idx.setRows(rows);
        idx.setTotal(1);
        idx.setState(CloudInsightSnapshot.State.DATA);
        CloudInsightSnapshot.Section emon = snap.section("emonDashboards", "E-Mon 监控大盘");
        emon.setState(CloudInsightSnapshot.State.UNAVAILABLE);
        emon.setNote("该实例未开通 E-Mon");
        p.insightSnapshot = snap;

        CloudMonitorService service = new CloudMonitorService(new ESQueryStudioCloudProperties(), null,
                Collections.<CloudEsProvider>singletonList(p));
        try {
            CloudInsightSnapshot got = service.insights("aliyun", "es-1");
            assertThat(got).isSameAs(snap);
            assertThat(got.getSections()).hasSize(2);
            assertThat(got.getSections().get(0).getState()).isEqualTo(CloudInsightSnapshot.State.DATA);
            assertThat(got.getSections().get(0).getRows().get(0).get("name")).isEqualTo("orders");
            assertThat(got.getSections().get(1).getState()).isEqualTo(CloudInsightSnapshot.State.UNAVAILABLE);
        } catch (CloudProviderException e) {
            throw new AssertionError(e);
        }

        FakeProvider unconfigured = new FakeProvider("tencent", false);
        CloudMonitorService service2 = new CloudMonitorService(new ESQueryStudioCloudProperties(), null,
                Collections.<CloudEsProvider>singletonList(unconfigured));
        assertThatThrownBy(() -> service2.insights("tencent", "es-1"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service.insights("unknown", "es-1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("未知云厂商");
    }

}
