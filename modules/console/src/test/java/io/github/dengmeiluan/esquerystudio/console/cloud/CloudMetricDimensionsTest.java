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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/** 云指标结果按请求维度精确裁切（厂商 Dimensions 过滤的兜底）。 */
public class CloudMetricDimensionsTest {

    private static CloudMetricResult.Series series(String node, String index, String device) {
        CloudMetricResult.Series s = new CloudMetricResult.Series();
        Map<String, String> tags = new LinkedHashMap<>();
        if (node != null) tags.put("nodeIP", node);
        if (index != null) tags.put("index_name", index);
        if (device != null) tags.put("device", device);
        s.setTags(tags);
        s.setPoints(new ArrayList<>(Collections.singletonList(new CloudMetricResult.Point(1L, 1.0))));
        return s;
    }

    private static CloudMetricResult result(CloudMetricResult.Series... series) {
        CloudMetricResult r = new CloudMetricResult();
        r.setMetric("NodeCPUUtilization");
        r.setSeries(new ArrayList<>(Arrays.asList(series)));
        return r;
    }

    private static Map<String, String> dims(Object... pairs) {
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) out.put(String.valueOf(pairs[i]), String.valueOf(pairs[i + 1]));
        return out;
    }

    @Test
    public void filtersToExactNodeWhenProviderReturnsAllNodes() {
        CloudMetricResult r = result(
                series("node-a", "orders", "ssd"),
                series("node-b", "orders", "ssd"),
                series("node-a", "users", "ssd"));
        CloudMetricDimensions.apply(r, dims("nodeIP", "node-a"));
        assertEquals(2, r.getSeries().size());
        for (CloudMetricResult.Series s : r.getSeries()) assertEquals("node-a", s.getTags().get("nodeIP"));
    }

    @Test
    public void combinesAllRequestedDimensions() {
        CloudMetricResult r = result(
                series("node-a", "orders", "ssd"),
                series("node-a", "users", "ssd"),
                series("node-b", "orders", "sata"));
        CloudMetricDimensions.apply(r, dims("nodeIP", "node-a", "index_name", "orders"));
        assertEquals(1, r.getSeries().size());
        assertEquals("ssd", r.getSeries().get(0).getTags().get("device"));
    }

    @Test
    public void autoInstanceDimensionDoesNotFilterEverythingOut() {
        CloudMetricResult r = result(series("node-a", null, null));
        CloudMetricDimensions.apply(r, dims("clusterId", "es-1", "uInstanceId", "es-1"));
        assertEquals(1, r.getSeries().size());
    }

    @Test
    public void filtersByUserIdDimensionWhenPresent() {
        CloudMetricResult.Series a = series("node-a", null, null);
        a.getTags().put("userId", "u-1");
        CloudMetricResult.Series b = series("node-a", null, null);
        b.getTags().put("userId", "u-2");
        CloudMetricResult r = result(a, b);
        CloudMetricDimensions.apply(r, dims("userId", "u-2"));
        assertEquals(1, r.getSeries().size());
        assertEquals("u-2", r.getSeries().get(0).getTags().get("userId"));
    }

    @Test
    public void unknownTagInResponseLeavesSeriesUntouched() {
        CloudMetricResult r = result(series("node-a", null, null));
        CloudMetricDimensions.apply(r, dims("appid", "123"));
        assertEquals(1, r.getSeries().size());
        assertNull(r.getMessage());
    }

    @Test
    public void noMatchProducesExplicitMessage() {
        CloudMetricResult r = result(series("node-a", null, null));
        CloudMetricDimensions.apply(r, dims("nodeIP", "node-z"));
        assertTrue(r.getSeries().isEmpty());
        assertEquals("所选维度在该时间窗无匹配序列", r.getMessage());
    }
}
