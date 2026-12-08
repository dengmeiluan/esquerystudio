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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 统一审计可观测性聚合底座（控制台安全操作审计 + MCP AI 调用审计共用同一套算法与契约）。
 *
 * <p>无论是人类用户在页面上执行的控制台操作（{@link ConsoleOpsAuditEvent}），还是 AI Agent
 * 通过 MCP 发起的工具调用（{@code McpCallAuditStore} 行），均投影为同一份 {@link Sample}
 * 模型并输出同构 {@code summary}：总览计数、成功率、P50/P95/峰值/均值耗时、慢操作数、写/高危数、
 * 唯一操作人/来源 IP/目标连接、热点动作/工具 Top8、错误分布 Top8 与渠道分布。</p>
 */
public final class AuditSummaryAggregator {

    public static final long DEFAULT_SLOW_MS = 500L;

    private AuditSummaryAggregator() {
    }

    /** 归一化审计样本（页面操作与 MCP 调用的公共抽象）。 */
    public static final class Sample {
        public final String actor;
        public final String keyId;
        public final String action;
        public final boolean ok;
        public final Long costMs;
        public final boolean write;
        public final boolean highRisk;
        public final String connection;
        public final String ip;
        public final String errorCode;
        public final String source;

        public Sample(String actor, String keyId, String action, boolean ok, Long costMs,
                      boolean write, boolean highRisk, String connection, String ip,
                      String errorCode, String source) {
            this.actor = actor;
            this.keyId = keyId;
            this.action = action;
            this.ok = ok;
            this.costMs = costMs;
            this.write = write;
            this.highRisk = highRisk;
            this.connection = connection;
            this.ip = ip;
            this.errorCode = errorCode;
            this.source = source;
        }
    }

    /** 汇总控制台安全操作审计记录（含并入的 MCP / 宿主记录）。 */
    public static Map<String, Object> summarizeConsoleEvents(List<ConsoleOpsAuditEvent> records) {
        List<Sample> samples = new ArrayList<>(records == null ? 0 : records.size());
        if (records != null) {
            for (ConsoleOpsAuditEvent e : records) {
                if (e == null) continue;
                int st = e.getHttpStatus();
                String act = e.getAction() == null ? "" : e.getAction();
                boolean denied = "PAGE_DENIED".equals(act) || "MCP_DENIED".equals(act) || "LOGIN_FAIL".equals(act);
                boolean ok = !denied && (st == 0 || st < 400);
                boolean highRisk = "HIGH_RISK".equals(act);
                boolean write = highRisk || "WRITE".equals(act) || "MCP_WRITE".equals(act);
                String errCode = ok ? null : (denied ? act : ("HTTP_" + st));
                String targetAction = "mcp".equalsIgnoreCase(e.getSource()) && hasText(e.getUri())
                        ? e.getUri() : (hasText(act) ? act : (hasText(e.getUri()) ? e.getUri() : "UNKNOWN"));
                String conn = hasText(e.getConnName()) ? e.getConnName() : e.getConnId();
                String src = hasText(e.getSource()) ? e.getSource() : "console";
                samples.add(new Sample(e.getUsername(), null, targetAction, ok, e.getCostMs(),
                        write, highRisk, conn, e.getIp(), errCode, src));
            }
        }
        return aggregate(samples);
    }

