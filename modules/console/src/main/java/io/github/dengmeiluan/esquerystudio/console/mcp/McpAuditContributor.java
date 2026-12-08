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

package io.github.dengmeiluan.esquerystudio.console.mcp;

import io.github.dengmeiluan.esquerystudio.console.auth.ConsoleAuditContributor;
import io.github.dengmeiluan.esquerystudio.console.auth.ConsoleOpsAuditEvent;
import io.github.dengmeiluan.esquerystudio.console.auth.ConsoleOpsAuditQuery;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * MCP 调用审计 → 安全中心操作审计的统一闭环桥（实现 {@link ConsoleAuditContributor}）。
 *
 * <p>使「人类页面操作（{@code source=console}）」与「AI Agent MCP 调用（{@code source=mcp}）」
 * 共享同一套 {@link ConsoleOpsAuditEvent} 模型与查询过滤管线，安全中心一次检索即可完整追踪
 * 同操作人 / 同 IP / 同集群 / 同时间窗下的人机双通道操作轨迹，而无需双写数据。</p>
 */
public class McpAuditContributor implements ConsoleAuditContributor {

    public static final String SOURCE_MCP = "mcp";

    private final McpCallAuditStore auditStore;

    public McpAuditContributor(McpCallAuditStore auditStore) {
        this.auditStore = auditStore;
    }

    @Override
    public List<ConsoleOpsAuditEvent> search(String username, String action, int size, int from, Long sinceMs) {
        return search(ConsoleOpsAuditQuery.legacy(username, action, size, from, sinceMs));
    }

    @Override
    public List<ConsoleOpsAuditEvent> search(ConsoleOpsAuditQuery query) {
        if (auditStore == null) return Collections.emptyList();
        ConsoleOpsAuditQuery q = query != null ? query : ConsoleOpsAuditQuery.legacy(null, null, 100, 0, null);
        /* 显式限定非 mcp 来源（如仅看 console 或 host）时短路返回，零额外查询。 */
        if (hasText(q.getSource()) && !SOURCE_MCP.equalsIgnoreCase(q.getSource())) {
            return Collections.emptyList();
        }
        int limit = Math.max(1, Math.min(q.getSize() <= 0 ? 100 : q.getSize(), 500));
        int fetch = Math.min(1000, Math.max(limit * 3, 200));
        List<Map<String, Object>> raw = auditStore.list(null, fetch);
        if (raw == null || raw.isEmpty()) return Collections.emptyList();

        List<ConsoleOpsAuditEvent> out = new ArrayList<>();
        for (Map<String, Object> call : raw) {
            if (call == null) continue;
            ConsoleOpsAuditEvent ev = toAuditEvent(call);
            if (!matches(ev, q)) continue;
            out.add(ev);
        }
        int offset = Math.max(0, q.getFrom());
        if (offset >= out.size()) return Collections.emptyList();
        int end = Math.min(out.size(), offset + limit);
        return new ArrayList<>(out.subList(offset, end));
    }

