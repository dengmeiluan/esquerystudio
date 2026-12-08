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

import io.github.dengmeiluan.esquerystudio.console.cloud.CloudAlarmSnapshot;
import io.github.dengmeiluan.esquerystudio.console.cloud.CloudInsightSnapshot;
import io.github.dengmeiluan.esquerystudio.console.cloud.CloudMetricResult;
import io.github.dengmeiluan.esquerystudio.console.cloud.CloudProviderException;

import java.util.List;
import java.util.Map;

/**
 * MCP → 云监控服务的单向桥：mcp-server 不依赖 console（避免循环），
 * 只认这个接口；console 的 CloudMonitorService 实现它并由 Spring 注入。
 */
public interface McpCloudBridge {

    boolean hasProvider(String providerId);

    Map<String, Object> overview(boolean refresh, List<Map<String, Object>> visibleConns);

    Map<String, Object> detail(String providerId, String instanceId,
                               List<Map<String, Object>> visibleConns) throws CloudProviderException;

    Map<String, Object> metricCatalog(String providerId, String instanceId) throws CloudProviderException;

    CloudMetricResult metric(String providerId, String instanceId, String metric,
                             long fromMs, long toMs, int periodSeconds, String stat,
                             Map<String, String> dimensions) throws CloudProviderException;

    CloudAlarmSnapshot alarms(String providerId, String instanceId, int hours) throws CloudProviderException;

    /** 实例侧扩展观测面（索引/分片恢复/事件/日志/诊断/动态配置/E-Mon 大盘），逐面如实报告状态。 */
    CloudInsightSnapshot insights(String providerId, String instanceId) throws CloudProviderException;

    /** 单面分页：列表类面（索引/日志/事件/操作/插件/诊断）按页取，避免只看得到首页。 */
    CloudInsightSnapshot.Section insightsPage(String providerId, String instanceId, String section,
                                              int offset, int limit) throws CloudProviderException;

    /**
     * Index-level series top-up hook: on Aliyun connections, E-Mon engine metrics with {@code index:'*'}
     * supply true per-index QPS / write TPS to fill rows that connection-side {@code /_stats} misses
     * (empty window or proxy truncation). Default returns input unchanged so non-cloud hosts and
     * lightweight test doubles need not implement it; CloudMonitorService overrides with the real fill.
     */
    default List<Map<String, Object>> fillIndexSeries(List<Map<String, Object>> base, String connId,
                                                      Long fromMs, Long toMs, String interval, String agg, int limit) {
        return base;
    }

    /**
     * 显式云实例补齐（MCP 可选 {@code provider}/{@code instanceId}）：优先用调用方给的实例，
     * 不依赖连接→实例反查缓存。默认退回连接反查路径，轻量实现可继续只覆盖旧签名。
     */
    default List<Map<String, Object>> fillIndexSeries(List<Map<String, Object>> base, String connId,
                                                      String provider, String instanceId,
                                                      Long fromMs, Long toMs, String interval, String agg, int limit) {
        return fillIndexSeries(base, connId, fromMs, toMs, interval, agg, limit);
    }
}
