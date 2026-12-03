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

import com.tencentcloudapi.monitor.v20180724.models.DataPoint;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 厂商口径对齐：周期/统计类型只落在目录声明范围内；阿里云实际统计类型以数据点回传为准。 */
public class CloudMetricFidelityTest {

    @Test
    public void normalizesVendorStatsInPriorityOrder() {
        assertThat(CloudMetricFidelity.normalizeStats(
                Arrays.asList("Maximum", "AVG", "last", "Sum", "Minimum")))
                .containsExactly("avg", "max", "min", "last", "sum");
        assertThat(CloudMetricFidelity.normalizeStat("Average")).isEqualTo("avg");
        assertThat(CloudMetricFidelity.normalizeStat("GreaterThan")).isEqualTo("greaterthan");
    }

    @Test
    public void choosePeriodStaysInsideVendorPeriodsAndPointBudget() {
        CloudMetricDef def = tencentDef(new int[]{60, 300, 3600, 86400}, "max");
        assertThat(CloudMetricFidelity.choosePeriod(def, 60, 3600_000L)).isEqualTo(60);
        assertThat(CloudMetricFidelity.choosePeriod(def, 30, 3600_000L)).isEqualTo(60);
        assertThat(CloudMetricFidelity.choosePeriod(def, 60, 30 * 3600_000L)).isEqualTo(300);
        assertThat(CloudMetricFidelity.choosePeriod(def, 60, 7 * 24 * 3600_000L)).isEqualTo(3600);

        CloudMetricDef no60 = tencentDef(new int[]{300, 3600, 86400}, "last");
        assertThat(CloudMetricFidelity.choosePeriod(no60, 60, 3600_000L)).isEqualTo(300);

        CloudMetricDef aliyun = new CloudMetricDef();
        aliyun.setPeriods("30,60,300");
        assertThat(CloudMetricFidelity.choosePeriod(aliyun, 30, 24 * 3600_000L)).isEqualTo(60);
        assertThat(CloudMetricFidelity.choosePeriod(aliyun, 60, 3600_000L)).isEqualTo(60);
        /* 阿里云目录封顶 300s：7d/14d 窗口选不出更大周期，必须靠调用方分段拉取补齐覆盖。 */
        assertThat(CloudMetricFidelity.choosePeriod(aliyun, 60, 7 * 24 * 3600_000L)).isEqualTo(300);
    }

    @Test
    public void aliyunLongWindowsArePagedByPointBudget() {
        /* 分段公式：每段 = 1440 / 预估序列数 个时间点。集群级单序列 300s → 每段 120 小时；
           7 天窗 = 2 段（不再被单次 1440 点截成最近 120 小时）。 */
        int period = 300;
        int series = 1;
        int pointsPerWindow = Math.max(1, CloudMetricFidelity.MAX_POINTS / series);
        long windowMs = pointsPerWindow * (long) period * 1000L;
        long week = 7L * 24 * 3600_000L;
        int windows = 0;
        for (long c = 0; c < week; c += windowMs) windows++;
        assertThat(windowMs).isEqualTo(120L * 3600_000L);
        assertThat(windows).isEqualTo(2);

        /* 节点指标一次回 N 条序列：预算均分后每段点数变少 → 段数变多，但每段点数×序列数仍 ≤ 1440。 */
        int nodes = 9;
        int nodePerWindow = Math.max(1, CloudMetricFidelity.MAX_POINTS / nodes);
        assertThat(nodePerWindow).isEqualTo(160);
        assertThat((long) nodePerWindow * nodes).isLessThanOrEqualTo(CloudMetricFidelity.MAX_POINTS);
        long nodeWindowMs = nodePerWindow * (long) period * 1000L;
        int nodeWindows = 0;
        for (long c = 0; c < week; c += nodeWindowMs) nodeWindows++;
        assertThat(nodeWindows).isEqualTo(13);
        assertThat(nodeWindows).isGreaterThan(windows);
    }

