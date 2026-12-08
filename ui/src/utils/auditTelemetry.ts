/*
 * 统一审计可观测性底座（页面安全操作审计 + MCP AI 调用审计共用同一套纯计算引擎与数据模型）。
 *
 * 设计目标：
 * - 单一真源：SecurityView（控制台安全审计）与 McpPanel（MCP 调用审计）均投影为 UnifiedAuditItem，
 *   共用 computeAuditTelemetry() 计算总览、成功率、P50/P95/峰值/均值耗时、慢操作数、写/高危数、
 *   唯一操作人/IP/连接、热点动作 Top6、错误分布 Top6、渠道分布与 12 桶时序直方图。
 * - 零重复代码：两套审计不再各自维护一套聚合算法或两套 KPI 展示逻辑。
 */

export type AuditSourceKind = 'console' | 'mcp' | 'host';

export interface UnifiedAuditItem {
  ts: number;
  actor: string;
  role: string;
  source: AuditSourceKind;
  action: string;
  target: string;
  ok: boolean;
  ms: number | null;
  isWrite: boolean;
  isHighRisk: boolean;
  connection: string;
  ip: string;
  errorCode: string;
  errorMessage: string;
  requestId: string;
  transport?: string;
  keyName?: string;
  keyPrefix?: string;
  raw?: any;
}

export interface AuditActionStat {
  action: string;
  count: number;
  failCount: number;
  avgMs: number;
}

export interface AuditErrorStat {
  code: string;
  count: number;
}

export interface AuditActorStat {
  actor: string;
  count: number;
  failCount: number;
  highRiskCount: number;
}

export interface AuditIpStat {
  ip: string;
  count: number;
  failCount: number;
}

export interface AuditTimeBucket {
  startTs: number;
  endTs: number;
  total: number;
  fail: number;
  heightPct: number;
  failPct: number;
}

export interface AuditRiskSignal {
  code: string;
  severity: 'err' | 'warn';
  title: string;
  detail: string;
  count: number;
  filterHint: 'fail' | 'slow' | 'risk';
}

export interface CorrelatedAuditNode {
  item: UnifiedAuditItem;
  isAnchor: boolean;
  matchReason: 'anchor' | 'requestId' | 'actor' | 'ip' | 'connection';
}

export interface AuditTelemetrySummary {
  total: number;
  okCount: number;
  failCount: number;
  successRate: number | null;
  durCount: number;
  avgMs: number;
  p50Ms: number;
  p95Ms: number;
  maxMs: number;
  slowCount: number;
  writeCount: number;
  highRiskCount: number;
  uniqueActors: number;
  uniqueIps: number;
  uniqueConnections: number;
  latestTs: number | null;
  topActions: AuditActionStat[];
  topActors: AuditActorStat[];
  topIps: AuditIpStat[];
  errorBreakdown: AuditErrorStat[];
  sourceBreakdown: Record<AuditSourceKind, number>;
  buckets: AuditTimeBucket[];
  riskSignals: AuditRiskSignal[];
}

export const AUDIT_SLOW_THRESHOLD_MS = 500;

function toEpochMs(v: any): number {
  if (typeof v === 'number' && Number.isFinite(v)) return v;
  const parsed = Date.parse(String(v ?? ''));
  return Number.isFinite(parsed) ? parsed : 0;
}

function toMsOrNull(v: any): number | null {
  if (v == null || v === '') return null;
  const n = Number(v);
  return Number.isFinite(n) && n >= 0 ? Math.round(n) : null;
}