    static ConsoleOpsAuditEvent toAuditEvent(Map<String, Object> call) {
        boolean ok = Boolean.TRUE.equals(call.get("ok"));
        boolean write = Boolean.TRUE.equals(call.get("isWrite"));
        String errCode = text(call.get("errorCode"));
        String errMsg = text(call.get("errorMessage"));
        String action = !ok ? "MCP_DENIED" : (write ? "MCP_WRITE" : "MCP_CALL");
        int httpStatus = ok ? 200
                : ("MCP_RATE_LIMITED".equals(errCode) || "MCP_DAILY_QUOTA_EXCEEDED".equals(errCode)
                || "MCP_MONTHLY_QUOTA_EXCEEDED".equals(errCode) ? 429
                : ("TARGET_FORBIDDEN".equals(errCode) || "TOOL_NOT_ALLOWED".equals(errCode)
                || "MCP_UNAUTHORIZED".equals(errCode) ? 403 : 500));
        String owner = text(call.get("owner"));
        String keyName = text(call.get("keyName"));
        String keyPrefix = text(call.get("keyPrefix"));
        String actor = hasText(owner) ? owner : (hasText(keyName) ? keyName : "mcp-service");
        String tool = text(call.get("tool"));
        if (!hasText(tool)) tool = text(call.get("method"));
        String conn = text(call.get("connection"));
        long ts = call.get("at") instanceof Number ? ((Number) call.get("at")).longValue() : System.currentTimeMillis();
        Long costMs = call.get("ms") instanceof Number ? Math.max(0L, ((Number) call.get("ms")).longValue()) : null;

        StringBuilder detail = new StringBuilder();
        if (hasText(keyName) || hasText(keyPrefix)) {
            detail.append("key=").append(hasText(keyName) ? keyName : "").append(hasText(keyPrefix) ? "(" + keyPrefix + ")" : "");
        }
        String transport = text(call.get("transport"));
        if (hasText(transport)) appendPart(detail, "transport=" + transport);
        String reqId = text(call.get("requestId"));
        if (hasText(reqId)) appendPart(detail, "requestId=" + reqId);
        if (hasText(errCode)) appendPart(detail, "error=" + errCode + (hasText(errMsg) ? ": " + errMsg : ""));
        else if (hasText(errMsg)) appendPart(detail, "error=" + errMsg);

        return ConsoleOpsAuditEvent.builder()
                .username(actor)
                .displayName(hasText(keyName) ? keyName : null)
                .role(hasText(text(call.get("role"))) ? text(call.get("role")) : "MCP")
                .method("MCP")
                .uri(hasText(tool) ? tool : "mcp")
                .action(action)
                .httpStatus(httpStatus)
                .detail(detail.length() == 0 ? null : detail.toString())
                .connId(conn)
                .connName(conn)
                .ip(text(call.get("ip")))
                .costMs(costMs)
                .source(SOURCE_MCP)
                .timestamp(ts)
                .build();
    }

    private static void appendPart(StringBuilder sb, String part) {
        if (sb.length() > 0) sb.append(" · ");
        sb.append(part);
    }

    private static boolean matches(ConsoleOpsAuditEvent ev, ConsoleOpsAuditQuery q) {
        if (hasText(q.getUsername()) && !q.getUsername().equalsIgnoreCase(String.valueOf(ev.getUsername()))) return false;
        if (hasText(q.getAction()) && !q.getAction().equalsIgnoreCase(String.valueOf(ev.getAction()))) return false;
        if (hasText(q.getRole()) && !q.getRole().equalsIgnoreCase(String.valueOf(ev.getRole()))) return false;
        if (hasText(q.getMethod()) && !q.getMethod().equalsIgnoreCase(String.valueOf(ev.getMethod()))) return false;
        if (q.getHttpStatus() != null && ev.getHttpStatus() != q.getHttpStatus()) return false;
        if (q.getFromMs() != null && (ev.getTimestamp() == null || ev.getTimestamp() < q.getFromMs())) return false;
        if (q.getToMs() != null && (ev.getTimestamp() == null || ev.getTimestamp() > q.getToMs())) return false;
        if (q.getMinCostMs() != null && (ev.getCostMs() == null || ev.getCostMs() < q.getMinCostMs())) return false;
        if (hasText(q.getConnId()) && !q.getConnId().equalsIgnoreCase(String.valueOf(ev.getConnId()))) return false;
        if (hasText(q.getConnName()) && !q.getConnName().equalsIgnoreCase(String.valueOf(ev.getConnName()))) return false;
        if (hasText(q.getIp()) && !q.getIp().equalsIgnoreCase(String.valueOf(ev.getIp()))) return false;
        if (hasText(q.getUriPrefix())) {
            String uri = ev.getUri() == null ? "" : ev.getUri();
            if (!uri.toLowerCase(Locale.ROOT).startsWith(q.getUriPrefix().toLowerCase(Locale.ROOT))) return false;
        }
        if (hasText(q.getKw())) {
            String kw = q.getKw().toLowerCase(Locale.ROOT);
            String joined = String.join(" ",
                    safe(ev.getUsername()), safe(ev.getDisplayName()), safe(ev.getUri()),
                    safe(ev.getAction()), safe(ev.getConnName()), safe(ev.getIp()), safe(ev.getDetail()))
                    .toLowerCase(Locale.ROOT);
            if (!joined.contains(kw)) return false;
        }
        return true;
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private static boolean hasText(String s) {
        return s != null && !s.trim().isEmpty();
    }

    private static String text(Object v) {
        return v == null ? null : String.valueOf(v);
    }
}
