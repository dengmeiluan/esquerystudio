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
import java.util.List;

/** 云厂商适配 SPI：只做资产发现/详情，观测数据面仍由连接档案与既有采集器负责。 */
public interface CloudEsProvider {

    /** 稳定 id：aliyun / tencent。 */
    String id();

    String label();

    boolean enabled();

    boolean configured();

    /** 未配置时的可执行提示（只说明缺哪个变量，不回显任何密钥）。 */
    String configHint();

    List<String> regions();

    ListResult listInstances() throws CloudProviderException;

    CloudInstanceDetail detail(String instanceId) throws CloudProviderException;

    /** 厂商原生指标目录（全量；UI/MCP 可按 kind/instanceScoped 过滤）。 */
    java.util.List<CloudMetricDef> metricCatalog() throws CloudProviderException;

    /**
     * 任意指标时序。dims 为附加维度（如阿里云 nodeIP、腾讯云 ip），
     * 实例维度由实现自动注入；stat 支持 avg/max/min/value。
     */
    CloudMetricResult queryMetric(String instanceId, String metric, long fromMs, long toMs,
                                  int periodSeconds, String stat, java.util.Map<String, String> dims)
            throws CloudProviderException;

    /**
     * 该实例的云告警面：规则 + 当前触发 + 时间窗历史。只读，不发写操作；
     * 未实现告警的厂商返回空快照与明确 warning，不伪造「无告警」。
     */
    /**
     * 厂商台账声明的实例事实（默认空）。
     *
     * <p>用途是把「这组指标为什么是空的」回答成事实而不是推测：腾讯 {@code hotwarm} 族需要冷热
     * 分离部署，阿里 {@code appId} 族属于 Serverless 应用。两家 SDK 都直接给出答案
     * （{@code EnableHotWarmMode} / {@code es-serverless:ListApps}），面板据此解释缺口。</p>
     */
    default java.util.Map<String, Object> capabilityFacts(String instanceId) throws CloudProviderException {
        return java.util.Collections.emptyMap();
    }

    default CloudAlarmSnapshot alarms(String instanceId, int hours) throws CloudProviderException {
        CloudAlarmSnapshot out = new CloudAlarmSnapshot(id(), instanceId, hours);
        out.getWarnings().add("该云厂商未提供告警读取");
        return out;
    }

    /**
     * 实例侧扩展观测面（控制台「集群监控」之外的只读观测）：
     * 索引清单、分片恢复、事件记录、运行/慢日志、诊断报告、动态配置、E-Mon 大盘/告警。
     * 每个面独立报告状态——接口存在不等于这台实例可用，必须区分「无数据」与「不可用」。
     */
    default CloudInsightSnapshot insights(String instanceId) throws CloudProviderException {
        CloudInsightSnapshot out = new CloudInsightSnapshot();
        out.setProvider(id());
        out.setInstanceId(instanceId);
        out.setGeneratedAt(System.currentTimeMillis());
        /* 未适配的厂商不伪装「无数据」：逐面标 unsupported 并说明缺少该能力。 */
        String[][] surfaces = {
                {"indices", "索引清单"}, {"shardRecoveries", "分片恢复"}, {"events", "运维事件"},
                {"logs", "运行日志"}, {"dynamicSettings", "动态配置"}, {"diagnose", "诊断报告"},
                {"snapshotRepos", "快照仓库"}, {"emonDashboards", "E-Mon 监控大盘"}, {"emonAlerts", "E-Mon 告警"},
        };
        for (String[] s : surfaces) {
            CloudInsightSnapshot.Section sec = out.section(s[0], s[1]);
            sec.setState(CloudInsightSnapshot.State.UNSUPPORTED);
            sec.setNote("该云厂商未提供此观测面（只做云监控指标与告警）");
        }
        out.getWarnings().add("该云厂商未提供实例侧扩展观测面");
        return out;
    }

    /**
     * 单面分页（列表类面用）：带 offset/limit 只取该面一页，避免「总数 525 却只看得到 100 条」。
     * 默认实现退回整份快照并原样返回该面（不分页的面对此无影响）。
     */
    default CloudInsightSnapshot.Section insightPage(String instanceId, String section, int offset, int limit)
            throws CloudProviderException {
        CloudInsightSnapshot snap = insights(instanceId);
        if (snap != null && snap.getSections() != null) {
            for (CloudInsightSnapshot.Section s : snap.getSections()) {
                if (s != null && s.getKey() != null && s.getKey().equals(section)) return s;
            }
        }
        throw new IllegalArgumentException("未知观测面：" + section);
    }

    void close();

    /** 列表结果 + 部分地域失败告警（部分成功不伪装全量成功）。 */
    class ListResult {
        private final List<CloudInstance> instances;
        private final List<String> warnings;

        public ListResult(List<CloudInstance> instances, List<String> warnings) {
            this.instances = instances == null ? new ArrayList<CloudInstance>() : instances;
            this.warnings = warnings == null ? new ArrayList<String>() : warnings;
        }

        public List<CloudInstance> getInstances() { return instances; }
        public List<String> getWarnings() { return warnings; }
    }
}