    /** 汇总 MCP 调用审计记录（与控制台审计输出同构 summary，并附 topTools 兼容别名）。 */
    public static Map<String, Object> summarizeMcpCalls(List<Map<String, Object>> rows) {
        List<Sample> samples = new ArrayList<>(rows == null ? 0 : rows.size());
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                if (row == null) continue;
                boolean ok = Boolean.TRUE.equals(row.get("ok"));
                Long ms = row.get("ms") instanceof Number ? Math.max(0L, ((Number) row.get("ms")).longValue()) : null;
                boolean write = Boolean.TRUE.equals(row.get("isWrite"));
                String actor = text(row.get("owner"));
                if (!hasText(actor)) actor = text(row.get("keyName"));
                String tool = text(row.get("tool"));
                if (!hasText(tool)) tool = text(row.get("method"));
                if (!hasText(tool)) tool = "unknown";
                String errCode = ok ? null : (hasText(text(row.get("errorCode"))) ? text(row.get("errorCode")) : "FAILED");
                samples.add(new Sample(actor, text(row.get("keyId")), tool, ok, ms,
                        write, false, text(row.get("connection")), text(row.get("ip")), errCode, "mcp"));
            }
        }
        Map<String, Object> summary = aggregate(samples);
        /* 兼容 MCP 端既有 topTools 键名（与 topActions 同源、零重复计算） */
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> topActions = (List<Map<String, Object>>) summary.get("topActions");
        List<Map<String, Object>> topTools = new ArrayList<>(topActions.size());
        for (Map<String, Object> item : topActions) {
            Map<String, Object> copy = new LinkedHashMap<>(item);
            copy.put("tool", item.get("action"));
            topTools.add(copy);
        }
        summary.put("topTools", topTools);
        return summary;
    }

    /** 核心单源聚合引擎：分位延迟、热点、错误分布与渠道分布。 */
    public static Map<String, Object> aggregate(List<Sample> samples) {
        int total = samples == null ? 0 : samples.size();
        int okCount = 0;
        int failCount = 0;
        int slowCount = 0;
        int writeCount = 0;
        int highRiskCount = 0;
        long sumMs = 0L;
        long maxMs = 0L;
        long[] durations = new long[total];
        int durCount = 0;
        Set<String> uniqueActors = new LinkedHashSet<>();
        Set<String> uniqueIps = new LinkedHashSet<>();
        Set<String> uniqueKeys = new LinkedHashSet<>();
        Set<String> uniqueConnections = new LinkedHashSet<>();
        Map<String, long[]> actionStats = new LinkedHashMap<>(); // [count, failCount, sumMs, durCount]
        Map<String, int[]> actorStats = new LinkedHashMap<>();   // [count, failCount, highRiskCount]
        Map<String, int[]> ipStats = new LinkedHashMap<>();      // [count, failCount]
        Map<String, Integer> errorCounts = new LinkedHashMap<>();
        Map<String, Integer> sourceCounts = new LinkedHashMap<>();

        if (samples != null) {
            for (Sample s : samples) {
                if (s.ok) {
                    okCount++;
                } else {
                    failCount++;
                    String code = hasText(s.errorCode) ? s.errorCode.trim() : "FAILED";
                    errorCounts.put(code, errorCounts.getOrDefault(code, 0) + 1);
                }
                if (s.write) writeCount++;
                if (s.highRisk) highRiskCount++;
                if (s.costMs != null && s.costMs >= 0L) {
                    long ms = s.costMs;
                    durations[durCount++] = ms;
                    sumMs += ms;
                    if (ms > maxMs) maxMs = ms;
                    if (ms >= DEFAULT_SLOW_MS) slowCount++;
                }
                if (hasText(s.actor)) {
                    String aKey = s.actor.trim();
                    uniqueActors.add(aKey);
                    int[] ast = actorStats.computeIfAbsent(aKey, k -> new int[3]);
                    ast[0]++;
                    if (!s.ok) ast[1]++;
                    if (s.highRisk) ast[2]++;
                }
                if (hasText(s.ip)) {
                    String ipKey = s.ip.trim();
                    uniqueIps.add(ipKey);
                    int[] ist = ipStats.computeIfAbsent(ipKey, k -> new int[2]);
                    ist[0]++;
                    if (!s.ok) ist[1]++;
                }
                if (hasText(s.keyId)) uniqueKeys.add(s.keyId.trim());
                if (hasText(s.connection)) uniqueConnections.add(s.connection.trim());
                String src = hasText(s.source) ? s.source.trim() : "console";
                sourceCounts.put(src, sourceCounts.getOrDefault(src, 0) + 1);
                String act = hasText(s.action) ? s.action.trim() : "unknown";
                long[] st = actionStats.computeIfAbsent(act, k -> new long[4]);
                st[0]++;
                if (!s.ok) st[1]++;
                if (s.costMs != null && s.costMs >= 0L) {
                    st[2] += s.costMs;
                    st[3]++;
                }
            }
        }

        long p50Ms = 0L;
        long p95Ms = 0L;
        long avgMs = 0L;
        if (durCount > 0) {
            Arrays.sort(durations, 0, durCount);
            p50Ms = durations[(int) Math.min(durCount - 1, Math.floor((durCount - 1) * 0.50))];
            p95Ms = durations[(int) Math.min(durCount - 1, Math.ceil((durCount - 1) * 0.95))];
            avgMs = Math.round((double) sumMs / durCount);
        }
        double successRate = total == 0 ? 100.0 : Math.round((okCount * 1000.0) / total) / 10.0;

        List<Map<String, Object>> topActions = new ArrayList<>();
        actionStats.entrySet().stream()
                .sorted((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0]))
                .limit(8)
                .forEach(e -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("action", e.getKey());
                    item.put("count", e.getValue()[0]);
                    item.put("failCount", e.getValue()[1]);
                    item.put("avgMs", e.getValue()[3] == 0 ? 0L : Math.round((double) e.getValue()[2] / e.getValue()[3]));
                    topActions.add(item);
                });

        List<Map<String, Object>> errorBreakdown = new ArrayList<>();
        errorCounts.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                .limit(8)
                .forEach(e -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("code", e.getKey());
                    item.put("count", e.getValue());
                    errorBreakdown.add(item);
                });

        List<Map<String, Object>> topActors = new ArrayList<>();
        actorStats.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue()[0], a.getValue()[0]))
                .limit(6)
                .forEach(e -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("actor", e.getKey());
                    item.put("count", e.getValue()[0]);
                    item.put("failCount", e.getValue()[1]);
                    item.put("highRiskCount", e.getValue()[2]);
                    topActors.add(item);
                });

        List<Map<String, Object>> topIps = new ArrayList<>();
        ipStats.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue()[0], a.getValue()[0]))
                .limit(6)
                .forEach(e -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("ip", e.getKey());
                    item.put("count", e.getValue()[0]);
                    item.put("failCount", e.getValue()[1]);
                    topIps.add(item);
                });

        List<Map<String, Object>> riskSignals = buildRiskSignals(
                total, failCount, slowCount, writeCount, highRiskCount, p95Ms, errorCounts);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total", total);
        summary.put("okCount", okCount);
        summary.put("failCount", failCount);
        summary.put("successRate", successRate);
        summary.put("avgMs", avgMs);
        summary.put("p50Ms", p50Ms);
        summary.put("p95Ms", p95Ms);
        summary.put("maxMs", maxMs);
        summary.put("slowCount", slowCount);
        summary.put("writeCount", writeCount);
        summary.put("highRiskCount", highRiskCount);
        summary.put("uniqueActors", uniqueActors.size());
        summary.put("uniqueIps", uniqueIps.size());
        summary.put("uniqueKeys", uniqueKeys.size());
        summary.put("uniqueConnections", uniqueConnections.size());
        summary.put("topActions", topActions);
        summary.put("topActors", topActors);
        summary.put("topIps", topIps);
        summary.put("errorBreakdown", errorBreakdown);
        summary.put("sourceBreakdown", sourceCounts);
        summary.put("riskSignals", riskSignals);
        return summary;
    }

    /** 统一风险雷达规则：与前端 auditTelemetry.ts 同口径输出可行动的风暴审计风险信号。 */
    private static List<Map<String, Object>> buildRiskSignals(
            int total, int failCount, int slowCount, int writeCount, int highRiskCount,
            long p95Ms, Map<String, Integer> errorCounts) {
        List<Map<String, Object>> signals = new ArrayList<>();
        if (total <= 0) return signals;

        int deniedCount = 0;
        for (Map.Entry<String, Integer> e : errorCounts.entrySet()) {
            String k = e.getKey();
            if ("PAGE_DENIED".equals(k) || "MCP_DENIED".equals(k) || "LOGIN_FAIL".equals(k)
                    || "TARGET_FORBIDDEN".equals(k) || "MCP_UNAUTHORIZED".equals(k)
                    || "HTTP_401".equals(k) || "HTTP_403".equals(k)) {
                deniedCount += e.getValue();
            }
        }
        if (deniedCount >= 2 || (deniedCount >= 1 && total <= 5)) {
            signals.add(riskSignal("DENIED_SPIKE", deniedCount >= 3 ? "err" : "warn",
                    "鉴权/越权拒绝信号",
                    "当前窗口出现 " + deniedCount + " 次拒绝或鉴权失败（含页面越权/MCP 只读限制）",
                    deniedCount, "fail"));
        }
        if (total >= 4 && failCount * 100 >= total * 25) {
            int pct = Math.round((failCount * 100f) / total);
            signals.add(riskSignal("ERROR_RATE_HIGH", pct >= 50 ? "err" : "warn",
                    "异常率偏高 (" + pct + "%)",
                    failCount + "/" + total + " 条记录失败，建议按异常码下钻定位根因",
                    failCount, "fail"));
        }
        if (slowCount >= 2 || p95Ms >= 1000L) {
            signals.add(riskSignal("SLOW_STORM", p95Ms >= 2000L ? "err" : "warn",
                    "慢操作聚集 (P95 " + p95Ms + "ms)",
                    "共 " + slowCount + " 条 ≥" + DEFAULT_SLOW_MS + "ms 慢调用/操作",
                    Math.max(slowCount, 1), "slow"));
        }
        if (highRiskCount >= 1 || writeCount >= 3) {
            signals.add(riskSignal("DESTRUCTIVE_WRITE_CLUSTER", highRiskCount >= 1 ? "err" : "warn",
                    highRiskCount >= 1 ? "含高危变更操作" : "写变更密集",
                    "高危 " + highRiskCount + " 次 · 写操作 " + writeCount + " 次，建议核查变更归属与审批",
                    highRiskCount >= 1 ? highRiskCount : writeCount, "risk"));
        }
        return signals;
    }

    private static Map<String, Object> riskSignal(
            String code, String severity, String title, String detail, int count, String filterHint) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("severity", severity);
        m.put("title", title);
        m.put("detail", detail);
        m.put("count", count);
        m.put("filterHint", filterHint);
        return m;
    }

    private static boolean hasText(String s) {
        return s != null && !s.trim().isEmpty();
    }

    private static String text(Object v) {
        return v == null ? null : String.valueOf(v);
    }
}
