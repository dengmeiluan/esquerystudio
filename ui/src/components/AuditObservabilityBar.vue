<template>
  <!-- 统一审计可观测底座（安全中心操作审计 + MCP AI 调用审计共用同一可视化组件，零重复实现） -->
  <section class="aob" :aria-label="ariaLabel">
    <div class="aob-kpis">
      <div class="aob-kpi">
        <span class="aob-eyebrow">{{ countLabel }}</span>
        <b class="aob-val">{{ summary.total }}</b>
        <em class="aob-sub">
          <template v-if="totalAll != null && totalAll !== summary.total">共 {{ totalAll }} 条 · </template>
          <template v-if="sourceSummaryText">{{ sourceSummaryText }}</template>
          <template v-else>{{ retentionHint || '当前筛选窗口' }}</template>
        </em>
      </div>

      <div class="aob-kpi">
        <span class="aob-eyebrow">成功率 / 异常</span>
        <b class="aob-val" :class="{ warn: summary.failCount > 0 }">
          {{ summary.successRate == null ? '—' : summary.successRate + '%' }}
        </b>
        <em class="aob-sub aob-inline-acts">
          <span>异常 {{ summary.failCount }}</span>
          <template v-if="showFailToggle">
            <span>·</span>
            <button type="button" class="aob-link" :class="{ on: activeFailOnly }" @click="$emit('toggle-fail')">
              {{ activeFailOnly ? '看全部' : '仅看异常' }}
            </button>
          </template>
        </em>
      </div>

      <div class="aob-kpi">
        <span class="aob-eyebrow">P50 / P95 延迟</span>
        <b class="aob-val" :class="latencyToneClass">
          {{ summary.durCount ? `${summary.p50Ms} / ${summary.p95Ms}ms` : '—' }}
        </b>
        <em class="aob-sub">
          {{ summary.durCount ? `峰值 ${summary.maxMs}ms · 均值 ${summary.avgMs}ms` : '暂无耗时样本' }}
        </em>
      </div>

      <div class="aob-kpi">
        <span class="aob-eyebrow">{{ riskLabel }} / 慢操作</span>
        <b class="aob-val" :class="{ warn: summary.slowCount > 0 || summary.highRiskCount > 0 }">
          {{ riskCount }} / {{ summary.slowCount }}
        </b>
        <em class="aob-sub aob-inline-acts">
          <button v-if="showRiskToggle" type="button" class="aob-link" :class="{ on: activeRiskOnly }" @click="$emit('toggle-risk')">
            {{ activeRiskOnly ? '取消筛选' : riskToggleText }}
          </button>
          <span v-if="showRiskToggle && showSlowToggle">·</span>
          <button v-if="showSlowToggle" type="button" class="aob-link" :class="{ on: activeSlowOnly }" @click="$emit('toggle-slow')">
            {{ activeSlowOnly ? '取消慢滤' : '≥500ms' }}
          </button>
        </em>
      </div>

      <div class="aob-kpi">
        <span class="aob-eyebrow">来源覆盖</span>
        <b class="aob-val">{{ summary.uniqueIps || summary.uniqueActors }}</b>
        <em class="aob-sub">
          {{ summary.uniqueActors }} 人 · {{ summary.uniqueIps }} IP{{ summary.uniqueConnections ? ` · ${summary.uniqueConnections} 集群` : '' }}
        </em>
      </div>

      <div class="aob-kpi aob-spark-kpi">
        <span class="aob-eyebrow">时序分布</span>
        <div class="aob-spark" role="img" :aria-label="`时序活动分布，共 ${summary.total} 条，异常 ${summary.failCount} 条`">
          <svg v-if="summary.total > 0" viewBox="0 0 120 26" preserveAspectRatio="none" class="aob-spark-svg">
            <g v-for="(b, idx) in summary.buckets" :key="idx">
              <rect
                :x="idx * 10 + 1"
                :y="26 - Math.round((b.heightPct / 100) * 24)"
                width="8"
                :height="Math.max(b.total ? 2 : 0, Math.round((b.heightPct / 100) * 24))"
                rx="1.5"
                class="aob-bar-ok"
              >
                <title>{{ bucketTip(b) }}</title>
              </rect>
              <rect
                v-if="b.fail > 0"
                :x="idx * 10 + 1"
                :y="26 - Math.max(2, Math.round((b.failPct / 100) * 24))"
                width="8"
                :height="Math.max(2, Math.round((b.failPct / 100) * 24))"
                rx="1.5"
                class="aob-bar-err"
              >
                <title>{{ bucketTip(b) }}</title>
              </rect>
            </g>
          </svg>
          <span v-else class="aob-spark-empty">—</span>
        </div>
        <em class="aob-sub">{{ latestLabel }}</em>
      </div>
    </div>

    <div v-if="showFacetsBar" class="aob-facets">
      <div v-if="showSourceFilter" class="aob-facet-row">
        <span class="aob-facet-label">来源渠道</span>
        <button v-for="src in sourceChips" :key="src.value" type="button" class="aob-chip"
          :class="{ active: activeSource === src.value }"
          @click="$emit('select-source', activeSource === src.value ? '' : src.value)">
          <span>{{ src.label }}</span>
          <span class="aob-chip-n">{{ src.count }}</span>
        </button>
        <span class="aob-spacer" />
        <button v-if="showLiveToggle" type="button" class="aob-live-btn" :class="{ on: liveActive }"
          :aria-pressed="liveActive" v-tip="liveActive ? '正在每 5 秒自动拉取最新审计流（点击暂停）' : '开启 5 秒实时审计流自动刷新'"
          @click="$emit('toggle-live')">
          <span class="aob-live-dot" :class="{ on: liveActive }" aria-hidden="true" />
          {{ liveActive ? '实时中' : '实时' }}
        </button>
        <button v-if="showExportReport" type="button" class="aob-report-btn"
          v-tip="'导出当前窗口的结构化 Markdown 法证审计报告（含 KPI、风险雷达与明细）'"
          @click="$emit('export-report')">
          法证报告 .md
        </button>
        <button v-if="crossLinkLabel" type="button" class="aob-cross-btn" @click="$emit('cross-link')">
          {{ crossLinkLabel }} →
        </button>
      </div>

      <div v-if="summary.topActions.length" class="aob-facet-row">
        <span class="aob-facet-label">{{ hotspotLabel }}</span>
        <button v-for="t in summary.topActions" :key="t.action" type="button" class="aob-chip"
          :class="{ active: activeAction === t.action }"
          @click="$emit('select-action', activeAction === t.action ? '' : t.action)">
          <code>{{ formatActionLabel ? formatActionLabel(t.action) : t.action }}</code>
          <span class="aob-chip-n">{{ t.count }}</span>
          <span v-if="t.failCount > 0" class="aob-chip-err">!{{ t.failCount }}</span>
          <span v-if="t.avgMs > 0" class="aob-chip-ms">{{ t.avgMs }}ms</span>
        </button>
        <template v-if="!showSourceFilter && (showLiveToggle || showExportReport || crossLinkLabel)">
          <span class="aob-spacer" />
          <button v-if="showLiveToggle" type="button" class="aob-live-btn" :class="{ on: liveActive }"
            :aria-pressed="liveActive" v-tip="liveActive ? '正在每 5 秒自动拉取最新审计流（点击暂停）' : '开启 5 秒实时审计流自动刷新'"
            @click="$emit('toggle-live')">
            <span class="aob-live-dot" :class="{ on: liveActive }" aria-hidden="true" />
            {{ liveActive ? '实时中' : '实时' }}
          </button>
          <button v-if="showExportReport" type="button" class="aob-report-btn"
            v-tip="'导出当前窗口的结构化 Markdown 法证审计报告（含 KPI、风险雷达与明细）'"
            @click="$emit('export-report')">
            法证报告 .md
          </button>
          <button v-if="crossLinkLabel" type="button" class="aob-cross-btn" @click="$emit('cross-link')">
            {{ crossLinkLabel }} →
          </button>
        </template>
      </div>

      <div v-if="(summary.topActors?.length || 0) > 1 || (summary.topIps?.length || 0) > 1" class="aob-facet-row">
        <span class="aob-facet-label">主客热点</span>
        <button v-for="a in (summary.topActors || []).slice(0, 4)" :key="'act-' + a.actor" type="button" class="aob-chip"
          :class="{ active: activeKeyword && activeKeyword === a.actor }"
          v-tip="`按操作人「${a.actor}」快速过滤（共 ${a.count} 条${a.failCount ? '，异常 ' + a.failCount : ''}）`"
          @click="$emit('select-actor', activeKeyword === a.actor ? '' : a.actor)">
          <span>{{ a.actor }}</span>
          <span class="aob-chip-n">{{ a.count }}</span>
          <span v-if="a.failCount > 0" class="aob-chip-err">!{{ a.failCount }}</span>
        </button>
        <button v-for="p in (summary.topIps || []).slice(0, 3)" :key="'ip-' + p.ip" type="button" class="aob-chip"
          :class="{ active: activeKeyword && activeKeyword === p.ip }"
          v-tip="`按来源 IP「${p.ip}」快速过滤（共 ${p.count} 条${p.failCount ? '，异常 ' + p.failCount : ''}）`"
          @click="$emit('select-ip', activeKeyword === p.ip ? '' : p.ip)">
          <code>{{ p.ip }}</code>
          <span class="aob-chip-n">{{ p.count }}</span>
          <span v-if="p.failCount > 0" class="aob-chip-err">!{{ p.failCount }}</span>
        </button>
      </div>

      <div v-if="summary.riskSignals?.length" class="aob-facet-row">
        <span class="aob-facet-label">风险雷达</span>
        <button v-for="sig in summary.riskSignals" :key="sig.code" type="button"
          class="aob-risk-chip" :class="sig.severity"
          v-tip="sig.detail"
          @click="onRiskSignalClick(sig.filterHint)">
          <span class="aob-risk-dot" :class="sig.severity" aria-hidden="true" />
          <span>{{ sig.title }}</span>
          <span class="aob-chip-n">{{ sig.count }}</span>
        </button>
      </div>

      <div v-if="summary.errorBreakdown.length" class="aob-facet-row">
        <span class="aob-facet-label">异常分布</span>
        <button v-for="err in summary.errorBreakdown" :key="err.code" type="button" class="aob-chip err"
          :class="{ active: activeError === err.code }"
          @click="$emit('select-error', activeError === err.code ? '' : err.code)">
          <code>{{ err.code }}</code>
          <span class="aob-chip-n">{{ err.count }}</span>
        </button>
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue';
import type { AuditTelemetrySummary, AuditTimeBucket, AuditSourceKind } from '../utils/auditTelemetry';
import { auditLatencyTone } from '../utils/auditTelemetry';