/** 将安全中心操作审计行（ConsoleOpsAuditEvent 线缆对象）归一化为 UnifiedAuditItem。 */
export function normalizeConsoleAudit(row: any): UnifiedAuditItem {
  const act = String(row?.action || '').trim();
  const status = Number(row?.httpStatus ?? 0);
  const srcRaw = String(row?.source || 'console').trim().toLowerCase();
  const source: AuditSourceKind = srcRaw === 'mcp' ? 'mcp' : srcRaw === 'host' ? 'host' : 'console';
  const denied = act === 'PAGE_DENIED' || act === 'MCP_DENIED' || act === 'LOGIN_FAIL';
  const ok = !denied && (status === 0 || status < 400);
  const isHighRisk = act === 'HIGH_RISK';
  const isWrite = isHighRisk || act === 'WRITE' || act === 'MCP_WRITE';
  const target = String(row?.uri || act || '').trim();
  const detail = String(row?.detail || '');
  const reqMatch = /requestId=([^\s·]+)/.exec(detail);
  const errMatch = /error=([A-Z0-9_]+)/.exec(detail);
  const errorCode = ok ? '' : (errMatch?.[1] || (denied ? act : (status >= 400 ? `HTTP_${status}` : 'FAILED')));

  return {
    ts: toEpochMs(row?.timestamp),
    actor: String(row?.displayName || row?.username || '').trim(),
    role: String(row?.role || '').trim(),
    source,
    action: source === 'mcp' && target ? target : (act || target || 'UNKNOWN'),
    target,
    ok,
    ms: toMsOrNull(row?.costMs),
    isWrite,
    isHighRisk,
    connection: String(row?.connName || row?.connId || '').trim(),
    ip: String(row?.ip || '').trim(),
    errorCode,
    errorMessage: ok ? '' : detail.slice(0, 200),
    requestId: reqMatch?.[1] || '',
    raw: row,
  };
}

/** 将 MCP 调用审计行（McpCallAuditStore 记录）归一化为 UnifiedAuditItem。 */
export function normalizeMcpAudit(call: any): UnifiedAuditItem {
  const ok = call?.ok !== false;
  const tool = String(call?.tool || call?.method || 'unknown').trim();
  const isWrite = call?.isWrite === true;
  const errorCode = ok ? '' : String(call?.errorCode || 'FAILED').trim();
  return {
    ts: toEpochMs(call?.at),
    actor: String(call?.owner || call?.keyName || '').trim(),
    role: String(call?.role || '').trim(),
    source: 'mcp',
    action: tool,
    target: String(call?.method || tool).trim(),
    ok,
    ms: toMsOrNull(call?.ms),
    isWrite,
    isHighRisk: false,
    connection: String(call?.connection || '').trim(),
    ip: String(call?.ip || call?.host || '').trim(),
    errorCode,
    errorMessage: String(call?.errorMessage || '').trim(),
    requestId: String(call?.requestId || '').trim(),
    transport: String(call?.transport || (call?.origin ? 'browser' : call?.pid ? 'stdio' : 'http')),
    keyName: String(call?.keyName || '').trim(),
    keyPrefix: String(call?.keyPrefix || '').trim(),
    raw: call,
  };
}

