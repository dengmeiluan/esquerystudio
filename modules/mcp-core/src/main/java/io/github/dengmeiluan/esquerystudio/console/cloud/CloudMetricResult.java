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

/** 云监控时序结果：按厂商原始维度分组（节点/索引/实例），保留标签供联动。 */
public class CloudMetricResult {

    private String provider;
    private String instanceId;
    private String metric;
    private String label;
    private String unit;
    private String stat;
    private long fromMs;
    private long toMs;
    private int period;
    /** 调用方请求的周期/口径；生效值在 period/stat，被厂商限制对齐时用 caliberNote 说明。 */
    private Integer requestedPeriod;
    private String requestedStat;
    /** 本次数据实际提供的统计类型（厂商回传口径）。 */
    private List<String> availableStats = new ArrayList<>();
    private String caliberNote;
    private List<Series> series = new ArrayList<>();
    private String message;

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getInstanceId() { return instanceId; }
    public void setInstanceId(String instanceId) { this.instanceId = instanceId; }
    public String getMetric() { return metric; }
    public void setMetric(String metric) { this.metric = metric; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }
    public String getStat() { return stat; }
    public void setStat(String stat) { this.stat = stat; }
    public long getFromMs() { return fromMs; }
    public void setFromMs(long fromMs) { this.fromMs = fromMs; }
    public long getToMs() { return toMs; }
    public void setToMs(long toMs) { this.toMs = toMs; }
    public int getPeriod() { return period; }
    public void setPeriod(int period) { this.period = period; }
    public Integer getRequestedPeriod() { return requestedPeriod; }
    public void setRequestedPeriod(Integer requestedPeriod) { this.requestedPeriod = requestedPeriod; }
    public String getRequestedStat() { return requestedStat; }
    public void setRequestedStat(String requestedStat) { this.requestedStat = requestedStat; }
    public List<String> getAvailableStats() { return availableStats; }
    public void setAvailableStats(List<String> availableStats) { this.availableStats = availableStats; }
    public String getCaliberNote() { return caliberNote; }
    public void setCaliberNote(String caliberNote) { this.caliberNote = caliberNote; }
    public List<Series> getSeries() { return series; }
    public void setSeries(List<Series> series) { this.series = series; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    public static class Series {
        private Map<String, String> tags = new LinkedHashMap<>();
        private List<Point> points = new ArrayList<>();
        private Double last;

        public Map<String, String> getTags() { return tags; }
        public void setTags(Map<String, String> tags) { this.tags = tags; }
        public List<Point> getPoints() { return points; }
        public void setPoints(List<Point> points) { this.points = points; }
        public Double getLast() { return last; }
        public void setLast(Double last) { this.last = last; }
    }

    public static class Point {
        private long ts;
        private double value;

        public Point() { }
        public Point(long ts, double value) { this.ts = ts; this.value = value; }
        public long getTs() { return ts; }
        public void setTs(long ts) { this.ts = ts; }
        public double getValue() { return value; }
        public void setValue(double value) { this.value = value; }
    }
}