const props = withDefaults(defineProps<{
  summary: AuditTelemetrySummary;
  totalAll?: number;
  countLabel?: string;
  retentionHint?: string;
  hotspotLabel?: string;
  riskLabel?: string;
  riskToggleText?: string;
  useHighRiskCount?: boolean;
  ariaLabel?: string;
  activeAction?: string;
  activeError?: string;
  activeSource?: string;
  activeKeyword?: string;
  activeFailOnly?: boolean;
  activeRiskOnly?: boolean;
  activeSlowOnly?: boolean;
  showSourceFilter?: boolean;
  sourceCounts?: Record<AuditSourceKind, number>;
  sourceTotal?: number;
  showFailToggle?: boolean;
  showRiskToggle?: boolean;
  showSlowToggle?: boolean;
  showLiveToggle?: boolean;
  liveActive?: boolean;
  showExportReport?: boolean;
  crossLinkLabel?: string;
  formatActionLabel?: (action: string) => string;
  formatTime?: (ts: number) => string;
}>(), {
  countLabel: '审计记录',
  hotspotLabel: '热点动作',
  riskLabel: '写操作',
  riskToggleText: '仅看写',
  useHighRiskCount: false,
  ariaLabel: '审计可观测性总览',
  activeAction: '',
  activeError: '',
  activeSource: '',
  activeKeyword: '',
  activeFailOnly: false,
  activeRiskOnly: false,
  activeSlowOnly: false,
  showSourceFilter: false,
  showFailToggle: true,
  showRiskToggle: true,
  showSlowToggle: true,
  showLiveToggle: false,
  liveActive: false,
  showExportReport: false,
  crossLinkLabel: '',
});