/** 单源核心可观测性聚合：P50/P95/Max/Avg + 热点动作 + 错误分布 + 渠道分布 + 12 桶时序。 */
export function computeAuditTelemetry(items: readonly UnifiedAuditItem[], bucketCount = 12): AuditTelemetrySummary {
  const total = items.length;
  let okCount = 0;
  let failCount = 0;
  let slowCount = 0;
  let writeCount = 0;
  let highRiskCount = 0;
  let sumMs = 0;
  let maxMs = 0;
  let latestTs: number | null = null;
  const durations: number[] = [];
  const actors = new Set<string>();
  const ips = new Set<string>();
  const connections = new Set<string>();
  const actionMap = new Map<string, { action: string; count: number; failCount: number; sumMs: number; durCount: number }>();
  const actorMap = new Map<string, AuditActorStat>();
  const ipMap = new Map<string, AuditIpStat>();
  const errorMap = new Map<string, number>();
  const sourceBreakdown: Record<AuditSourceKind, number> = { console: 0, mcp: 0, host: 0 };

  let minTs = Number.POSITIVE_INFINITY;
  let maxTs = 0;

  for (const item of items) {
    if (item.ok) {
      okCount += 1;
    } else {
      failCount += 1;
      const code = item.errorCode || 'FAILED';
      errorMap.set(code, (errorMap.get(code) || 0) + 1);
    }
    if (item.isWrite) writeCount += 1;
    if (item.isHighRisk) highRiskCount += 1;
    if (item.ms != null && item.ms >= 0) {
      durations.push(item.ms);
      sumMs += item.ms;
      if (item.ms > maxMs) maxMs = item.ms;
      if (item.ms >= AUDIT_SLOW_THRESHOLD_MS) slowCount += 1;
    }
    if (item.actor) {
      actors.add(item.actor);
      const a = actorMap.get(item.actor) || { actor: item.actor, count: 0, failCount: 0, highRiskCount: 0 };
      a.count += 1;
      if (!item.ok) a.failCount += 1;
      if (item.isHighRisk) a.highRiskCount += 1;
      actorMap.set(item.actor, a);
    }
    if (item.ip) {
      ips.add(item.ip);
      const p = ipMap.get(item.ip) || { ip: item.ip, count: 0, failCount: 0 };
      p.count += 1;
      if (!item.ok) p.failCount += 1;
      ipMap.set(item.ip, p);
    }
    if (item.connection) connections.add(item.connection);
    sourceBreakdown[item.source] = (sourceBreakdown[item.source] || 0) + 1;

    if (item.ts > 0) {
      if (latestTs == null || item.ts > latestTs) latestTs = item.ts;
      if (item.ts < minTs) minTs = item.ts;
      if (item.ts > maxTs) maxTs = item.ts;
    }

    const key = item.action || 'unknown';
    const cur = actionMap.get(key) || { action: key, count: 0, failCount: 0, sumMs: 0, durCount: 0 };
    cur.count += 1;
    if (!item.ok) cur.failCount += 1;
    if (item.ms != null && item.ms >= 0) {
      cur.sumMs += item.ms;
      cur.durCount += 1;
    }
    actionMap.set(key, cur);
  }

  durations.sort((a, b) => a - b);
  const durCount = durations.length;
  const p50Ms = durCount ? durations[Math.min(durCount - 1, Math.floor((durCount - 1) * 0.5))] : 0;
  const p95Ms = durCount ? durations[Math.min(durCount - 1, Math.ceil((durCount - 1) * 0.95))] : 0;
  const avgMs = durCount ? Math.round(sumMs / durCount) : 0;
  const successRate = total ? Math.round((okCount / total) * 1000) / 10 : null;

  const topActions: AuditActionStat[] = [...actionMap.values()]
    .sort((a, b) => b.count - a.count)
    .slice(0, 6)
    .map(a => ({
      action: a.action,
      count: a.count,
      failCount: a.failCount,
      avgMs: a.durCount ? Math.round(a.sumMs / a.durCount) : 0,
    }));

  const topActors: AuditActorStat[] = [...actorMap.values()]
    .sort((a, b) => b.count - a.count || b.failCount - a.failCount)
    .slice(0, 6);

  const topIps: AuditIpStat[] = [...ipMap.values()]
    .sort((a, b) => b.count - a.count || b.failCount - a.failCount)
    .slice(0, 6);

  const errorBreakdown: AuditErrorStat[] = [...errorMap.entries()]
    .sort((a, b) => b[1] - a[1])
    .slice(0, 6)
    .map(([code, count]) => ({ code, count }));

  /* 12 桶时序直方图（让用户一眼看出操作突刺与异常聚集窗口） */
  const n = Math.max(4, Math.min(24, bucketCount));
  const rawBuckets = Array.from({ length: n }, () => ({ startTs: 0, endTs: 0, total: 0, fail: 0 }));
  if (total > 0 && Number.isFinite(minTs) && maxTs >= minTs) {
    const span = Math.max(1000, maxTs - minTs);
    const step = span / n;
    for (let i = 0; i < n; i += 1) {
      rawBuckets[i].startTs = Math.round(minTs + i * step);
      rawBuckets[i].endTs = Math.round(minTs + (i + 1) * step);
    }
    for (const item of items) {
      if (item.ts <= 0) continue;
      const idx = Math.min(n - 1, Math.max(0, Math.floor(((item.ts - minTs) / span) * n)));
      rawBuckets[idx].total += 1;
      if (!item.ok) rawBuckets[idx].fail += 1;
    }
  }
  const peakBucket = rawBuckets.reduce((m, b) => Math.max(m, b.total), 0);
  const buckets: AuditTimeBucket[] = rawBuckets.map(b => ({
    ...b,
    heightPct: peakBucket > 0 ? Math.max(b.total > 0 ? 12 : 0, Math.round((b.total / peakBucket) * 100)) : 0,
    failPct: peakBucket > 0 ? Math.round((b.fail / peakBucket) * 100) : 0,
  }));

  const riskSignals: AuditRiskSignal[] = [];
  if (total > 0) {
    let deniedCount = 0;
    for (const [k, cnt] of errorMap.entries()) {
      if (k === 'PAGE_DENIED' || k === 'MCP_DENIED' || k === 'LOGIN_FAIL'
        || k === 'TARGET_FORBIDDEN' || k === 'MCP_UNAUTHORIZED' || k === 'HTTP_401' || k === 'HTTP_403') {
        deniedCount += cnt;
      }
    }
    if (deniedCount >= 2 || (deniedCount >= 1 && total <= 5)) {
      riskSignals.push({
        code: 'DENIED_SPIKE',
        severity: deniedCount >= 3 ? 'err' : 'warn',
        title: '鉴权/越权拒绝信号',
        detail: `当前窗口出现 ${deniedCount} 次拒绝或鉴权失败（含页面越权/MCP 只读限制）`,
        count: deniedCount,
        filterHint: 'fail',
      });
    }
    if (total >= 4 && failCount * 100 >= total * 25) {
      const pct = Math.round((failCount * 100) / total);
      riskSignals.push({
        code: 'ERROR_RATE_HIGH',
        severity: pct >= 50 ? 'err' : 'warn',
        title: `异常率偏高 (${pct}%)`,
        detail: `${failCount}/${total} 条记录失败，建议按异常码下钻定位根因`,
        count: failCount,
        filterHint: 'fail',
      });
    }
    if (slowCount >= 2 || p95Ms >= 1000) {
      riskSignals.push({
        code: 'SLOW_STORM',
        severity: p95Ms >= 2000 ? 'err' : 'warn',
        title: `慢操作聚集 (P95 ${p95Ms}ms)`,
        detail: `共 ${slowCount} 条 ≥${AUDIT_SLOW_THRESHOLD_MS}ms 慢调用/操作`,
        count: Math.max(slowCount, 1),
        filterHint: 'slow',
      });
    }
    if (highRiskCount >= 1 || writeCount >= 3) {
      riskSignals.push({
        code: 'DESTRUCTIVE_WRITE_CLUSTER',
        severity: highRiskCount >= 1 ? 'err' : 'warn',
        title: highRiskCount >= 1 ? '含高危变更操作' : '写变更密集',
        detail: `高危 ${highRiskCount} 次 · 写操作 ${writeCount} 次，建议核查变更归属与审批`,
        count: highRiskCount >= 1 ? highRiskCount : writeCount,
        filterHint: 'risk',
      });
    }
  }

  return {
    total,
    okCount,
    failCount,
    successRate,
    durCount,
    avgMs,
    p50Ms,
    p95Ms,
    maxMs,
    slowCount,
    writeCount,
    highRiskCount,
    uniqueActors: actors.size,
    uniqueIps: ips.size,
    uniqueConnections: connections.size,
    latestTs,
    topActions,
    topActors,
    topIps,
    errorBreakdown,
    sourceBreakdown,
    buckets,
    riskSignals,
  };
}

