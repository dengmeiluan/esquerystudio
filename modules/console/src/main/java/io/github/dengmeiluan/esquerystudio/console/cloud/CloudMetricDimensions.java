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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 维度过筛兜底：厂商 API 的 Dimensions 过滤在不同指标上并不总是一致（省略维度时可能返回全量），
 * 因此查询结果再按请求维度精确裁一次。两个约束：
 * <ul>
 *   <li>实例自动维度（clusterId/uInstanceId）不参与——服务端已注入，响应标签通常不回传；</li>
 *   <li>如果所有序列都没有该维度标签，则保持原样（厂商未回传标签时不能凭空清空结果）。</li>
 * </ul>
 */
final class CloudMetricDimensions {

    private CloudMetricDimensions() {
    }

    static void apply(CloudMetricResult result, Map<String, String> requested) {
        if (result == null || requested == null || requested.isEmpty()) return;
        Map<String, String> wanted = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : requested.entrySet()) {
            String key = e.getKey() == null ? "" : e.getKey().trim();
            String value = e.getValue();
            if (key.isEmpty() || value == null) continue;
            if ("clusterId".equalsIgnoreCase(key) || "uInstanceId".equalsIgnoreCase(key)) continue;
            wanted.put(key, value);
        }
        if (wanted.isEmpty()) return;
        List<CloudMetricResult.Series> all = result.getSeries();
        if (all == null || all.isEmpty()) return;
        boolean anyKnown = false;
        for (CloudMetricResult.Series series : all) {
            Map<String, String> tags = series.getTags();
            if (tags == null) continue;
            for (String key : wanted.keySet()) {
                if (tags.containsKey(key)) { anyKnown = true; break; }
            }
            if (anyKnown) break;
        }
        if (!anyKnown) return;

        List<CloudMetricResult.Series> kept = new ArrayList<>();
        for (CloudMetricResult.Series series : all) {
            Map<String, String> tags = series.getTags();
            boolean match = true;
            for (Map.Entry<String, String> w : wanted.entrySet()) {
                String actual = tags == null ? null : tags.get(w.getKey());
                if (actual == null || !actual.equals(w.getValue())) { match = false; break; }
            }
            if (match) kept.add(series);
        }
        result.setSeries(kept);
        if (kept.isEmpty()) {
            result.setMessage("所选维度在该时间窗无匹配序列");
        }
    }
}