const emit = defineEmits<{
  'select-action': [action: string];
  'select-error': [code: string];
  'select-source': [source: string];
  'select-actor': [actor: string];
  'select-ip': [ip: string];
  'toggle-fail': [];
  'toggle-risk': [];
  'toggle-slow': [];
  'toggle-live': [];
  'export-report': [];
  'cross-link': [];
}>();

function onRiskSignalClick(hint: 'fail' | 'slow' | 'risk') {
  if (hint === 'fail') emit('toggle-fail');
  else if (hint === 'slow') emit('toggle-slow');
  else emit('toggle-risk');
}

const riskCount = computed(() => (props.useHighRiskCount ? props.summary.highRiskCount : props.summary.writeCount));

const latencyToneClass = computed(() => {
  const tone = auditLatencyTone(props.summary.p95Ms);
  return tone === 'err' ? 'err' : tone === 'warn' ? 'warn' : '';
});

const sourceSummaryText = computed(() => {
  const sb = props.summary.sourceBreakdown;
  const parts: string[] = [];
  if (sb.console > 0) parts.push(`控制台 ${sb.console}`);
  if (sb.mcp > 0) parts.push(`MCP ${sb.mcp}`);
  if (sb.host > 0) parts.push(`宿主 ${sb.host}`);
  return parts.length > 1 ? parts.join(' · ') : '';
});