/**
 * 跨源链路关联：按 requestId > actor > ip > connection 在 ±30 分钟窗口内汇聚
 * 人类控制台操作与 AI MCP 调用为同一条时序链路，供 AuditTraceModal 单源展示。
 */
export function correlateAuditTrace(
  items: readonly UnifiedAuditItem[],
  anchor: UnifiedAuditItem,
  windowMs = 30 * 60_000,
): CorrelatedAuditNode[] {
  const out: CorrelatedAuditNode[] = [];
  const anchorTs = anchor.ts || 0;
  for (const item of items) {
    const isAnchor = item === anchor
      || (item.ts === anchor.ts && item.action === anchor.action && item.actor === anchor.actor && item.requestId === anchor.requestId);
    if (isAnchor) {
      out.push({ item, isAnchor: true, matchReason: 'anchor' });
      continue;
    }
    if (anchor.requestId && item.requestId && item.requestId === anchor.requestId) {
      out.push({ item, isAnchor: false, matchReason: 'requestId' });
      continue;
    }
    if (anchorTs > 0 && item.ts > 0 && Math.abs(item.ts - anchorTs) > windowMs) continue;
    if (anchor.actor && item.actor && item.actor === anchor.actor) {
      out.push({ item, isAnchor: false, matchReason: 'actor' });
    } else if (anchor.ip && item.ip && item.ip === anchor.ip) {
      out.push({ item, isAnchor: false, matchReason: 'ip' });
    } else if (anchor.connection && item.connection && item.connection === anchor.connection) {
      out.push({ item, isAnchor: false, matchReason: 'connection' });
    }
  }
  out.sort((a, b) => (b.item.ts || 0) - (a.item.ts || 0));
  return out;
}

