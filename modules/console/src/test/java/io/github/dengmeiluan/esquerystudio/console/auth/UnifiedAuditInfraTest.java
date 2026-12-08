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

package io.github.dengmeiluan.esquerystudio.console.auth;

import io.github.dengmeiluan.esquerystudio.console.mcp.InMemoryMcpCallAuditStore;
import io.github.dengmeiluan.esquerystudio.console.mcp.McpAuditContributor;
import io.github.dengmeiluan.esquerystudio.console.mcp.McpKeyRecord;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * 统一审计闭环底座回归：控制台页面操作审计 + MCP AI 调用审计共用一套
 * {@link AuditSummaryAggregator} 与 {@link HostAuditMergeStore} 合并通道。
 */
public class UnifiedAuditInfraTest {

    private static final class ListOpsStore implements ConsoleOpsAuditStore {
        private final List<ConsoleOpsAuditEvent> events = new ArrayList<>();

        @Override
        public void record(ConsoleOpsAuditEvent event) {
            events.add(event);
        }

        @Override
        public List<ConsoleOpsAuditEvent> search(String username, String action, int size, int from, Long sinceMs) {
            List<ConsoleOpsAuditEvent> out = new ArrayList<>();
            for (ConsoleOpsAuditEvent e : events) {
                if (username != null && !username.equals(e.getUsername())) continue;
                if (action != null && !action.equals(e.getAction())) continue;
                if (sinceMs != null && (e.getTimestamp() == null || e.getTimestamp() < sinceMs)) continue;
                out.add(e);
            }
            return out;
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void mergesConsoleAndMcpAuditIntoOneClosedLoopStreamAndSummary() {
        ListOpsStore consoleStore = new ListOpsStore();
        long now = System.currentTimeMillis();
        consoleStore.record(ConsoleOpsAuditEvent.builder()
                .username("alice").role("ADMIN").method("POST").uri("/api/cluster/delete-index")
                .action("HIGH_RISK").httpStatus(200).connName("prod").ip("10.0.0.1")
                .costMs(320L).source("console").timestamp(now - 2000L).build());
        consoleStore.record(ConsoleOpsAuditEvent.builder()
                .username("bob").role("VIEWER").method("GET").uri("/api/cluster/raw")
                .action("PAGE_DENIED").httpStatus(403).connName("prod").ip("10.0.0.2")
                .costMs(18L).source("console").timestamp(now - 5000L).build());

        InMemoryMcpCallAuditStore mcpStore = new InMemoryMcpCallAuditStore();
        McpKeyRecord key = new McpKeyRecord();
        key.id = "k-1";
        key.name = "ai-ops";
        key.prefix = "esq_mcp_ai";
        key.owner = "alice";
        key.role = "OPERATOR";

        Map<String, Object> c1 = new LinkedHashMap<>();
        c1.put("method", "tools/call");
        c1.put("tool", "es_sql:esql");
        c1.put("at", now - 1000L);
        c1.put("ok", true);
        c1.put("ms", 85L);
        c1.put("isWrite", false);
        c1.put("connection", "prod");
        c1.put("ip", "10.0.0.1");
        c1.put("transport", "http");
        c1.put("requestId", "req-mcp-1");
        mcpStore.append(key, c1);

        Map<String, Object> c2 = new LinkedHashMap<>();
        c2.put("method", "tools/call");
        c2.put("tool", "es_documents:bulk");
        c2.put("at", now - 500L);
        c2.put("ok", false);
        c2.put("ms", 740L);
        c2.put("isWrite", true);
        c2.put("connection", "prod");
        c2.put("ip", "10.0.0.9");
        c2.put("transport", "http");
        c2.put("errorCode", "TARGET_FORBIDDEN");
        c2.put("errorMessage", "read-only connection");
        c2.put("requestId", "req-mcp-2");
        mcpStore.append(key, c2);

        HostAuditMergeStore merged = new HostAuditMergeStore(
                consoleStore, Collections.singletonList(new McpAuditContributor(mcpStore)));

        List<ConsoleOpsAuditEvent> all = merged.search(ConsoleOpsAuditQuery.builder().size(50).build());
        assertEquals(4, all.size());
        assertEquals("mcp", all.get(0).getSource());
        assertEquals("MCP_DENIED", all.get(0).getAction());
        assertEquals(403, all.get(0).getHttpStatus());
        assertEquals("es_documents:bulk", all.get(0).getUri());

        List<ConsoleOpsAuditEvent> onlyMcp = merged.search(ConsoleOpsAuditQuery.builder().source("mcp").size(50).build());
        assertEquals(2, onlyMcp.size());
        assertTrue(onlyMcp.stream().allMatch(e -> "mcp".equals(e.getSource())));

        List<ConsoleOpsAuditEvent> onlyConsole = merged.search(ConsoleOpsAuditQuery.builder().source("console").size(50).build());
        assertEquals(2, onlyConsole.size());
        assertTrue(onlyConsole.stream().allMatch(e -> "console".equals(e.getSource())));

        List<ConsoleOpsAuditEvent> slowAlice = merged.search(ConsoleOpsAuditQuery.builder()
                .username("alice").minCostMs(500L).source("mcp").size(50).build());
        assertEquals(1, slowAlice.size());
        assertEquals("es_documents:bulk", slowAlice.get(0).getUri());

        Map<String, Object> summary = AuditSummaryAggregator.summarizeConsoleEvents(all);
        assertEquals(4, ((Number) summary.get("total")).intValue());
        assertEquals(2, ((Number) summary.get("okCount")).intValue());
        assertEquals(2, ((Number) summary.get("failCount")).intValue());
        assertEquals(1, ((Number) summary.get("highRiskCount")).intValue());
        assertEquals(1, ((Number) summary.get("slowCount")).intValue());
        assertEquals(740L, ((Number) summary.get("maxMs")).longValue());
        Map<String, Integer> sources = (Map<String, Integer>) summary.get("sourceBreakdown");
        assertEquals(Integer.valueOf(2), sources.get("console"));
        assertEquals(Integer.valueOf(2), sources.get("mcp"));
        List<Map<String, Object>> riskSignals = (List<Map<String, Object>>) summary.get("riskSignals");
        assertNotNull(riskSignals);
        assertTrue(riskSignals.stream().anyMatch(s -> "DENIED_SPIKE".equals(s.get("code"))));
        assertTrue(riskSignals.stream().anyMatch(s -> "ERROR_RATE_HIGH".equals(s.get("code"))));
        assertTrue(riskSignals.stream().anyMatch(s -> "DESTRUCTIVE_WRITE_CLUSTER".equals(s.get("code"))));
        List<Map<String, Object>> topActors = (List<Map<String, Object>>) summary.get("topActors");
        assertNotNull(topActors);
        assertEquals("alice", topActors.get(0).get("actor"));
        assertEquals(3, ((Number) topActors.get(0).get("count")).intValue());
        List<Map<String, Object>> topIps = (List<Map<String, Object>>) summary.get("topIps");
        assertNotNull(topIps);
        assertEquals("10.0.0.1", topIps.get(0).get("ip"));
        assertEquals(2, ((Number) topIps.get(0).get("count")).intValue());

        /* 跨源 IP 与 requestId 关键词下推：MCP 贡献者准确命中对应请求 */
        List<ConsoleOpsAuditEvent> byReqId = merged.search(ConsoleOpsAuditQuery.builder()
                .source("mcp").kw("req-mcp-2").size(50).build());
        assertEquals(1, byReqId.size());
        assertEquals("es_documents:bulk", byReqId.get(0).getUri());

        List<ConsoleOpsAuditEvent> byIp = merged.search(ConsoleOpsAuditQuery.builder()
                .source("mcp").ip("10.0.0.1").size(50).build());
        assertEquals(1, byIp.size());
        assertEquals("es_sql:esql", byIp.get(0).getUri());
    }
}