const sourceChips = computed<{ value: '' | AuditSourceKind; label: string; count: number }[]>(() => {
  const sb = props.sourceCounts || props.summary.sourceBreakdown;
  const total = props.sourceTotal ?? props.summary.total;
  const out: { value: '' | AuditSourceKind; label: string; count: number }[] = [
    { value: '', label: '全部来源', count: total },
    { value: 'console', label: '控制台页面', count: sb.console },
    { value: 'mcp', label: 'MCP AI', count: sb.mcp },
  ];
  if (sb.host > 0) out.push({ value: 'host', label: '宿主系统', count: sb.host });
  return out;
});

const showFacetsBar = computed(() =>
  props.showSourceFilter || props.summary.topActions.length > 0 || props.summary.errorBreakdown.length > 0 || (props.summary.riskSignals?.length ?? 0) > 0 || !!props.crossLinkLabel,
);

const latestLabel = computed(() => {
  const ts = props.summary.latestTs;
  if (!ts) return '暂无活动';
  if (props.formatTime) return '最近 ' + props.formatTime(ts);
  const d = new Date(ts);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `最近 ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`;
});

function bucketTip(b: AuditTimeBucket): string {
  const fmt = (ts: number) => {
    if (!ts) return '';
    const d = new Date(ts);
    const pad = (n: number) => String(n).padStart(2, '0');
    return `${pad(d.getHours())}:${pad(d.getMinutes())}`;
  };
  return `${fmt(b.startTs)}–${fmt(b.endTs)} · 共 ${b.total} 条${b.fail ? `（异常 ${b.fail}）` : ''}`;
}
</script>

