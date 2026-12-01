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

/** 云监控告警事件：active=当前触发，history=时间窗内发生过。 */
public class CloudAlarmEvent {

    private String id;
    private String ruleId;
    private String ruleName;
    private String metric;
    private String metricLabel;
    private String level;
    private String state;
    private boolean active;
    private String content;
    private String value;
    private String threshold;
    private Long startMs;
    private Long lastMs;
    private Map<String, String> dimensions = new LinkedHashMap<>();
    private String source;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getRuleId() { return ruleId; }
    public void setRuleId(String ruleId) { this.ruleId = ruleId; }
    public String getRuleName() { return ruleName; }
    public void setRuleName(String ruleName) { this.ruleName = ruleName; }
    public String getMetric() { return metric; }
    public void setMetric(String metric) { this.metric = metric; }
    public String getMetricLabel() { return metricLabel; }
    public void setMetricLabel(String metricLabel) { this.metricLabel = metricLabel; }
    public String getLevel() { return level; }
    public void setLevel(String level) { this.level = level; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getValue() { return value; }
    public void setValue(String value) { this.value = value; }
    public String getThreshold() { return threshold; }
    public void setThreshold(String threshold) { this.threshold = threshold; }
    public Long getStartMs() { return startMs; }
    public void setStartMs(Long startMs) { this.startMs = startMs; }
    public Long getLastMs() { return lastMs; }
    public void setLastMs(Long lastMs) { this.lastMs = lastMs; }
    public Map<String, String> getDimensions() { return dimensions; }
    public void setDimensions(Map<String, String> dimensions) { this.dimensions = dimensions; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
}
