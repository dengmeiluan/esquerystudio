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
 * 实例侧扩展观测面：云控制台「集群监控」之外的那些只读观测数据
 * （索引清单、分片恢复、事件记录、运行/慢日志、诊断报告、动态配置、E-Mon 大盘…）。
 *
 * 每个面独立报告状态——厂商目录里有这个接口不等于这台实例能用它：
 * 未开通、未授权、实例类型不支持都要如实区分，不能把「拿不到」说成「没有数据」。
 */
public class CloudInsightSnapshot {

    /** 面状态。序列化统一小写（前端只认 data/empty/unavailable/unsupported）。 */
    public enum State {
        /** 取到数据。 */
        DATA,
        /** 接口可用但当前窗口没有记录（真实空集）。 */
        EMPTY,
        /** 需要额外授权/开通（例如 E-Mon 未开通、日志服务未授权）。 */
        UNAVAILABLE,
        /** 厂商未提供该面。 */
        UNSUPPORTED;

        @com.fasterxml.jackson.annotation.JsonValue
        public String wire() { return name().toLowerCase(); }
    }

    public static class Section {
        private String key;
        private String label;
        private State state = State.UNSUPPORTED;
        private String note;
        private int total;
        /** 本次返回的行在整份列表中的起始位置（分页用；非分页面恒为 0）。 */
        private int offset;
        /** 厂商不给总数时（如阿里云索引清单）用「上一页满页」推断还有更多。 */
        private boolean more;
        private List<Map<String, Object>> rows = new ArrayList<>();

        public String getKey() { return key; }
        public void setKey(String key) { this.key = key; }
        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }
        public State getState() { return state; }
        public void setState(State state) { this.state = state; }
        public String getNote() { return note; }
        public void setNote(String note) { this.note = note; }
        public int getTotal() { return total; }
        public void setTotal(int total) { this.total = total; }
        public int getOffset() { return offset; }
        public void setOffset(int offset) { this.offset = Math.max(0, offset); }
        public boolean isMore() { return more; }
        public void setMore(boolean more) { this.more = more; }
        public List<Map<String, Object>> getRows() { return rows; }
        public void setRows(List<Map<String, Object>> rows) {
            this.rows = rows == null ? new ArrayList<Map<String, Object>>() : rows;
        }

        public Section rows(List<Map<String, Object>> next, int totalCount) {
            return rows(next, totalCount, 0);
        }

        public Section rows(List<Map<String, Object>> next, int totalCount, int startOffset) {
            this.rows = next == null ? new ArrayList<Map<String, Object>>() : next;
            this.total = totalCount;
            this.offset = Math.max(0, startOffset);
            this.state = this.rows.isEmpty() && startOffset == 0 ? State.EMPTY
                    : (this.rows.isEmpty() ? State.EMPTY : State.DATA);
            return this;
        }

        /** 是否还有下一页：知道总数时按总数判，不知道时按厂商侧的「满页」信号。
         *  命名为 isHasMore 才会被 Jackson 当作属性输出（hasMore() 不是 bean getter，
         *  前端读不到就会永远不翻页）。 */
        public boolean isHasMore() {
            return total >= 0 ? total > offset + rows.size() : more;
        }
    }

    private String provider;
    private String instanceId;
    private long generatedAt;
    private List<Section> sections = new ArrayList<>();
    private List<String> warnings = new ArrayList<>();

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getInstanceId() { return instanceId; }
    public void setInstanceId(String instanceId) { this.instanceId = instanceId; }
    public long getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(long generatedAt) { this.generatedAt = generatedAt; }
    public List<Section> getSections() { return sections; }
    public void setSections(List<Section> sections) {
        this.sections = sections == null ? new ArrayList<Section>() : sections;
    }
    public List<String> getWarnings() { return warnings; }
    public void setWarnings(List<String> warnings) {
        this.warnings = warnings == null ? new ArrayList<String>() : warnings;
    }

    public Section section(String key, String label) {
        for (Section s : sections) {
            if (key.equals(s.getKey())) return s;
        }
        Section s = new Section();
        s.setKey(key);
        s.setLabel(label);
        sections.add(s);
        return s;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("provider", provider);
        out.put("instanceId", instanceId);
        out.put("generatedAt", generatedAt);
        List<Map<String, Object>> secs = new ArrayList<>();
        for (Section s : sections) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", s.getKey());
            m.put("label", s.getLabel());
            m.put("state", s.getState().name().toLowerCase());
            m.put("note", s.getNote());
            m.put("total", s.getTotal());
            m.put("offset", s.getOffset());
            m.put("hasMore", s.isHasMore());
            m.put("rows", s.getRows());
            secs.add(m);
        }
        out.put("sections", secs);
        out.put("warnings", warnings);
        return out;
    }
}
