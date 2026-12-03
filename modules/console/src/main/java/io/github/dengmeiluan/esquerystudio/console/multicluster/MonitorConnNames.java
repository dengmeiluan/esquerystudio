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

package io.github.dengmeiluan.esquerystudio.console.multicluster;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 监控文档的连接实名解析（读时单源）。
 *
 * <p>监控/指标文档落档时写入的 {@code connName} 是采集当时的连接名——历史文档与同步前
 * 采集的存量行里可能是连接中心 dataId（如 {@code es_excel_conn}），连接后来改了显示名，
 * 文档不会回溯改写。读取侧若原样透出，下拉与图例就会出现「有的集群是显示名、有的是
 * dataId」的混排（用户实报）。本类按<b>当前连接目录</b>把任意 raw 值解析为显示名，
 * 并把按显示名的筛选解析为 connId（存量文档 connName 可能是旧 dataId，而 connId 不变）。</p>
 *
 * <p>目录不可用/连接已删除时原样返回，不伪造名字。</p>
 *
 * @author aicoding
 */
public final class MonitorConnNames {

    private MonitorConnNames() {
    }

    /** 连接目录的实名索引：byId=id→显示名；byName=raw 名/显示名→显示名。 */
    public static final class Aliases {
        private final Map<String, String> byId;
        private final Map<String, String> byName;

        Aliases(Map<String, String> byId, Map<String, String> byName) {
            this.byId = byId;
            this.byName = byName;
        }

        /** 任意 raw（dataId 或旧显示名）→ 当前显示名；未命中原样返回。 */
        public String display(String raw) {
            if (raw == null || raw.isEmpty()) {
                return raw;
            }
            String hit = byName.get(raw);
            return hit == null || hit.isEmpty() ? raw : hit;
        }

        /**
         * 显示名/dataId → 连接 id（唯一命中才返回）。筛选优先走 connId：
         * 存量文档 connName 可能是旧 dataId，而 connId 落档后不变，按 id 查两代文档都命中。
         */
        public String resolveId(String requested) {
            if (requested == null || requested.trim().isEmpty()) {
                return null;
            }
            String key = requested.trim();
            if (byId.containsKey(key)) {
                return key;
            }
            String found = null;
            for (Map.Entry<String, String> e : byId.entrySet()) {
                if (key.equals(e.getValue())) {
                    if (found != null && !found.equals(e.getKey())) {
                        return null; // 同名多连接：不猜
                    }
                    found = e.getKey();
                }
            }
            return found;
        }

        /** 按显示名/ dataId 筛选时要匹配的候选值（含自身；未命中目录时只有自身）。 */
        public List<String> filterValues(String requested) {
            if (requested == null || requested.trim().isEmpty()) {
                return Collections.emptyList();
            }
            String key = requested.trim();
            Set<String> out = new LinkedHashSet<String>();
            out.add(key);
            String direct = byName.get(key);
            if (direct != null && !direct.isEmpty()) {
                out.add(direct);
            }
            for (Map.Entry<String, String> e : byName.entrySet()) {
                if (e.getValue() != null && e.getValue().equals(key)) {
                    out.add(e.getKey());
                }
            }
            return new ArrayList<String>(out);
        }
    }

    /** 从连接目录构建别名索引；目录异常按空目录处理（读取不因目录故障失败）。 */
    public static Aliases of(ConnStore store) {
        Map<String, String> byId = new LinkedHashMap<String, String>();
        Map<String, String> byName = new LinkedHashMap<String, String>();
        if (store != null) {
            try {
                for (Map<String, Object> c : store.list()) {
                    if (c == null) {
                        continue;
                    }
                    String id = str(c.get("id"));
                    String name = str(c.get("name"));
                    if (id.isEmpty()) {
                        continue;
                    }
                    String display = name.isEmpty() ? id : name;
                    byId.put(id, display);
                    byName.put(id, display);
                    if (!name.isEmpty()) {
                        byName.put(name, display);
                    }
                }
            } catch (RuntimeException ignore) {
                /* 目录不可用：保持原样（监控读取不得被连接目录故障拖垮） */
            }
        }
        return new Aliases(byId, byName);
    }

    /** 把记录里的 connName 统一改写为当前显示名（connId 优先，其次按旧名反查）。 */
    public static void decorate(List<Map<String, Object>> records, Aliases aliases) {
        if (records == null || aliases == null) {
            return;
        }
        for (Map<String, Object> r : records) {
            if (r == null) {
                continue;
            }
            String id = str(r.get("connId"));
            String old = str(r.get("connName"));
            String display = null;
            if (!id.isEmpty()) {
                display = aliases.byId.get(id);
            }
            if (display == null && !old.isEmpty()) {
                display = aliases.byName.get(old);
            }
            if (display != null && !display.isEmpty()) {
                r.put("connName", display);
            }
        }
    }

    private static String str(Object v) {
        return v == null ? "" : String.valueOf(v).trim();
    }
}
