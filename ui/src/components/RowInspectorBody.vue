<template>
  <!-- 全站统一行/文档详情检视体（DataGrid 行详情抽屉 & DSL/IndexHub 文档弹窗单源共享）：
       三视图（字段表 / Tree / JSON）+ 字段检索 + 隐藏空值 + Epoch 毫秒时间戳自动解码 + 上下条步进 -->
  <div class="dg-rdw-body rib-root" data-test="row-inspector-body">
    <div class="rib-bar">
      <div v-if="metaText || hasNav" class="rib-meta-row">
        <span v-if="metaText" class="dg-rdw-meta mono">{{ metaText }}</span>
        <span class="rib-sp" />
        <div v-if="hasNav" class="rib-nav" role="group" aria-label="记录切换">
          <button
            type="button"
            class="btn ghost xs"
            data-test="rib-prev"
            :disabled="!canPrev"
            aria-label="上一条"
            v-tip="'上一条记录'"
            @click="emit('prev')"
          >
            <ChevronLeft :size="12" /> 上一条
          </button>
          <button
            type="button"
            class="btn ghost xs"
            data-test="rib-next"
            :disabled="!canNext"
            aria-label="下一条"
            v-tip="'下一条记录'"
            @click="emit('next')"
          >
            下一条 <ChevronRight :size="12" />
          </button>
        </div>
      </div>

      <div class="rib-ctrl-row">
        <div class="seg rib-seg" role="group" aria-label="详情展示形式">
          <button type="button" :class="{ on: mode === 'kv' }" :aria-pressed="mode === 'kv'" data-test="rib-mode-kv" @click="mode = 'kv'">字段表</button>
          <button type="button" :class="{ on: mode === 'tree' }" :aria-pressed="mode === 'tree'" data-test="rib-mode-tree" @click="mode = 'tree'">Tree</button>
          <button type="button" :class="{ on: mode === 'json' }" :aria-pressed="mode === 'json'" data-test="rib-mode-json" @click="mode = 'json'">JSON</button>
        </div>
        <template v-if="mode === 'kv'">
          <SearchFilterBar
            v-model="kw"
            size="sm"
            clearable
            class="rib-search"
            placeholder="筛选字段名或值…"
            aria-label="筛选字段名或值"
            :matched="shownEntries.length"
            :total="allEntries.length"
          />
          <n-checkbox v-model:checked="hideEmpty" size="small" class="rib-hide-empty" data-test="rib-hide-empty">
            隐藏空值
          </n-checkbox>
        </template>
        <div v-else class="rib-alt-acts">
          <button type="button" class="btn ghost xs" data-test="rib-copy-json" @click="copyAllJson">
            <Copy :size="11" /> 复制 JSON
          </button>
          <button type="button" class="btn ghost xs" data-test="rib-copy-md" @click="copyAllMd">
            <FileText :size="11" /> 复制 MD
          </button>
        </div>
      </div>
    </div>

    <div class="rib-content scroll-y" :style="maxBodyHeight ? { maxHeight: maxBodyHeight } : undefined">
      <template v-if="mode === 'kv'">
        <div v-for="item in shownEntries" :key="item.key" class="dg-rdw-row rib-row">
          <span class="dg-rdw-k rib-k mono" v-tip="item.key">
            <span class="rib-k-name">{{ item.label }}</span>
            <span v-if="item.type" class="rib-type" :class="typeCls(item.type)">{{ item.type }}</span>
          </span>
          <span class="dg-rdw-v rib-v mono" v-tip="item.full">
            <span v-if="item.isNull" class="rib-null">∅</span>
            <template v-else>{{ item.display }}</template>
            <span v-if="item.decodedTime" class="rib-time-chip" v-tip="'Epoch 毫秒时间戳自动解码'">
              <Clock :size="10" /> {{ item.decodedTime }}
            </span>
            <span v-else-if="item.structBadge" class="rib-struct-chip">{{ item.structBadge }}</span>
          </span>
          <span class="rib-row-acts">
            <button
              v-if="canFilter && !item.isNull"
              type="button"
              class="btn ghost xs"
              :aria-label="'按 ' + item.key + ' 筛选'"
              v-tip="'以此字段值加入查询条件'"
              @click="emit('filter-field', { field: item.key, value: item.raw })"
            >
              <Filter :size="11" />
            </button>
            <button
              type="button"
              class="btn ghost xs"
              :aria-label="'复制 ' + item.key"
              v-tip="'复制该字段原文'"
              @click="copyField(item.raw)"
            >
              <Copy :size="11" />
            </button>
          </span>
        </div>
        <EmptyState
          v-if="!shownEntries.length"
          compact
          :icon="Search"
          :text="kw.trim() ? `没有匹配「${kw.trim()}」的字段` : (hideEmpty ? '所有字段均为空值' : '暂无字段')"
          :action-text="(kw.trim() || hideEmpty) ? '显示全部字段' : undefined"
          @action="kw = ''; hideEmpty = false"
        />
      </template>

      <div v-else-if="mode === 'tree'" class="rib-tree-wrap">
        <JsonTree :data="orderedObject" tools :max-children="200" :max-str-len="4000" />
      </div>

      <pre v-else class="rib-json json-view mono" v-html="jsonHtml" />
    </div>

    <div v-if="showFooterActions" class="rib-foot">
      <button type="button" class="btn sm ghost" data-test="rib-foot-json" @click="copyAllJson">
        <Braces :size="12" /> 复制 JSON
      </button>
      <button type="button" class="btn sm ghost" data-test="rib-foot-md" @click="copyAllMd">
        <FileText :size="12" /> 复制 Markdown
      </button>
      <button type="button" class="btn sm ghost" data-test="rib-foot-tsv" @click="copyAllTsv">
        <Copy :size="12" /> 复制 TSV
      </button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { getActivePinia } from 'pinia';