<style scoped>
.aob {
  display: flex;
  flex-direction: column;
  gap: var(--sp-2);
  margin-bottom: var(--sp-2h);
}
.aob-kpis {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: var(--sp-2);
}
.aob-kpi {
  display: flex;
  flex-direction: column;
  gap: var(--sp-0);
  padding: var(--sp-2) var(--sp-2h);
  border: 1px solid var(--line);
  border-radius: var(--r-m);
  background: color-mix(in srgb, var(--bg1) 72%, var(--bg0));
  min-width: 0;
  transition: border-color var(--tr), background-color var(--tr);
}
.aob-kpi:hover {
  border-color: var(--line-strong);
}
.aob-eyebrow {
  color: var(--tx2);
  font-size: var(--fs-2xs);
  font-weight: 560;
  letter-spacing: var(--ls-wide);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.aob-val {
  color: var(--tx0);
  font-family: var(--mono);
  font-variant-numeric: tabular-nums;
  font-size: var(--fs-lg);
  font-weight: 650;
  line-height: 1.25;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.aob-val.warn { color: var(--warn); }
.aob-val.err { color: var(--err); }
.aob-sub {
  color: var(--tx2);
  font-size: var(--fs-2xs);
  font-style: normal;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.aob-inline-acts {
  display: inline-flex;
  align-items: center;
  gap: var(--sp-1);
}
.aob-link {
  border: 0;
  padding: 0;
  background: transparent;
  color: var(--ac-hi);
  font-size: var(--fs-2xs);
  cursor: pointer;
  white-space: nowrap;
}
.aob-link:hover { text-decoration: underline; }
.aob-link.on { color: var(--warn); font-weight: 600; }

.aob-spark {
  height: 24px;
  display: flex;
  align-items: flex-end;
}
.aob-spark-svg {
  width: 100%;
  height: 24px;
  display: block;
}
.aob-bar-ok {
  fill: color-mix(in srgb, var(--ac) 58%, transparent);
  transition: fill var(--tr);
}
.aob-bar-ok:hover { fill: var(--ac-hi); }
.aob-bar-err { fill: var(--err); }
.aob-spark-empty {
  color: var(--tx2);
  font-family: var(--mono);
  font-size: var(--fs-sm);
}

.aob-facets {
  display: flex;
  flex-direction: column;
  gap: var(--sp-1h);
  padding: var(--sp-2) var(--sp-2h);
  border: 1px solid var(--line);
  border-radius: var(--r-m);
  background: color-mix(in srgb, var(--bg1) 52%, transparent);
}
.aob-facet-row {
  display: flex;
  align-items: center;
  gap: var(--sp-1);
  flex-wrap: wrap;
}
.aob-facet-label {
  color: var(--tx2);
  font-size: var(--fs-2xs);
  font-weight: 560;
  min-width: 54px;
  flex-shrink: 0;
}
.aob-chip {
  display: inline-flex;
  align-items: center;
  gap: var(--sp-1);
  padding: var(--sp-0) var(--sp-2);
  border: 1px solid var(--line);
  border-radius: var(--r-s);
  background: var(--bg1);
  color: var(--tx1);
  font-size: var(--fs-2xs);
  cursor: pointer;
  transition: border-color var(--tr), background-color var(--tr), color var(--tr);
}
.aob-chip:hover {
  border-color: var(--ac-line);
  background: var(--bg2);
  color: var(--tx0);
}
.aob-chip.active {
  border-color: var(--ac);
  background: var(--ac-soft);
  color: var(--ac-hi);
}
.aob-risk-chip {
  display: inline-flex;
  align-items: center;
  gap: var(--sp-1);
  padding: var(--sp-0) var(--sp-2);
  border: 1px solid var(--warn-line);
  border-radius: var(--r-s);
  background: var(--warn-soft);
  color: var(--warn);
  font-size: var(--fs-2xs);
  font-weight: 560;
  cursor: pointer;
  transition: border-color var(--tr), background-color var(--tr);
}
.aob-risk-chip:hover { filter: brightness(1.06); }
.aob-risk-chip.err {
  border-color: var(--err-line);
  background: var(--err-soft);
  color: var(--err);
}
.aob-chip.err {
  border-color: var(--err-line);
}
.aob-risk-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  flex-shrink: 0;
}
.aob-risk-dot.warn { background: var(--warn); }
.aob-risk-dot.err { background: var(--err); }
.aob-chip.err.active {
  border-color: var(--err);
  background: var(--err-soft);
  color: var(--err);
}
.aob-chip code {
  font-family: var(--mono);
  font-size: var(--fs-2xs);
  color: inherit;
}
.aob-chip-n {
  font-family: var(--mono);
  font-variant-numeric: tabular-nums;
  font-weight: 600;
  color: var(--tx0);
}
.aob-chip-err {
  font-family: var(--mono);
  color: var(--err);
  font-weight: 600;
}
.aob-chip-ms {
  font-family: var(--mono);
  font-variant-numeric: tabular-nums;
  color: var(--tx2);
}
.aob-spacer { flex: 1 1 auto; }
.aob-cross-btn {
  border: 1px solid var(--ac-line);
  border-radius: var(--r-s);
  background: var(--ac-soft);
  color: var(--ac-hi);
  font-size: var(--fs-2xs);
  font-weight: 560;
  padding: var(--sp-0) var(--sp-2);
  cursor: pointer;
  white-space: nowrap;
  transition: border-color var(--tr), background-color var(--tr);
}
.aob-cross-btn:hover {
  border-color: var(--ac-hi);
  background: color-mix(in srgb, var(--ac) 22%, transparent);
}
.aob-report-btn,
.aob-live-btn {
  display: inline-flex;
  align-items: center;
  gap: var(--sp-1);
  border: 1px solid var(--line);
  border-radius: var(--r-s);
  background: var(--bg1);
  color: var(--tx1);
  font-size: var(--fs-2xs);
  font-weight: 560;
  padding: var(--sp-0) var(--sp-2);
  cursor: pointer;
  white-space: nowrap;
  transition: border-color var(--tr), background-color var(--tr), color var(--tr);
}
.aob-report-btn:hover,
.aob-live-btn:hover {
  border-color: var(--ac-line);
  color: var(--tx0);
  background: var(--bg2);
}
.aob-live-btn.on {
  border-color: var(--ok-line);
  background: var(--ok-soft);
  color: var(--ok);
}
.aob-live-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--tx2);
}
.aob-live-dot.on {
  background: var(--ok);
  box-shadow: 0 0 0 3px var(--ok-soft);
}

@media (max-width: 1200px) {
  .aob-kpis { grid-template-columns: repeat(3, minmax(0, 1fr)); }
}
@media (max-width: 720px) {
  .aob-kpis { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
</style>
