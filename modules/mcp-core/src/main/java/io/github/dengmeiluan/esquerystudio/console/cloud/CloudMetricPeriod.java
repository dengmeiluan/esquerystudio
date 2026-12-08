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

/**
 * 指标支持的采样周期与口径（厂商原生）。腾讯云按周期给出统计类型；
 * 阿里云目录只给周期，统计类型由实际数据点回传后校准。
 */
public class CloudMetricPeriod {

    private int period;
    private List<String> stats = new ArrayList<>();

    public CloudMetricPeriod() { }

    public CloudMetricPeriod(int period, List<String> stats) {
        this.period = period;
        this.stats = stats == null ? new ArrayList<String>() : stats;
    }

    public int getPeriod() { return period; }
    public void setPeriod(int period) { this.period = period; }
    public List<String> getStats() { return stats; }
    public void setStats(List<String> stats) { this.stats = stats; }
}