import { NCheckbox } from 'naive-ui';
import { Braces, ChevronLeft, ChevronRight, Clock, Copy, FileText, Filter, Search } from 'lucide-vue-next';
import SearchFilterBar from './SearchFilterBar.vue';
import JsonTree from './JsonTree.vue';
import EmptyState from './EmptyState.vue';
import { cellText, fullText } from '../utils/tableCellText';
import { copyText, epochMsText } from '../utils/format';
import { highlightJson } from '../utils/jsonc';
import { typeCls } from '../utils/typeTiers';
import { useAppStore } from '../stores/app';

export interface RowInspectorCol {
  key: string;
  label?: string;
  type?: string;
}

const props = withDefaults(defineProps<{
  record: Record<string, unknown> | null | undefined;
  columns?: RowInspectorCol[];
  defaultMode?: 'kv' | 'tree' | 'json';
  metaText?: string;
  canPrev?: boolean;
  canNext?: boolean;
  canFilter?: boolean;
  maxBodyHeight?: string;
  showFooterActions?: boolean;
}>(), {
  columns: undefined,
  defaultMode: 'kv',
  metaText: '',
  canPrev: undefined,
  canNext: undefined,
  canFilter: false,
  maxBodyHeight: undefined,
  showFooterActions: false,
});

const emit = defineEmits<{
  (e: 'prev'): void;
  (e: 'next'): void;
  (e: 'filter-field', p: { field: string; value: unknown }): void;
}>();

const activePinia = getActivePinia();
const store = (activePinia ? useAppStore(activePinia) : { notify: () => {} }) as ReturnType<typeof useAppStore>;

const mode = ref<'kv' | 'tree' | 'json'>(props.defaultMode);
const kw = ref('');
const hideEmpty = ref(false);

watch(() => props.defaultMode, (m) => { mode.value = m; });

const hasNav = computed(() => props.canPrev !== undefined || props.canNext !== undefined);

const orderedObject = computed<Record<string, unknown>>(() => {
  const rec = props.record;
  if (!rec || typeof rec !== 'object') return {};
  if (!props.columns?.length) return rec;
  const out: Record<string, unknown> = {};
  for (const c of props.columns) out[c.key] = rec[c.key] ?? null;
  return out;
});

interface EntryItem {
  key: string;
  label: string;
  type: string;
  raw: unknown;
  isNull: boolean;
  isEmptyVal: boolean;
  display: string;
  full: string;
  decodedTime: string;
  structBadge: string;
}

const allEntries = computed<EntryItem[]>(() => {
  const rec = props.record;
  if (!rec || typeof rec !== 'object') return [];
  const cols: RowInspectorCol[] = props.columns?.length
    ? props.columns
    : Object.keys(rec).map(k => ({ key: k, label: k }));
  return cols.map(c => {
    const raw = rec[c.key];
    const isNull = raw === null || raw === undefined;
    const isEmptyVal = isNull || raw === '' || (Array.isArray(raw) && raw.length === 0);
    const decodedTime = typeof raw === 'number' ? (epochMsText(raw) || '') : '';
    const structBadge = Array.isArray(raw)
      ? `[${raw.length} 项]`
      : (raw && typeof raw === 'object' ? `{${Object.keys(raw as Record<string, unknown>).length} 键}` : '');
    return {
      key: c.key,
      label: c.label || c.key,
      type: c.type || '',
      raw,
      isNull,
      isEmptyVal,
      display: isNull ? '' : cellText(raw),
      full: isNull ? '' : fullText(raw),
      decodedTime,
      structBadge,
    };
  });
});

const shownEntries = computed(() => {
  let list = allEntries.value;
  if (hideEmpty.value) list = list.filter(e => !e.isEmptyVal);
  const q = kw.value.trim().toLowerCase();
  if (!q) return list;
  return list.filter(e =>
    e.key.toLowerCase().includes(q)
    || e.label.toLowerCase().includes(q)
    || e.full.toLowerCase().includes(q)
    || e.decodedTime.toLowerCase().includes(q),
  );
});

const jsonHtml = computed(() => highlightJson(JSON.stringify(orderedObject.value, null, 2)));