/** 延迟分档语义：≥1000ms err，≥300ms warn。 */
export function auditLatencyTone(ms: number | null | undefined): '' | 'warn' | 'err' {
  if (ms == null || !Number.isFinite(ms)) return '';
  if (ms >= 1000) return 'err';
  if (ms >= 300) return 'warn';
  return '';
}

/** 构造统一法证排障包文本（页面操作与 MCP 调用同一排障格式，可直接贴工单/飞书）。 */
export function buildAuditForensicText(item: UnifiedAuditItem): string {
  const lines = [
    `time: ${item.ts ? new Date(item.ts).toISOString() : '—'}`,
    `source: ${item.source}`,
    `actor: ${item.actor || '—'}${item.role ? ' (' + item.role + ')' : ''}`,
    `action: ${item.action}${item.target && item.target !== item.action ? ' · ' + item.target : ''}`,
    `connection: ${item.connection || 'host'} (${item.isHighRisk ? 'high-risk' : item.isWrite ? 'write' : 'read'})`,
    `status: ${item.ok ? 'ok' : 'failed'}${item.ms != null ? ' · ' + item.ms + 'ms' : ''}`,
  ];
  if (item.errorCode) lines.push(`errorCode: ${item.errorCode}`);
  if (item.errorMessage) lines.push(`errorMessage: ${item.errorMessage}`);
  if (item.keyPrefix) lines.push(`key: ${item.keyName || '—'} (${item.keyPrefix})`);
  if (item.transport) lines.push(`transport: ${item.transport}`);
  if (item.ip) lines.push(`ip: ${item.ip}`);
  if (item.requestId) lines.push(`requestId: ${item.requestId}`);
  return lines.join('\n');
}

/** 合并跨源审计流（控制台操作 + MCP 调用去重并按时间倒序排列），用于全链路追踪。 */
export function mergeUnifiedAuditStreams(
  primary: readonly UnifiedAuditItem[],
  secondary: readonly UnifiedAuditItem[],
): UnifiedAuditItem[] {
  const seen = new Set<string>();
  const out: UnifiedAuditItem[] = [];
  const keyOf = (i: UnifiedAuditItem) =>
    `${i.source}|${i.ts}|${i.action}|${i.actor}|${i.requestId || i.target}`;
  for (const list of [primary, secondary]) {
    for (const item of list || []) {
      const k = keyOf(item);
      if (seen.has(k)) continue;
      seen.add(k);
      out.push(item);
    }
  }
  out.sort((a, b) => (b.ts || 0) - (a.ts || 0));
  return out;
}