    @Test
    public void chooseStatNeverInventsUnsupportedVendorStat() {
        assertThat(CloudMetricFidelity.chooseStat(Collections.singletonList("max"), "avg")).isEqualTo("max");
        assertThat(CloudMetricFidelity.chooseStat(Arrays.asList("avg", "last"), "min")).isEqualTo("avg");
        assertThat(CloudMetricFidelity.chooseStat(Collections.<String>emptyList(), "min")).isEqualTo("min");
        assertThat(CloudMetricFidelity.chooseStat(Arrays.asList("last", "sum"), "max")).isEqualTo("last");
    }

    @Test
    public void aliyunAvailableStatsComeFromDatapointsNotTheRequest() {
        List<Map<String, Object>> avgOnly = new ArrayList<>();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("timestamp", 1L);
        row.put("clusterId", "es-1");
        row.put("nodeIP", "node-a");
        row.put("Average", 4.2);
        avgOnly.add(row);

        assertThat(AliyunEsCloudProvider.availableStats(avgOnly)).containsExactly("avg");
        assertThat(AliyunEsCloudProvider.parseSeries(avgOnly, "max")).isEmpty();
        List<CloudMetricResult.Series> series = AliyunEsCloudProvider.parseSeries(avgOnly, "avg");
        assertThat(series).hasSize(1);
        assertThat(series.get(0).getTags()).containsEntry("nodeIP", "node-a")
                .doesNotContainKey("clusterId").doesNotContainKey("Average");

        row.put("Maximum", 9.9);
        assertThat(AliyunEsCloudProvider.availableStats(avgOnly)).containsExactly("avg", "max");
        assertThat(AliyunEsCloudProvider.parseSeries(avgOnly, "max").get(0)
                .getPoints().get(0).getValue()).isEqualTo(9.9);
    }

    @Test
    public void tencentStatArrayFallsBackToValues() {
        DataPoint dp = new DataPoint();
        dp.setTimestamps(new Long[]{1L, 2L});
        dp.setValues(new Float[]{3f, 4f});
        assertThat(TencentEsCloudProvider.statValues(dp, "max")).isEqualTo(dp.getValues());
        assertThat(TencentEsCloudProvider.statValues(dp, "avg")).isEqualTo(dp.getValues());
        dp.setMaxValues(new Float[]{5f, 6f});
        dp.setAvgValues(new Float[]{1.5f, 2.5f});
        dp.setMinValues(new Float[]{0.5f, 0.6f});
        assertThat(TencentEsCloudProvider.statValues(dp, "max")).isEqualTo(dp.getMaxValues());
        assertThat(TencentEsCloudProvider.statValues(dp, "avg")).isEqualTo(dp.getAvgValues());
        assertThat(TencentEsCloudProvider.statValues(dp, "min")).isEqualTo(dp.getMinValues());
        assertThat(TencentEsCloudProvider.statValues(dp, "last")).isEqualTo(dp.getValues());
    }

    @Test
    public void dimensionGroupsShowRequiredCombinations() {
        CloudMetricDef def = new CloudMetricDef();
        def.setDimensions(Arrays.asList("uInstanceId", "appid", "hotwarm"));
        def.setDimensionGroups(Arrays.asList(
                new ArrayList<>(Collections.singletonList("uInstanceId")),
                new ArrayList<>(Arrays.asList("appid", "hotwarm", "uinstanceid"))));
        assertThat(TencentEsCloudProvider.dimensionGroupsText(def))
                .isEqualTo("uInstanceId / appid+hotwarm+uinstanceid");
        assertThat(TencentEsCloudProvider.coversAnyGroup(def,
                new LinkedHashSet<>(Collections.singletonList("uinstanceid")))).isTrue();
        assertThat(TencentEsCloudProvider.coversAnyGroup(def,
                new LinkedHashSet<>(Arrays.asList("appid", "hotwarm", "uInstanceId")))).isTrue();
        assertThat(TencentEsCloudProvider.coversAnyGroup(def,
                new LinkedHashSet<>(Collections.singletonList("appid")))).isFalse();
    }

    private static CloudMetricDef tencentDef(int[] periods, String stat) {
        CloudMetricDef def = new CloudMetricDef();
        List<CloudMetricPeriod> options = new ArrayList<>();
        for (int p : periods) {
            options.add(new CloudMetricPeriod(p, Collections.singletonList(stat)));
        }
        def.setPeriodOptions(options);
        def.setStats(Collections.singletonList(stat));
        return def;
    }
}