async function copyField(v: unknown) {
  const txt = v === null || v === undefined ? '' : typeof v === 'object' ? JSON.stringify(v, null, 2) : String(v);
  const ok = await copyText(txt);
  store.notify(ok ? 'success' : 'error', ok ? '已复制字段值' : '复制失败');
}
async function copyAllJson() {
  const ok = await copyText(JSON.stringify(orderedObject.value, null, 2));
  store.notify(ok ? 'success' : 'error', ok ? '已复制整行 JSON' : '复制失败');
}
async function copyAllMd() {
  const lines = ['| 字段 | 值 |', '| --- | --- |'];
  for (const e of shownEntries.value) {
    const v = e.isNull ? '∅' : e.full.replace(/\|/g, '\\|').replace(/\r?\n/g, ' ');
    lines.push(`| \`${e.label}\` | ${v} |`);
  }
  const ok = await copyText(lines.join('\n'));
  store.notify(ok ? 'success' : 'error', ok ? '已复制 Markdown 表格' : '复制失败');
}
async function copyAllTsv() {
  const lines = shownEntries.value.map(e => `${e.label}\t${e.isNull ? '' : e.full.replace(/\t|\r?\n/g, ' ')}`);
  const ok = await copyText(lines.join('\n'));
  store.notify(ok ? 'success' : 'error', ok ? '已复制键值 TSV' : '复制失败');
}

defineExpose({ copyAllJson, copyAllMd, copyAllTsv });
</script>

<style scoped>
.rib-root {
  display: flex;
  flex-direction: column;
  gap: var(--sp-2);
  min-height: 0;
}
.rib-bar {
  display: flex;
  flex-direction: column;
  gap: var(--sp-1h);
  padding-bottom: var(--sp-1h);
  border-bottom: 1px solid var(--line);
}
.rib-meta-row {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
  flex-wrap: wrap;
}
.rib-sp { flex: 1 1 auto; }
.rib-nav {
  display: inline-flex;
  align-items: center;
  gap: var(--sp-1);
}
.rib-ctrl-row {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
  flex-wrap: wrap;
}
.rib-seg { flex-shrink: 0; }
.rib-search { flex: 1 1 160px; min-width: 120px; }
.rib-hide-empty { flex-shrink: 0; font-size: var(--fs-xs); color: var(--tx1); }
.rib-alt-acts {
  margin-left: auto;
  display: inline-flex;
  align-items: center;
  gap: var(--sp-1);
}
.rib-content {
  display: flex;
  flex-direction: column;
  gap: var(--sp-0);
  min-height: 0;
}
.rib-row {
  display: grid;
  grid-template-columns: minmax(110px, 160px) minmax(0, 1fr) auto;
  align-items: start;
  gap: var(--sp-2);
  padding: var(--sp-1h) var(--sp-1);
  border-bottom: 1px solid var(--line);
  font-size: var(--fs-xs);
}
.rib-row:hover { background: var(--bg2); border-radius: var(--r-xs); }
.rib-k {
  display: flex;
  flex-direction: column;
  gap: var(--sp-0);
  color: var(--tx1);
  font-weight: 600;
  word-break: break-all;
}
.rib-k-name { line-height: 1.4; }
.rib-type {
  align-self: flex-start;
  font-size: var(--fs-2xs);
  font-weight: 500;
  padding: 0 var(--sp-1);
  border-radius: var(--r-xs);
  background: var(--bg2);
  color: var(--tx2);
}
.rib-v {
  color: var(--tx0);
  word-break: break-word;
  white-space: pre-wrap;
  line-height: 1.5;
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--sp-1h);
}
.rib-null { color: var(--tx2); font-style: italic; }
.rib-time-chip {
  display: inline-flex;
  align-items: center;
  gap: var(--sp-0);
  padding: 0 var(--sp-1h);
  border-radius: var(--r-xs);
  background: var(--ac-soft);
  border: 1px solid var(--ac-line);
  color: var(--ac-hi);
  font-size: var(--fs-2xs);
  white-space: nowrap;
}
.rib-struct-chip {
  padding: 0 var(--sp-1);
  border-radius: var(--r-xs);
  background: var(--bg2);
  color: var(--tx2);
  font-size: var(--fs-2xs);
  white-space: nowrap;
}
.rib-row-acts {
  display: inline-flex;
  align-items: center;
  gap: var(--sp-0);
  flex-shrink: 0;
}
.rib-tree-wrap { padding: var(--sp-1) 0; }
.rib-json {
  margin: 0;
  padding: var(--sp-2) var(--sp-2h);
  border: 1px solid var(--line);
  border-radius: var(--r-s);
  background: var(--bg0);
  font-size: var(--fs-xs);
  line-height: 1.55;
  white-space: pre-wrap;
  word-break: break-word;
}
.rib-foot {
  display: flex;
  align-items: center;
  gap: var(--sp-1h);
  padding-top: var(--sp-2);
  border-top: 1px solid var(--line);
}
</style>
