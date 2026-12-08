<template>
  <!-- 统一跨源审计链路追踪弹窗（安全中心操作审计 + MCP AI 调用审计共用单源组件，复用 ModalShell 实底壳，双主题零透底） -->
  <ModalShell :show="show" :label="modalTitle" width="760px" @close="$emit('update:show', false)">
    <div class="atm-shell">
      <div class="atm-hd">
        <span class="atm-title">{{ modalTitle }}</span>
        <div class="atm-hd-acts">
          <button v-if="crossLinkLabel" type="button" class="btn ghost xs" @click="$emit('cross-link', anchor)">
            {{ crossLinkLabel }} →
          </button>
          <button type="button" class="btn ghost xs" :disabled="!shownNodes.length" @click="exportTraceReport">
            下载报告 .md
          </button>
          <button type="button" class="btn ghost xs" :disabled="!nodes.length" @click="copyTraceForensic">
            <ClipboardList :size="12" /> 复制链路法证 ({{ nodes.length }})
          </button>
          <button type="button" class="btn ghost xs atm-close" aria-label="关闭链路追踪弹窗" @click="$emit('update:show', false)">×</button>
        </div>
      </div>

      <div v-if="anchor" class="atm">
        <div class="atm-summary">
          <StatusPill :tone="sourceTone(anchor.source)" :label="sourceLabel(anchor.source)" />
          <code class="mono">{{ anchor.action }}</code>
          <span class="atm-dim">·</span>
          <span>{{ anchor.actor || '未知操作人' }}</span>
          <span v-if="anchor.ip" class="atm-dim mono">({{ anchor.ip }})</span>
          <span v-if="anchor.requestId" class="atm-rid mono">requestId={{ anchor.requestId }}</span>
          <span class="atm-sp" />
          <span class="atm-stat mono">关联 {{ nodes.length }} 条（控制台 {{ consoleCount }} · MCP {{ mcpCount }}<template v-if="hostCount"> · 宿主 {{ hostCount }}</template>）</span>
        </div>

      <div class="facet-bar atm-facets" role="group" aria-label="链路关联维度">
        <button type="button" class="facet-chip" :class="{ on: mode === 'all' }" @click="mode = 'all'">
          全部关联 <em class="mono">{{ nodes.length }}</em>
        </button>
        <button v-if="reasonCounts.requestId > 0" type="button" class="facet-chip info" :class="{ on: mode === 'requestId' }" @click="mode = mode === 'requestId' ? 'all' : 'requestId'">
          同 requestId <em class="mono">{{ reasonCounts.requestId + 1 }}</em>
        </button>
        <button v-if="reasonCounts.actor > 0" type="button" class="facet-chip" :class="{ on: mode === 'actor' }" @click="mode = mode === 'actor' ? 'all' : 'actor'">
          同操作人 <em class="mono">{{ reasonCounts.actor + 1 }}</em>
        </button>
        <button v-if="reasonCounts.ip > 0" type="button" class="facet-chip" :class="{ on: mode === 'ip' }" @click="mode = mode === 'ip' ? 'all' : 'ip'">
          同 IP <em class="mono">{{ reasonCounts.ip + 1 }}</em>
        </button>
        <button v-if="failNodesCount > 0" type="button" class="facet-chip err" :class="{ on: mode === 'fail' }" @click="mode = mode === 'fail' ? 'all' : 'fail'">
          仅异常 <em class="mono">{{ failNodesCount }}</em>
        </button>
      </div>

      <div class="atm-timeline scroll-y">
        <div v-for="(n, idx) in shownNodes" :key="idx" class="atm-node"
          :class="{ anchor: n.isAnchor, fail: !n.item.ok }">
          <div class="atm-rail" aria-hidden="true">
            <span class="atm-dot" :class="{ err: !n.item.ok, mcp: n.item.source === 'mcp', cur: n.isAnchor }" />
          </div>
          <div class="atm-card">
            <div class="atm-row-top">
              <span class="atm-time mono">{{ fmtTs(n.item.ts) }}</span>
              <StatusPill :tone="sourceTone(n.item.source)" :label="sourceLabel(n.item.source)" />
              <code class="atm-act mono">{{ n.item.action }}</code>
              <StatusPill v-if="!n.item.ok" tone="r" :label="n.item.errorCode || 'FAILED'" />
              <StatusPill v-else-if="n.item.isHighRisk" tone="y" label="高危" />
              <StatusPill v-else-if="n.item.isWrite" tone="b" label="写" />
              <span class="atm-reason">{{ reasonLabel(n.matchReason) }}</span>
              <span class="atm-sp" />
              <span v-if="n.item.ms != null" class="atm-ms mono" :class="auditLatencyTone(n.item.ms)">
                {{ n.item.ms }}ms
              </span>
              <button v-if="workbenchFor(n.item)" type="button" class="btn ghost xs"
                @click="$emit('open-workbench', workbenchFor(n.item)!)">
                {{ workbenchFor(n.item)!.label }}
              </button>
            </div>
            <div class="atm-row-meta mono">
              <span>操作人：{{ n.item.actor || '—' }}<template v-if="n.item.role"> ({{ n.item.role }})</template></span>
              <span>连接：{{ n.item.connection || 'host' }}</span>
              <span v-if="n.item.ip">IP：{{ n.item.ip }}</span>
              <span v-if="n.item.requestId">req：{{ n.item.requestId }}</span>
            </div>
            <div v-if="n.item.errorMessage" class="atm-err mono">{{ n.item.errorMessage }}</div>
          </div>
        </div>
      </div>
      </div>
    </div>
  </ModalShell>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { ClipboardList } from 'lucide-vue-next';
