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

import java.util.Arrays;
import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 目录分层按「实例信息能否自己补全维度」判定，而不是指标名字面语义。
 *
 * 背景（产线实测 2026-11-29）：腾讯实例 349 个指标里，uInstanceId 组 141 个能取到数；
 * 需要 hotwarm / nodeId+setid / datastream_name 的组一律空（实例要么没开冷热分离，
 * 要么根本不暴露 setid / 数据流枚举）。阿里同理：Index* 十个指标全靠 appId（账号侧枚举值），
 * 对用户就是「整组永远空白的图」。把这些组归进 index，会让默认首屏只剩空白。
 */
public class CloudMetricKindTest {

    @Test
    public void instanceScopedMetricsGroupBySemantics() {
        assertThat(TencentEsCloudProvider.kindOf("CpuUsageAvg", Arrays.asList("uInstanceId")))
                .isEqualTo("cluster");
        assertThat(TencentEsCloudProvider.kindOf("BulkRejectedCompletedPercent",
                Arrays.asList("uInstanceId"))).isEqualTo("cluster");
        assertThat(TencentEsCloudProvider.kindOf("ClusterNodeBulkSpeedSum",
                Arrays.asList("uInstanceId"))).isEqualTo("node");
        assertThat(TencentEsCloudProvider.kindOf("NodeCpuLoad1minAvg",
                Arrays.asList("uInstanceId"))).isEqualTo("node");
        /* uInstanceId 可达的 Index* 是控制台「索引」页主看板（实测全部出数），归 index。 */
        assertThat(TencentEsCloudProvider.kindOf("IndexTotalDif",
                Arrays.asList("uInstanceId"))).isEqualTo("index");
        assertThat(TencentEsCloudProvider.kindOf("IndexDocs",
                Arrays.asList("uInstanceId"))).isEqualTo("index");
        assertThat(TencentEsCloudProvider.kindOf("IndexSpeed",
                Arrays.asList("uInstanceId"))).isEqualTo("index");
    }

    @Test
    public void aliyunClusterScopedIndexNamesStayIndex() {
        /* IndexSearchQPS / IndexSearchDelayMax 声明 userId+clusterId，实例可达；
           而 IndexQueryQPS 族声明 userId+appId+indexName+region，只能进 app。 */
        assertThat(AliyunEsCloudProvider.kindOf("IndexSearchQPS",
                Arrays.asList("userId", "clusterId"))).isEqualTo("index");
        assertThat(AliyunEsCloudProvider.kindOf("IndexSearchDelayMax",
                Arrays.asList("userId", "clusterId"))).isEqualTo("index");
        assertThat(AliyunEsCloudProvider.kindOf("IndexQueryQPS",
                Arrays.asList("userId", "appId", "indexName", "region"))).isEqualTo("app");
        assertThat(AliyunEsCloudProvider.kindOf("ClusterIndexQPS",
                Arrays.asList("userId", "clusterId"))).isEqualTo("cluster");
    }

    @Test
    public void appIdAndVipGroupsStayClusterBecauseFactsResolveThem() {
        /* appid/vip/vport 由实例清单自动补全（rememberFacts），这些指标对用户可达。 */
        assertThat(TencentEsCloudProvider.kindOf("VipInByte",
                Arrays.asList("AppId", "uInstanceId", "vip", "vport"))).isEqualTo("cluster");
        assertThat(TencentEsCloudProvider.kindOf("CpuLoad1minAvg",
                Arrays.asList("appid", "uinstanceid"))).isEqualTo("cluster");
    }

    @Test
    public void tencentIndexNameMetricsGoToIndexNotApp() {
        /* 2026-11-30 更正：index_name 族实测可出数（cluster_name=实例ID），
           归入「索引指标」组；datastream 族（BackingIndex*，自治索引）仍归 app。 */
        assertThat(TencentEsCloudProvider.kindOf("IndexSearchQuerySpeedAvg",
                Arrays.asList("appid", "cluster_name", "datastream_name", "index_name"))).isEqualTo("index");
        assertThat(TencentEsCloudProvider.kindOf("IndexIndexSpeedAvg",
                Arrays.asList("appid", "cluster_name", "datastream_name", "index_name"))).isEqualTo("index");
        assertThat(TencentEsCloudProvider.kindOf("IndexStoreLast",
                Arrays.asList("appid", "cluster_name", "datastream_name", "index_name"))).isEqualTo("index");
        assertThat(TencentEsCloudProvider.kindOf("BackingIndexStoreSum",
                Arrays.asList("appid", "cluster_name", "datastream_name"))).isEqualTo("app");
    }

    @Test
    public void hotwarmAndNodeSetidGroupsGoToAppNotIndex() {
        /* 这两组在纯 SSD 实例上厂商侧就是空的，且维度值实例信息给不出——
           放 index 会让「索引指标」整组空白。归 app 并如实说明缺口。 */
        assertThat(TencentEsCloudProvider.kindOf("ForceMergeQueueHotwarmMax",
                Arrays.asList("appid", "hotwarm", "uinstanceid"))).isEqualTo("app");
        assertThat(TencentEsCloudProvider.kindOf("NodeBulkSpeed",
                Arrays.asList("appid", "hotwarm", "nodeId", "setid", "uInstanceId"))).isEqualTo("app");
    }

    @Test
    public void datastreamGroupsGoToAppNotIndex() {
        /* 自治索引族只有 datastream_name、没有 index_name → app；
           带 index_name 的（IndexStatus 等）是真正的逐索引指标（2026-11-30 实测出数）→ index。 */
        assertThat(TencentEsCloudProvider.kindOf("BackingMergesTotal",
                Arrays.asList("appid", "cluster_name", "datastream_name"))).isEqualTo("app");
        assertThat(TencentEsCloudProvider.kindOf("IndexStatus",
                Arrays.asList("appid", "cluster_name", "datastream_name", "index_name"))).isEqualTo("index");
    }

    @Test
    public void kibanaProcessMetricsAreNeitherClusterNorNode() {
        assertThat(TencentEsCloudProvider.kindOf("KibanaCpuUsage",
                Arrays.asList("appid", "clustername", "ip"))).isEqualTo("other");
        assertThat(TencentEsCloudProvider.kindOf("KibanaStatus",
                Arrays.asList("appid", "clustername", "ip"))).isEqualTo("other");
    }

    @Test
    public void unknownDimensionsNeverLandInIndex() {
        assertThat(TencentEsCloudProvider.kindOf("SomethingUndeclared", Collections.<String>emptyList()))
                .isEqualTo("app");
    }

    @Test
    public void vendorSecondTimestampsNormalizeToMillis() {
        /* 腾讯 GetMonitorData 回传秒；前端按毫秒绘图（否则整条曲线落在 1970）。 */
        assertThat(TencentEsCloudProvider.toEpochMs(1795829520L)).isEqualTo(1795829520000L);
        assertThat(TencentEsCloudProvider.toEpochMs(1795832940000L)).isEqualTo(1795832940000L);
        assertThat(TencentEsCloudProvider.toEpochMs(0L)).isZero();
    }
}
