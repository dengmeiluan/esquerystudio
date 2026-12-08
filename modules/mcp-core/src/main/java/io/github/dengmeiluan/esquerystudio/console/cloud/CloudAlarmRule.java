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

import java.util.LinkedHashMap;
import java.util.Map;

/** 云监控告警规则（阿里云 CMS 规则 / 腾讯云 CES 策略条件）的只读快照。 */
public class CloudAlarmRule {

    private String provider;
    private String id;
    private String name;
    private String metric;
    private String metricLabel;
    private String state;
    private Boolean enabled;
    private String level;
    private String statistic;
    private String operator;
    private String threshold;
    private Integer times;
    private Integer period;
    private String dimensions;
    /** namespace=作用于整个命名空间 / instance=限定资源 / default-policy=云厂商默认策略。 */
    private String scope;
    /** cms-rule / ces-policy。 */
    private String source;
    /** level → 可读条件（如 critical → 平均 >= 90（连续 3 次））。 */
    private Map<String, String> thresholds = new LinkedHashMap<>();

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getMetric() { return metric; }
    public void setMetric(String metric) { this.metric = metric; }
    public String getMetricLabel() { return metricLabel; }
    public void setMetricLabel(String metricLabel) { this.metricLabel = metricLabel; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }
    public String getLevel() { return level; }
    public void setLevel(String level) { this.level = level; }
    public String getStatistic() { return statistic; }
    public void setStatistic(String statistic) { this.statistic = statistic; }
    public String getOperator() { return operator; }
    public void setOperator(String operator) { this.operator = operator; }
    public String getThreshold() { return threshold; }
    public void setThreshold(String threshold) { this.threshold = threshold; }
    public Integer getTimes() { return times; }
    public void setTimes(Integer times) { this.times = times; }
    public Integer getPeriod() { return period; }
    public void setPeriod(Integer period) { this.period = period; }
    public String getDimensions() { return dimensions; }
    public void setDimensions(String dimensions) { this.dimensions = dimensions; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public Map<String, String> getThresholds() { return thresholds; }
    public void setThresholds(Map<String, String> thresholds) { this.thresholds = thresholds; }
}