import ModalShell from './ModalShell.vue';
import StatusPill from './StatusPill.vue';
import {
  auditLatencyTone,
  buildAuditForensicText,
  buildAuditIncidentReportMarkdown,
  computeAuditTelemetry,
  correlateAuditTrace,
  type AuditSourceKind,
  type CorrelatedAuditNode,
  type UnifiedAuditItem,
} from '../utils/auditTelemetry';
import { routeForMcpTool, type McpWorkbenchRoute } from '../utils/mcpBridge';
import { copyText, downloadText } from '../utils/format';

const props = defineProps<{
  show: boolean;
  anchor: UnifiedAuditItem | null;
  items: readonly UnifiedAuditItem[];
  crossLinkLabel?: string;
}>();

const emit = defineEmits<{
  'update:show': [v: boolean];
  'cross-link': [anchor: UnifiedAuditItem | null];
  'open-workbench': [route: McpWorkbenchRoute];
  'copied': [ok: boolean, count: number];
}>();

const mode = ref<'all' | 'requestId' | 'actor' | 'ip' | 'fail'>('all');
watch(() => props.anchor, () => { mode.value = 'all'; });

const nodes = computed<CorrelatedAuditNode[]>(() => {
  if (!props.anchor) return [];
  return correlateAuditTrace(props.items, props.anchor);
});

const consoleCount = computed(() => nodes.value.filter(n => n.item.source === 'console').length);
const mcpCount = computed(() => nodes.value.filter(n => n.item.source === 'mcp').length);
const hostCount = computed(() => nodes.value.filter(n => n.item.source === 'host').length);
const failNodesCount = computed(() => nodes.value.filter(n => !n.item.ok).length);
const reasonCounts = computed(() => {
  const c = { requestId: 0, actor: 0, ip: 0 };
  for (const n of nodes.value) {
    if (n.matchReason === 'requestId') c.requestId += 1;
    else if (n.matchReason === 'actor') c.actor += 1;
    else if (n.matchReason === 'ip') c.ip += 1;
  }
  return c;
});

const shownNodes = computed(() => {
  if (mode.value === 'all') return nodes.value;
  if (mode.value === 'fail') return nodes.value.filter(n => !n.item.ok || n.isAnchor);
  return nodes.value.filter(n => n.isAnchor || n.matchReason === mode.value);
});

const modalTitle = computed(() =>
  props.anchor ? `人机统一审计链路追踪 · ${props.anchor.action}` : '人机统一审计链路追踪',
);

function sourceLabel(src: AuditSourceKind): string {
  return src === 'mcp' ? 'MCP AI' : src === 'host' ? '宿主' : '控制台';
}
function sourceTone(src: AuditSourceKind): 'g' | 'b' | 'n' {
  return src === 'mcp' ? 'g' : src === 'host' ? 'b' : 'n';
}
function reasonLabel(r: CorrelatedAuditNode['matchReason']): string {
  return r === 'anchor' ? '锚点事件'
    : r === 'requestId' ? '同 requestId'
    : r === 'actor' ? '同操作人'
    : r === 'ip' ? '同 IP'
    : '同集群';
}
function fmtTs(ts: number): string {
  if (!ts) return '—';
  const d = new Date(ts);
  const p = (n: number) => String(n).padStart(2, '0');
  return `${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`;
}
function workbenchFor(item: UnifiedAuditItem): McpWorkbenchRoute | null {
  const hit = String(item.action || item.target || '').match(/\b(?:es_[a-z_]+|cloud)(?::[a-z_]+)?\b/)?.[0] || '';
  return hit ? routeForMcpTool(hit) : null;
}

