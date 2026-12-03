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

/** 云监控指标目录项（厂商原生口径，不做名称翻译丢失）。 */
public class CloudMetricDef {

    private String provider;
    private String name;
    private String label;
    private String unit;
    private List<String> dimensions = new ArrayList<>();
    /** 厂商返回的维度组合；腾讯云同一指标可能有多组可选维度。 */
    private List<List<String>> dimensionGroups = new ArrayList<>();
    private String periods;
    /** 按周期的支持范围（周期 + 统计类型）；空表示厂商目录未提供。 */
    private List<CloudMetricPeriod> periodOptions = new ArrayList<>();
    /** 全部支持的统计类型（去重、厂商原生小写）。 */
    private List<String> stats = new ArrayList<>();
    /** cluster / node / index / app / other。 */
    private String kind;
    /** E-Mon 官方分组（cluster/index/node-resource/node-network/node-disk/node-jvm/thread-pool）；非 E-Mon 为空。 */
    private String group;
    /** true=只凭实例 id 即可查询（阿里云 clusterId、腾讯云 uInstanceId）。 */
    private boolean instanceScoped;

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }
    public List<String> getDimensions() { return dimensions; }
    public void setDimensions(List<String> dimensions) { this.dimensions = dimensions; }
    public List<List<String>> getDimensionGroups() { return dimensionGroups; }
    public void setDimensionGroups(List<List<String>> dimensionGroups) { this.dimensionGroups = dimensionGroups; }
    public String getPeriods() { return periods; }
    public void setPeriods(String periods) { this.periods = periods; }
    public List<CloudMetricPeriod> getPeriodOptions() { return periodOptions; }
    public void setPeriodOptions(List<CloudMetricPeriod> periodOptions) { this.periodOptions = periodOptions; }
    public List<String> getStats() { return stats; }
    public void setStats(List<String> stats) { this.stats = stats; }
    public String getKind() { return kind; }
    public void setKind(String kind) { this.kind = kind; }
    public String getGroup() { return group; }
    public void setGroup(String group) { this.group = group; }
    public boolean isInstanceScoped() { return instanceScoped; }
    public void setInstanceScoped(boolean instanceScoped) { this.instanceScoped = instanceScoped; }
}
