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

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** E-Mon 官方 7 分组的归属与粒度：UI 二级筛选的计数真源，任何指标都不许掉到未分组。 */
public class EmonOfficialGroupTest {

    private static final String[] GROUPS = {
            "cluster", "index", "node-resource", "node-network", "node-disk", "node-jvm", "thread-pool",
    };

    private static Map<String, Integer> counts() {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (String metric : AliyunEsCloudProvider.EMON_METRICS.keySet()) {
            String group = CloudMonitorService.emonGroupOf(metric);
            out.merge(group, 1, Integer::sum);
        }
        return out;
    }

    @Test
    public void everyEmonMetricFallsIntoOneOfSevenVendorGroups() {
        Map<String, Integer> counts = counts();
        assertThat(counts.keySet()).containsExactlyInAnyOrder(GROUPS);
        int sum = 0;
        for (String g : GROUPS) {
            Integer n = counts.get(g);
            assertThat(n).as("分组 " + g + " 不能为空或过小（UI 需至少 3 个可出图指标）").isNotNull().isGreaterThanOrEqualTo(3);
            sum += n;
        }
        assertThat(sum).isEqualTo(AliyunEsCloudProvider.EMON_METRICS.size());
    }

    @Test
    public void smallGroupsKeepTheirExactVendorCardinality() {
        Map<String, Integer> counts = counts();
        assertThat(counts.get("node-resource")).isEqualTo(3);
        assertThat(counts.get("node-network")).isEqualTo(5);
        assertThat(counts.get("thread-pool")).isEqualTo(6);
        assertThat(counts.get("node-jvm")).isEqualTo(9);
        assertThat(counts.get("node-disk")).isEqualTo(13);
    }

    @Test
    public void representativeMetricsLandInTheVendorGroup() {
        assertThat(CloudMonitorService.emonGroupOf("aliyunes.elasticsearch.cluster.stats.status")).isEqualTo("cluster");
        /* index.summary.* 是集群汇总（厂商「集群监控」大盘），不随 kind=index 移动 */
        assertThat(CloudMonitorService.emonGroupOf(
                "aliyunes.elasticsearch.index.summary.total.indexing.index_total_qps")).isEqualTo("cluster");
        assertThat(CloudMonitorService.emonGroupOf("aliyunes.elasticsearch.index.store.size.bytes")).isEqualTo("index");
        assertThat(CloudMonitorService.emonGroupOf("elasticsearch-server.search_total")).isEqualTo("index");
        assertThat(CloudMonitorService.emonGroupOf("elasticsearch-server.refresh_total")).isEqualTo("index");
        assertThat(CloudMonitorService.emonGroupOf("aliyunes.ecs.node_stats_process_cpu_percent_raw")).isEqualTo("node-resource");
        assertThat(CloudMonitorService.emonGroupOf("aliyunes.ecs.node_stats_networkin_rate")).isEqualTo("node-network");
        assertThat(CloudMonitorService.emonGroupOf("aliyunes.ecs.node_stats_tcp_established")).isEqualTo("node-network");
        assertThat(CloudMonitorService.emonGroupOf("aliyunes.ecs.node_stats_data_disk_io")).isEqualTo("node-disk");
        assertThat(CloudMonitorService.emonGroupOf("aliyunes.ecs.node_stats_system_disk_space_usage")).isEqualTo("node-disk");
        assertThat(CloudMonitorService.emonGroupOf(
                "aliyunes.elasticsearch.node.stats.jvm.mem.heap_used_percent")).isEqualTo("node-jvm");
        assertThat(CloudMonitorService.emonGroupOf(
                "aliyunes.elasticsearch.node.stats.thread_pool.search.queue")).isEqualTo("thread-pool");
        assertThat(CloudMonitorService.emonGroupOf("elasticsearch-server.task_execution_count")).isEqualTo("cluster");
    }

    @Test
    public void kindContractStaysUnchanged() {
        /* 分组是新增维度：kind 仍是既有的 cluster/node/index 三分，不能借分组改动旧契约。 */
        assertThat(CloudMonitorService.emonKindOf("aliyunes.elasticsearch.node.stats.jvm.mem.heap_used_percent"))
                .isEqualTo("node");
        assertThat(CloudMonitorService.emonKindOf("aliyunes.elasticsearch.index.store.size.bytes")).isEqualTo("index");
        assertThat(CloudMonitorService.emonKindOf("aliyunes.elasticsearch.cluster.stats.status")).isEqualTo("cluster");
        assertThat(CloudMonitorService.emonKindOf("elasticsearch-server.search_total")).isEqualTo("index");
    }
}
