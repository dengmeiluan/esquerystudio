import { describe, it, expect } from 'vitest';
import { createApp, h, nextTick } from 'vue';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import AuditObservabilityBar from '../components/AuditObservabilityBar.vue';
import {
  normalizeConsoleAudit,
  normalizeMcpAudit,
  computeAuditTelemetry,
  auditLatencyTone,
  buildAuditForensicText,
  buildAuditIncidentReportMarkdown,
  correlateAuditTrace,
  mergeUnifiedAuditStreams,
  AUDIT_SLOW_THRESHOLD_MS,
} from '../utils/auditTelemetry';

describe('统一审计可观测底座（auditTelemetry + AuditObservabilityBar）', () => {
  it('normalizeConsoleAudit 与 normalizeMcpAudit 产出同构 UnifiedAuditItem 并正确计算遥测指标', () => {
    const base = Date.UTC(2026, 10, 1, 10, 0, 0);
    const consoleItems = [
      normalizeConsoleAudit({
        timestamp: base, username: 'alice', displayName: 'Alice', role: 'ADMIN',
        source: 'console', action: 'HIGH_RISK', method: 'POST', uri: '/cluster/raw',
        connName: 'prod', ip: '10.0.0.1', httpStatus: 200, costMs: 120, detail: 'ok',
      }),
      normalizeConsoleAudit({
        timestamp: base + 60_000, username: 'bob', role: 'OPERATOR',
        source: 'mcp', action: 'MCP_DENIED', method: 'MCP', uri: 'es_documents:bulk',
        connName: 'prod', ip: '10.0.0.2', httpStatus: 403, costMs: 650,
        detail: 'error=TARGET_FORBIDDEN · requestId=req-1',
      }),
      normalizeConsoleAudit({
        timestamp: base + 120_000, username: 'sys', role: 'ADMIN',
        source: 'host', action: 'HOST_OP', method: 'POST', uri: '/host/job',
        connName: 'host', ip: '10.0.0.3', httpStatus: 500, costMs: 1200,
        detail: 'host fail',
      }),
    ];
    const summary = computeAuditTelemetry(consoleItems);
    expect(summary.total).toBe(3);
    expect(summary.okCount).toBe(1);
    expect(summary.failCount).toBe(2);
    expect(summary.successRate).toBe(33.3);
    expect(summary.highRiskCount).toBe(1);
    expect(summary.writeCount).toBe(1);
    expect(summary.slowCount).toBe(2);
    expect(summary.p50Ms).toBe(650);
    expect(summary.p95Ms).toBe(1200);
    expect(summary.maxMs).toBe(1200);
    expect(summary.uniqueActors).toBe(3);
    expect(summary.uniqueIps).toBe(3);
    expect(summary.sourceBreakdown).toEqual({ console: 1, mcp: 1, host: 1 });
    expect(summary.errorBreakdown.map(e => e.code)).toContain('TARGET_FORBIDDEN');
    expect(summary.errorBreakdown.map(e => e.code)).toContain('HTTP_500');
    expect(summary.buckets).toHaveLength(12);
    expect(summary.buckets.reduce((s, b) => s + b.total, 0)).toBe(3);

    const mcpItem = normalizeMcpAudit({
      at: base + 180_000, keyName: 'ci-key', keyPrefix: 'esq_mcp_1234', owner: 'alice', role: 'OPERATOR',
      method: 'tools/call', tool: 'es_sql:esql', ok: false, isWrite: true, connection: 'qa',
      ip: '10.0.0.9', ms: 540, errorCode: 'MCP_RATE_LIMITED', errorMessage: 'too fast', requestId: 'mcp-99',
    });
    expect(mcpItem.source).toBe('mcp');
    expect(mcpItem.isWrite).toBe(true);
    expect(mcpItem.errorCode).toBe('MCP_RATE_LIMITED');
    expect(mcpItem.ms).toBe(540);
    expect(auditLatencyTone(50)).toBe('');
    expect(auditLatencyTone(350)).toBe('warn');
    expect(auditLatencyTone(1050)).toBe('err');
    expect(AUDIT_SLOW_THRESHOLD_MS).toBe(500);

    const forensic = buildAuditForensicText(mcpItem);
    expect(forensic).toContain('source: mcp');
    expect(forensic).toContain('action: es_sql:esql');
    expect(forensic).toContain('errorCode: MCP_RATE_LIMITED');
    expect(forensic).toContain('requestId: mcp-99');
  });

  it('AuditObservabilityBar 渲染 KPI/时序图/芯片并发射筛选与双向关联事件', async () => {
    const base = Date.UTC(2026, 10, 1, 10, 0, 0);
    const items = [
      normalizeMcpAudit({ at: base, tool: 'es_sql:esql', ok: true, ms: 45, owner: 'demo', ip: '10.0.0.1', connection: 'prod' }),
      normalizeMcpAudit({ at: base + 10_000, tool: 'es_documents:bulk', ok: false, isWrite: true, ms: 820, errorCode: 'TARGET_FORBIDDEN', owner: 'bob', ip: '10.0.0.2', connection: 'prod' }),
    ];
    const summary = computeAuditTelemetry(items);
    const host = document.createElement('div');
    document.body.appendChild(host);
    const emitted: { crossLink: number; err: string[] } = { crossLink: 0, err: [] };
    const app = createApp({
      render: () => h(AuditObservabilityBar, {
        summary,
        showSourceFilter: true,
        crossLinkLabel: '在安全中心关联查看',
        onCrossLink: () => { emitted.crossLink += 1; },
        onSelectError: (code: string) => { emitted.err.push(code); },
      }),
    });
    try {
      app.mount(host);
      await nextTick();
      expect(host.textContent).toContain('50%');
      expect(host.textContent).toContain('TARGET_FORBIDDEN');
      expect(host.querySelectorAll('svg.aob-spark-svg rect').length).toBeGreaterThan(0);

      (host.querySelector('.aob-cross-btn') as HTMLButtonElement).click();
      await nextTick();
      expect(emitted.crossLink).toBe(1);

      (host.querySelector('.aob-chip.err') as HTMLButtonElement).click();
      await nextTick();
      expect(emitted.err).toEqual(['TARGET_FORBIDDEN']);
    } finally {
      app.unmount();
      host.remove();
    }
  });

  it('安全中心与 MCP 控制台共用同一单源可观测组件与闭环互联（零重复实现）', () => {
    const mcpSrc = readFileSync(join(__dirname, '..', 'components', 'McpPanel.vue'), 'utf8');
    const secSrc = readFileSync(join(__dirname, '..', 'views', 'SecurityView.vue'), 'utf8');
    expect(mcpSrc).toContain("import AuditObservabilityBar from './AuditObservabilityBar.vue'");
    expect(mcpSrc).toContain("from '../utils/auditTelemetry'");
    expect(mcpSrc).toContain('replayAuditTool');
    expect(mcpSrc).toContain('jumpToSecurityAudit');

    expect(secSrc).toContain("import AuditObservabilityBar from '../components/AuditObservabilityBar.vue'");
    expect(secSrc).toContain("from '../utils/auditTelemetry'");
    expect(secSrc).toContain('jumpToMcpAudit');
    expect(secSrc).toContain('copyDetailForensic');
    expect(secSrc).toContain('copySelectedForensic');
    expect(secSrc).toContain('MCP_DENIED');
    expect(secSrc).toContain("import AuditTraceModal from '../components/AuditTraceModal.vue'");
    expect(mcpSrc).toContain("import AuditTraceModal from './AuditTraceModal.vue'");
  });

  it('Step 10：风暴审计风险雷达与跨源链路关联（correlateAuditTrace）准确识别异常并汇聚人机事件', () => {
    const base = Date.UTC(2026, 10, 1, 10, 0, 0);
    const consoleEv = normalizeConsoleAudit({
      timestamp: base, username: 'alice', role: 'ADMIN', action: 'HIGH_RISK',
      uri: '/api/cluster/delete-index', httpStatus: 200, costMs: 1200, connName: 'prod', ip: '10.0.0.1',
      source: 'console', detail: 'requestId=req-7788',
    });
    const mcpSameReq = normalizeMcpAudit({
      at: base + 5000, owner: 'alice', role: 'ADMIN', tool: 'es_documents:bulk',
      ok: false, isWrite: true, ms: 900, errorCode: 'TARGET_FORBIDDEN', connection: 'prod', ip: '10.0.0.1',
      requestId: 'req-7788',
    });
    const mcpSameActor = normalizeMcpAudit({
      at: base + 20_000, owner: 'alice', role: 'ADMIN', tool: 'es_sql:esql',
      ok: true, ms: 45, connection: 'prod', ip: '10.0.0.1', requestId: 'req-9900',
    });
    const unrelated = normalizeMcpAudit({
      at: base + 40_000, owner: 'carol', role: 'VIEWER', tool: 'es_cluster:health',
      ok: true, ms: 12, connection: 'dev', ip: '10.9.9.9', requestId: 'req-0001',
    });
    const items = [consoleEv, mcpSameReq, mcpSameActor, unrelated];
    const summary = computeAuditTelemetry(items);
    expect(summary.riskSignals.some(s => s.code === 'DENIED_SPIKE')).toBe(true);
    expect(summary.riskSignals.some(s => s.code === 'SLOW_STORM')).toBe(true);
    expect(summary.riskSignals.some(s => s.code === 'DESTRUCTIVE_WRITE_CLUSTER')).toBe(true);

    const trace = correlateAuditTrace(items, consoleEv);
    expect(trace.length).toBe(3);
    expect(trace.some(n => n.matchReason === 'anchor' && n.item.source === 'console')).toBe(true);
    expect(trace.some(n => n.matchReason === 'requestId' && n.item.source === 'mcp')).toBe(true);
    expect(trace.some(n => n.matchReason === 'actor')).toBe(true);
  });

  it('Wave 3 风暴审计 2.0：主客热点（topActors/topIps）、跨源去重合流与 Markdown 法证报告导出', () => {
    const base = Date.UTC(2026, 10, 1, 12, 0, 0);
    const a1 = normalizeConsoleAudit({
      timestamp: base, username: 'alice', role: 'ADMIN', action: 'HIGH_RISK',
      uri: '/api/cluster/raw', httpStatus: 200, costMs: 620, connName: 'prod', ip: '10.0.0.1', source: 'console',
    });
    const m1 = normalizeMcpAudit({
      at: base + 1000, owner: 'alice', role: 'ADMIN', tool: 'es_documents:bulk',
      ok: false, isWrite: true, ms: 840, errorCode: 'TARGET_FORBIDDEN', connection: 'prod', ip: '10.0.0.1', requestId: 'r-1',
    });
    const m2 = normalizeMcpAudit({
      at: base + 2000, owner: 'bob', role: 'OPERATOR', tool: 'es_sql:esql',
      ok: true, isWrite: false, ms: 40, connection: 'qa', ip: '10.0.0.2', requestId: 'r-2',
    });
    const merged = mergeUnifiedAuditStreams([m1, m2], [a1, m1]);
    expect(merged).toHaveLength(3);
    expect(merged[0]!.ts).toBe(base + 2000);

    const summary = computeAuditTelemetry(merged);
    expect(summary.topActors[0]).toEqual({ actor: 'alice', count: 2, failCount: 1, highRiskCount: 1 });
    expect(summary.topIps[0]).toEqual({ ip: '10.0.0.1', count: 2, failCount: 1 });

    const md = buildAuditIncidentReportMarkdown('人机统一法证报告', summary, merged);
    expect(md).toContain('# 人机统一法证报告');
    expect(md).toContain('## 风险雷达预警');
    expect(md).toContain('## 高频操作人 Top2');
    expect(md).toContain('`alice`');
    expect(md).toContain('`10.0.0.1`');
    expect(md).toContain('| 时间 | 来源 | 操作人 |');
  });
});
