<template>
  <div class="page cv-page">
    <PageHeader :icon="CloudCog" title="云监控" :subtitle="subtitle" align="top">
      <template #actions>
        <div class="cv-hd-r">
          <span v-if="inventory" class="cv-sum">
            <b>{{ inventory.totalInstances }}</b> 实例
            <em>·</em>
            <b class="cv-linked">{{ inventory.linkedInstances }}</b> 已接入连接
          </span>
          <span v-if="!store.serverOnly" class="seg cv-prov-seg" role="tablist" aria-label="云厂商">
            <button v-for="t in PROVIDER_TABS" :key="t.id" type="button" role="tab"
              :aria-selected="providerFilter === t.id" :class="{ on: providerFilter === t.id }"
              @click="setProvider(t.id)">{{ t.label }}<em v-if="t.count != null" class="cv-tab-n">{{ t.count }}</em></button>
          </span>
          <a class="btn ghost sm" href="https://cms.console.aliyun.com/" target="_blank" rel="noopener noreferrer"
            v-if="aliyunHref" v-tip="'阿里云云监控控制台'">阿里云控制台 <ExternalLink :size="11" /></a>
          <a class="btn ghost sm" href="https://console.cloud.tencent.com/monitor" target="_blank" rel="noopener noreferrer"
            v-if="tencentHref" v-tip="'腾讯云监控控制台'">腾讯云控制台 <ExternalLink :size="11" /></a>
        </div>
      </template>
    </PageHeader>

    <div v-if="store.serverOnly" class="cv-boundary">
      <CloudOff :size="18" />
      <div>
        <b>云监控需要服务端模式</b>
        <p>阿里云 / 腾讯云官方 SDK 与 AK/SK 只在服务端运行；浏览器与演示站不伪造云数据。回到服务端部署后，本页与其他页面共用同一份 Vue 源码。</p>
      </div>
    </div>

    <template v-else>
      <!-- KPI 总览条：盘点规模 / 已接入 / 告警 / 指标目录，一眼读懂云上资产面 -->
      <div class="cv-kpis" role="list" aria-label="云监控总览">
        <div class="cv-kpi" role="listitem">
          <span class="cv-kpi-k">云实例</span>
          <b class="cv-kpi-v">{{ inventory?.totalInstances ?? '—' }}</b>
          <span class="cv-kpi-s">{{ providerBreakdown }}</span>
        </div>
        <div class="cv-kpi" role="listitem">
          <span class="cv-kpi-k">已接入连接</span>
          <b class="cv-kpi-v cv-kpi-ok">{{ inventory?.linkedInstances ?? '—' }}</b>
          <span class="cv-kpi-s">{{ linkSummary }}</span>
        </div>
        <div class="cv-kpi" :class="{ 'cv-kpi-alert': activeAlarms > 0 }" role="listitem">
          <span class="cv-kpi-k">云告警</span>
          <b class="cv-kpi-v">{{ activeAlarms > 0 ? activeAlarms + ' 活跃' : '无触发' }}</b>
          <span class="cv-kpi-s">{{ ruleCount }} 条规则在值守</span>
        </div>
        <div class="cv-kpi" role="listitem">
          <span class="cv-kpi-k">指标目录</span>
          <b class="cv-kpi-v">{{ catalogTotal ?? '—' }}</b>
          <span class="cv-kpi-s">{{ catalogSummary }}</span>
        </div>
      </div>

      <CloudMonitorPanel variant="page" layout="split" :provider-filter="providerFilter"
        :active-target="app.target"
        :local-nodes="[]" :filter-active="false" @switch-conn="onSwitchConn" @open-live="onOpenLive" @open-mcp="onOpenMcp" />
    </template>

    <div class="cv-foot">
      <span>观测以连接采集为准；云监控是匹配连接后的第二数据面，AK/SK 不出服务端。</span>
      <span>MCP：<code>cloud_instances</code> · <code>cloud_metrics</code> · <code>cloud_metrics_batch</code> · <code>cloud_alarms</code></span>
    </div>
  </div>
</template>

<script setup lang="ts">
/* 专属云监控工作台（/cloud）：把云实例盘点、连接匹配、原生指标目录/时序、云告警
 收在一页，不再挤进实时大屏。观测仍以已保存的集群连接为准；云监控是匹配后的第二数据面。
 厂商页签只换展示面，切换后仍保留实例选择（各自独立挂载选择记忆由 store 负责）。 */
