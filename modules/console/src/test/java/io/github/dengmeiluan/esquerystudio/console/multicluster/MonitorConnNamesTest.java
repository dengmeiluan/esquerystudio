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

import io.github.dengmeiluan.esquerystudio.console.xmigrate.RemoteClusterConn;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * 监控读侧实名解析：存量文档 connName 是采集当时的旧名/dataId，读取必须按当前连接目录
 * 解析成显示名（用户实报：监控下拉/图例混排 es_excel_conn 与 国内生产excel集群）。
 */
public class MonitorConnNamesTest {

    private static ConnStore store(Map<String, String> names) {
        return new ConnStore() {
            @Override
            public List<Map<String, Object>> list() {
                List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
                for (Map.Entry<String, String> e : names.entrySet()) {
                    Map<String, Object> c = new LinkedHashMap<String, Object>();
                    c.put("id", e.getKey());
                    c.put("name", e.getValue());
                    out.add(c);
                }
                return out;
            }

            @Override
            public RemoteClusterConn get(String id) {
                return null;
            }

            @Override
            public String getName(String id) {
                return names.get(id);
            }

            @Override
            public String getVersion(String id) {
                return null;
            }

            @Override
            public Map<String, Object> save(String id, String name, String url, String username,
                                            String password, String minRole, Integer connectTimeoutMs,
                                            Integer socketTimeoutMs, String env) {
                return null;
            }

            @Override
            public void updateVersion(String id, String esVersion) {
            }

            @Override
            public void delete(String id) {
            }
        };
    }

    private static Map<String, String> names() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("es_excel_conn", "国内生产excel集群");
        m.put("es_innodealing_conn", "腾讯云UAT");
        m.put("es_blank_name", "");
        return m;
    }

    @Test
    public void 存量文档_connName为旧dataId_按当前目录改写成显示名() {
        MonitorConnNames.Aliases aliases = MonitorConnNames.of(store(names()));
        List<Map<String, Object>> records = new ArrayList<Map<String, Object>>();
        records.add(rec("es_excel_conn", "es_excel_conn"));   // 存量：名=旧 dataId
        records.add(rec("es_innodealing_conn", ""));          // 更早存量：名缺失，只有 connId
        records.add(rec("es_other", "已删除集群"));            // 目录外：原样保留
        MonitorConnNames.decorate(records, aliases);
        assertEquals("国内生产excel集群", records.get(0).get("connName"));
        assertEquals("腾讯云UAT", records.get(1).get("connName"));
        assertEquals("已删除集群", records.get(2).get("connName"));
    }

    @Test
    public void 显示名或dataId筛选_都解析到connId_同名歧义不猜() {
        MonitorConnNames.Aliases aliases = MonitorConnNames.of(store(names()));
        assertEquals("es_excel_conn", aliases.resolveId("国内生产excel集群"));
        assertEquals("es_excel_conn", aliases.resolveId("es_excel_conn"));
        assertNull(aliases.resolveId("不存在的集群"));

        Map<String, String> dup = new LinkedHashMap<String, String>();
        dup.put("a", "同名");
        dup.put("b", "同名");
        assertNull("同名多连接不猜", MonitorConnNames.of(store(dup)).resolveId("同名"));
    }

    @Test
    public void 空白名连接_以id为显示名兜底() {
        MonitorConnNames.Aliases aliases = MonitorConnNames.of(store(names()));
        assertEquals("es_blank_name", aliases.display("es_blank_name"));
    }

    private static Map<String, Object> rec(String id, String name) {
        Map<String, Object> r = new HashMap<String, Object>();
        r.put("connId", id);
        r.put("connName", name);
        return r;
    }
}
