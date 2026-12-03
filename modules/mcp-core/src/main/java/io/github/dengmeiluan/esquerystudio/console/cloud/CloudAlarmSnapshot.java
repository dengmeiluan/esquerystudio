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

/** 某个云实例的告警面：规则目录 + 当前触发 + 时间窗历史。 */
public class CloudAlarmSnapshot {

    private String provider;
    private String instanceId;
    private long generatedAt;
    private int hours;
    /** cms / ces；说明数据来自哪一组官方接口。 */
    private String source;
    private List<CloudAlarmRule> rules = new ArrayList<>();
    private List<CloudAlarmEvent> active = new ArrayList<>();
    private List<CloudAlarmEvent> history = new ArrayList<>();
    private List<String> warnings = new ArrayList<>();

    public CloudAlarmSnapshot() { }

    public CloudAlarmSnapshot(String provider, String instanceId, int hours) {
        this.provider = provider;
        this.instanceId = instanceId;
        this.hours = hours;
        this.generatedAt = System.currentTimeMillis();
    }

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getInstanceId() { return instanceId; }
    public void setInstanceId(String instanceId) { this.instanceId = instanceId; }
    public long getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(long generatedAt) { this.generatedAt = generatedAt; }
    public int getHours() { return hours; }
    public void setHours(int hours) { this.hours = hours; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public List<CloudAlarmRule> getRules() { return rules; }
    public void setRules(List<CloudAlarmRule> rules) { this.rules = rules; }
    public List<CloudAlarmEvent> getActive() { return active; }
    public void setActive(List<CloudAlarmEvent> active) { this.active = active; }
    public List<CloudAlarmEvent> getHistory() { return history; }
    public void setHistory(List<CloudAlarmEvent> history) { this.history = history; }
    public List<String> getWarnings() { return warnings; }
    public void setWarnings(List<String> warnings) { this.warnings = warnings; }
}