import { computed, onMounted, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { CloudCog, CloudOff, ExternalLink } from 'lucide-vue-next';
import PageHeader from '../components/PageHeader.vue';
import CloudMonitorPanel from '../components/CloudMonitorPanel.vue';
import { useCloudMonitorStore } from '../stores/cloudMonitor';
import { useAppStore } from '../stores/app';
import { usePref } from '../composables/urlState';
import { cloudSelectionQuery, parseCloudSelectionQuery } from '../composables/cloudLinks';
import { openInMcpWorkbench } from '../utils/mcpBridge';

const store = useCloudMonitorStore();
const app = useAppStore();
const route = useRoute();
const router = useRouter();
function onOpenMcp(provider: string, instanceId: string) {
  openInMcpWorkbench(router, 'cloud', 'insights', { provider, instanceId });
}
const providerFilter = usePref('cloud.provider', '');

const PROVIDER_TABS = computed(() => {
  const counts = new Map<string, number>();
  for (const p of store.providers ?? []) counts.set(p.id, (p.instances ?? []).length);
  return [
    { id: '', label: '全部', count: store.inventory?.totalInstances ?? null },
    { id: 'aliyun', label: '阿里云', count: counts.get('aliyun') ?? null },
    { id: 'tencent', label: '腾讯云', count: counts.get('tencent') ?? null },
  ];
});

const inventory = computed(() => store.inventory);
const activeAlarms = computed(() => (store.alarms?.active ?? []).length);
const ruleCount = computed(() => (store.alarms?.rules ?? []).length);
const catalogTotal = computed(() => (store.catalog?.length ? store.catalog.length : null));
const providerBreakdown = computed(() => {
  const rows = store.providers ?? [];
  if (!rows.length) return '尚未盘点';
  return rows.map(p => `${p.id === 'aliyun' ? '阿里' : '腾讯'} ${(p.instances ?? []).length}`).join(' · ');
});
const linkSummary = computed(() => {
  const total = inventory.value?.totalInstances ?? 0;
  const linked = inventory.value?.linkedInstances ?? 0;
  if (!total) return '点实例卡查看云侧原生指标';
  return linked ? `${linked} / ${total} 实例可切连接观测` : '暂无匹配连接，可复制地址接入';
});
const catalogSummary = computed(() => {
  const total = catalogTotal.value;
  if (!total) return '选中实例后加载';
  const scoped = (store.catalog ?? []).filter(d => d.instanceScoped).length;
  return `${scoped} 项可直接按实例查询`;
});
const aliyunHref = computed(() => (providerFilter.value ? providerFilter.value === 'aliyun' : true));
const tencentHref = computed(() => (providerFilter.value ? providerFilter.value === 'tencent' : true));

const subtitle = computed(() => {
  if (store.serverOnly) return '服务端专属 · 浏览器模式展示真实边界';
  const t = inventory.value?.totalInstances;
  return t == null
    ? '云实例盘点 · 连接匹配 · 原生指标与云告警'
    : `${t} 个云实例 · 按连接匹配后观测 · 原生指标目录与云告警`;
});

/* 切厂商页签：当前选中若不在该厂商，自动落到该厂商第一个实例——
   否则详情区会继续展示上一家实例（页签与内容不一致）。 */
function setProvider(id: string) {
  providerFilter.value = id;
  ensureSelectionForProvider();
}

function ensureSelectionForProvider() {
  const f = String(providerFilter.value || '').trim();
  if (!f) return;
  const cur = store.selected;
  if (cur && cur.provider === f) return;
  const first = (store.providers ?? []).find(p => p.id === f)?.instances?.[0];
  if (first) void store.select(first);
}

/** 地址里的选中意图 → 盘点中的云实例：conn 优先，其次 provider:instanceId（未接入连接的实例也可深链）。 */
function routeSelection() {
  const q = parseCloudSelectionQuery(route?.query ?? {});
  if (!q.connId && !q.provider) return null;
  const all = (store.providers ?? []).flatMap(p => p.instances ?? []);
  if (q.connId) return all.find(i => i.link?.connId === q.connId) ?? null;
  return all.find(i => i.provider === q.provider && i.instanceId === q.instanceId) ?? null;
}

/* 深链只决定「先看哪个云实例」，不改全局观测目标：需要切换时由用户点实例卡
   「切到此连接」显式触发。 */
async function applyRouteSelection() {
  const hit = routeSelection();
  if (!hit) return;
  if (store.selectedKey !== `${hit.provider}/${hit.instanceId}`) await store.select(hit);
}

/* 选中即地址：已接入连接写 ?conn=，未接入写 ?instance=provider:id；复制地址/刷新
   能稳定落回同一实例，自动落位（目标跟随）同样反映在地址里。 */
function syncSelectionQuery() {
  if (store.serverOnly || !route) return;
  const want = cloudSelectionQuery(store.selected);
  const next: Record<string, string | string[]> = { ...route.query } as Record<string, string | string[]>;
  delete next.conn;
  delete next.instance;
  Object.assign(next, want);
  const norm = (q: Record<string, unknown>) => JSON.stringify(Object.keys(q).sort().map(k => [k, String(q[k])]));
  if (norm(next) !== norm(route.query)) void router.replace({ path: route.path, query: next });
}

/* 首次盘点期间自动落位（目标/首选实例）不算用户选择，暂不写地址；
   盘点完成后统一落位并回写，避免中途把深链参数覆盖掉。 */
const hydrating = ref(true);
let applyingFromRoute = false;

async function applyRouteSelectionTracked() {
  applyingFromRoute = true;
  try { await applyRouteSelection(); } finally { applyingFromRoute = false; }
}

/** 云实例卡「切到连接」：切当前观测连接，本页与全站其余页面同时跟随。 */
function onSwitchConn(connId: string, connName: string) {
  if (connId && connId !== app.target) app.setTarget(connId, connName);
}

/* 云到连接的第二跳:目标切好后落到实时大屏,用这条连接看集群自身指标(双向跳转的另一半)。 */
function onOpenLive(connId: string) {
  const hit = (store.providers ?? []).flatMap(p => p.instances ?? []).find(i => i.link?.connId === connId);
  onSwitchConn(connId, hit?.link?.connName || '');
  void router.push('/live');
}

onMounted(async () => {
  if (store.serverOnly) { hydrating.value = false; return; }
  await store.loadInventory();
  /* 盘点完成后：?conn / ?instance 深链优先于目标默认落位，再让厂商页签兜底 */
  await applyRouteSelectionTracked();
  ensureSelectionForProvider();
  hydrating.value = false;
  syncSelectionQuery();
});

/* 盘点晚于挂载（身份/凭据慢到）或前进后退：重新按地址落位；地址里没有意图时保持现状，
   目标跟随由 store 的 autoSelectedKey 逻辑负责。 */
watch(() => store.inventory, () => {
  if (store.serverOnly) return;
  void applyRouteSelectionTracked();
  ensureSelectionForProvider();
  if (!hydrating.value) syncSelectionQuery();
});
watch(() => [route?.query?.conn, route?.query?.instance], () => {
  if (store.serverOnly || hydrating.value) return;
  void applyRouteSelectionTracked();
});

/* 用户选实例/目标自动跟随：立即把选择写回地址，地址始终可复制。 */
watch(() => store.selectedKey, () => {
  if (hydrating.value || applyingFromRoute) return;
  syncSelectionQuery();
});
</script>

<style scoped>
.cv-page { display: flex; flex-direction: column; gap: var(--sp-3); }
.cv-kpis { display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: var(--sp-2h); }
.cv-kpi {
  display: flex; flex-direction: column; gap: 1px;
  padding: 9px var(--sp-2h); border: 1px solid var(--line); border-radius: var(--r-m); background: var(--bg1);
}
.cv-kpi-k { font-size: var(--fs-2xs); color: var(--tx2); }
.cv-kpi-v { font-size: var(--fs-lg); color: var(--tx0); font-variant-numeric: tabular-nums; line-height: 1.25; }
.cv-kpi-ok { color: var(--ok); }
.cv-kpi-alert { border-color: color-mix(in srgb, var(--err) 40%, var(--line)); }
.cv-kpi-alert .cv-kpi-v { color: var(--err); }
.cv-kpi-s { font-size: var(--fs-2xs); color: var(--tx2); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
@media (max-width: 600px) {
  .cv-kpis { gap: var(--sp-1h); }
  .cv-kpi-v { font-size: var(--fs-md); }
}
.cv-hd-r { display: flex; align-items: center; gap: var(--sp-2); flex-wrap: wrap; }
.cv-sum { font-size: var(--fs-xs); color: var(--tx2); white-space: nowrap; }
.cv-sum b { color: var(--tx1); font-weight: 600; }
.cv-sum em { font-style: normal; margin: 0 var(--sp-1); }
.cv-sum .cv-linked { color: var(--ok); }
.cv-prov-seg button { padding: 2px 10px; font-size: var(--fs-xs); display: inline-flex; align-items: center; gap: 5px; }
.cv-tab-n { font-style: normal; font-size: var(--fs-2xs); color: var(--tx2); }
.cv-prov-seg button.on .cv-tab-n { color: var(--ac-hi); }
.cv-boundary {
  display: flex; gap: var(--sp-2h); align-items: flex-start;
  padding: 14px; border-radius: var(--r-m);
  background: var(--bg2); border: 1px dashed var(--line-strong); color: var(--tx1);
}
.cv-boundary b { display: block; color: var(--tx0); font-size: var(--fs-sm); }
.cv-boundary p { margin: 3px 0 0; font-size: var(--fs-xs); color: var(--tx2); }
.cv-foot {
  display: flex; justify-content: space-between; gap: var(--sp-2); flex-wrap: wrap;
  padding-top: var(--sp-2); border-top: 1px solid var(--line);
  font-size: var(--fs-2xs); color: var(--tx2);
}
.cv-foot code { font-family: var(--mono); color: var(--tx1); }
@media (max-width: 720px) {
  .cv-sum { display: none; }
  .cv-hd-r .btn { height: 26px; }
  .cv-prov-seg button { min-height: 26px; }
}
</style>