async function copyTraceForensic() {
  if (!shownNodes.value.length) return;
  const text = shownNodes.value
    .map((n, i) => `#${i + 1} [${reasonLabel(n.matchReason)}]\n${buildAuditForensicText(n.item)}`)
    .join('\n\n---\n\n');
  const ok = await copyText(text);
  emit('copied', ok, shownNodes.value.length);
}
function exportTraceReport() {
  if (!shownNodes.value.length || !props.anchor) return;
  const items = shownNodes.value.map(n => n.item);
  const md = buildAuditIncidentReportMarkdown(
    `ESQueryStudio 人机跨源链路追踪报告 · ${props.anchor.action}`,
    computeAuditTelemetry(items),
    items,
  );
  const stamp = new Date().toISOString().replace(/[:.]/g, '-').slice(0, 19);
  downloadText(`audit-trace-${stamp}.md`, md, 'text/markdown;charset=utf-8');
}
</script>

<style scoped>
.atm-shell { display: flex; flex-direction: column; max-height: 86vh; background: var(--bg1); color: var(--tx0); }
.atm-hd {
  display: flex; align-items: center; justify-content: space-between; gap: var(--sp-2);
  padding: var(--sp-3) var(--sp-4); border-bottom: 1px solid var(--line); background: var(--bg1);
}
.atm-title { font-size: var(--fs-md); font-weight: 650; color: var(--tx0); min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.atm-close { font-size: var(--fs-md); line-height: 1; padding: 0 var(--sp-1h); }
.atm { display: flex; flex-direction: column; gap: var(--sp-2h); padding: var(--sp-3) var(--sp-4) var(--sp-4); background: var(--bg1); }
.atm-hd-acts { display: flex; align-items: center; gap: var(--sp-1h); }
.atm-summary {
  display: flex; align-items: center; flex-wrap: wrap; gap: var(--sp-1h);
  padding: var(--sp-2) var(--sp-2h); border: 1px solid var(--line);
  border-radius: var(--r-m); background: var(--bg1); font-size: var(--fs-xs); color: var(--tx1);
}
.atm-dim { color: var(--tx2); }
.atm-rid { color: var(--ac-hi); font-size: var(--fs-2xs); }
.atm-stat { color: var(--tx2); font-size: var(--fs-2xs); font-variant-numeric: tabular-nums; }
.atm-sp { flex: 1 1 auto; }
.atm-facets { margin: 0; }
.atm-timeline { display: flex; flex-direction: column; gap: var(--sp-2); max-height: 54vh; padding-right: var(--sp-1); }
.atm-node { display: flex; gap: var(--sp-2); align-items: stretch; }
.atm-rail { width: 14px; display: flex; justify-content: center; padding-top: var(--sp-2h); position: relative; flex-shrink: 0; }
.atm-rail::before { content: ''; position: absolute; top: 0; bottom: 0; width: 1px; background: var(--line); }
.atm-dot { width: 8px; height: 8px; border-radius: 50%; background: var(--tx2); position: relative; z-index: 1; }
.atm-dot.mcp { background: var(--ok); }
.atm-dot.err { background: var(--err); }
.atm-dot.cur { box-shadow: 0 0 0 3px var(--ac-soft); background: var(--ac-hi); }
.atm-card {
  flex: 1; min-width: 0; padding: var(--sp-2) var(--sp-2h);
  border: 1px solid var(--line); border-radius: var(--r-m); background: var(--bg1);
  display: flex; flex-direction: column; gap: var(--sp-1);
}
.atm-node.anchor .atm-card { border-color: var(--ac-line); background: color-mix(in srgb, var(--ac) 12%, var(--bg1)); }
.atm-node.fail .atm-card { border-color: var(--err-line); }
.atm-row-top { display: flex; align-items: center; gap: var(--sp-1h); flex-wrap: wrap; font-size: var(--fs-xs); }
.atm-time { color: var(--tx2); font-size: var(--fs-2xs); font-variant-numeric: tabular-nums; }
.atm-act { color: var(--tx0); font-weight: 600; font-size: var(--fs-xs); }
.atm-reason { font-size: var(--fs-2xs); color: var(--tx2); padding: 0 var(--sp-1); border-radius: var(--r-xs); background: var(--bg2); }
.atm-ms { font-size: var(--fs-2xs); color: var(--tx2); font-variant-numeric: tabular-nums; }
.atm-ms.warn { color: var(--warn); font-weight: 600; }
.atm-ms.err { color: var(--err); font-weight: 600; }
.atm-row-meta { display: flex; align-items: center; gap: var(--sp-2h); flex-wrap: wrap; font-size: var(--fs-2xs); color: var(--tx2); }
.atm-err { font-size: var(--fs-2xs); color: var(--err); background: var(--err-soft); padding: var(--sp-1) var(--sp-2); border-radius: var(--r-xs); word-break: break-word; }
</style>