/** 生成统一风暴审计 Markdown 法证报告（安全中心 + MCP 控制台 + 链路追踪弹窗三处单源复用）。 */
export function buildAuditIncidentReportMarkdown(
  title: string,
  summary: AuditTelemetrySummary,
  items: readonly UnifiedAuditItem[],
  maxRows = 50,
): string {
  const esc = (s: unknown) => String(s ?? '—').replace(/\|/g, '\\|').replace(/[\r\n]+/g, ' ');
  const lines: string[] = [
    `# ${title}`,
    '',
    `- 生成时间：${new Date().toISOString()}`,
    `- 样本总量：${summary.total} 条（成功 ${summary.okCount} · 异常 ${summary.failCount} · 成功率 ${summary.successRate == null ? '—' : summary.successRate + '%'}）`,
    `- 渠道分布：控制台 ${summary.sourceBreakdown.console} · MCP AI ${summary.sourceBreakdown.mcp} · 宿主 ${summary.sourceBreakdown.host}`,
    `- 耗时分布：P50 ${summary.p50Ms}ms · P95 ${summary.p95Ms}ms · 峰值 ${summary.maxMs}ms · 慢操作 ${summary.slowCount} 条`,
    `- 变更与覆盖：写操作 ${summary.writeCount} · 高危 ${summary.highRiskCount} · 操作人 ${summary.uniqueActors} · 来源 IP ${summary.uniqueIps} · 目标集群 ${summary.uniqueConnections}`,
  ];
  if (summary.riskSignals.length) {
    lines.push('', '## 风险雷达预警');
    for (const r of summary.riskSignals) {
      lines.push(`- **[${r.severity.toUpperCase()}] ${r.title}** (${r.count})：${r.detail}`);
    }
  }
  if (summary.topActors.length) {
    lines.push('', '## 高频操作人 Top' + summary.topActors.length);
    for (const a of summary.topActors) {
      lines.push(`- \`${a.actor}\`：${a.count} 次${a.failCount ? `（异常 ${a.failCount}）` : ''}${a.highRiskCount ? `（高危 ${a.highRiskCount}）` : ''}`);
    }
  }
  if (summary.topIps.length) {
    lines.push('', '## 高频来源 IP Top' + summary.topIps.length);
    for (const p of summary.topIps) {
      lines.push(`- \`${p.ip}\`：${p.count} 次${p.failCount ? `（异常 ${p.failCount}）` : ''}`);
    }
  }
  if (summary.errorBreakdown.length) {
    lines.push('', '## 异常码分布');
    for (const e of summary.errorBreakdown) {
      lines.push(`- \`${e.code}\`：${e.count} 次`);
    }
  }
  lines.push('', `## 审计事件明细（前 ${Math.min(items.length, maxRows)} / ${items.length} 条）`, '');
  lines.push('| 时间 | 来源 | 操作人 | 动作 / 工具 | 集群 | IP | 状态 | 耗时 | requestId |');
  lines.push('| --- | --- | --- | --- | --- | --- | --- | --- | --- |');
  for (const it of items.slice(0, maxRows)) {
    const ts = it.ts ? new Date(it.ts).toISOString() : '—';
    const st = it.ok ? 'OK' : (it.errorCode || 'FAILED');
    lines.push(`| ${esc(ts)} | ${esc(it.source)} | ${esc(it.actor || '—')} | \`${esc(it.action)}\` | ${esc(it.connection || 'host')} | ${esc(it.ip || '—')} | ${esc(st)} | ${it.ms != null ? it.ms + 'ms' : '—'} | ${esc(it.requestId || '—')} |`);
  }
  return lines.join('\n');
}
