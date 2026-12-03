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

import java.util.List;
import java.util.Map;

/** Collected cluster metrics series (console scheduler writes these). */
public interface McpMonitorMetricsStore {

    List<Map<String, Object>> search(String connId, String clusterUuid, String scope,
                                     int size, int from, Long fromMs, Long toMs);

    List<Map<String, Object>> searchAgg(String connId, String clusterUuid, String scope,
                                        Long fromMs, Long toMs, String interval, String agg);

    /**
     * Per-index time series（每个索引的查询 QPS / 写入 TPS / 延迟 / 存储）。
     * 数据来自各连接自身的 {@code /_stats} 计数差分——云厂商都不上报 per-index 时序。
     * {@code q} 为索引名包含过滤，空=全量（上限 1000）。
     */
    List<Map<String, Object>> searchIndexSeries(String connId, Long fromMs, Long toMs,
                                                String interval, String agg, int limit, String q);
}
