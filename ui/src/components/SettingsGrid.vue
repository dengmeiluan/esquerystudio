<template>
  <!-- SettingsGrid 是「零表格标记」的设置呈现适配器——
  rows/检索/列宽/键盘行导航全归唯一表格件 DataGrid(mini)，本件只提供
  settings 专属单元格（DotKey/静态/默认徽标/分析器联动）与行右键菜单。
  过滤即定位（内建快筛 + 命中/总数），原 HitNav 的 Enter 跳转随过滤语义退役。 -->
  <div class="sg">
    <DataGrid
      v-if="rows.length"
      class="sg-tbl"
      mode="mini"
      :columns="SG_COLS"
      :rows="rows"
      row-key="k"
      :searchable="filterable"
      :search-placeholder="filterPlaceholder"
      :row-filter="rowMatch"
      :row-class="rowClassOf"
      row-menu
      :body-max-height="maxHeight"
      @row-context-menu="onRowCtx"
    >
      <template #cell-k="{ row }">
        <span class="sg-k">
          <DotKey :k="displayKey(row.k)" :full="row.k" />
          <!-- +1：静态键徽标——只可随重建修改的 index 静态 settings。
 手滚胶囊改用 StatusPill（静态档 tone r=热改会被拒需重建 /
 默认档 tone n），色档归 .pill 单源，sg-badge/sg-static 只留 DOM 锚 -->
          <StatusPill v-if="isStaticKey(row.k)" class="sg-badge sg-static" tone="r" label="静态" title="需重建索引方可修改" />
          <!-- analysis.* 定义行「试」钮——一键跳分词工具验证该组件（预填+自动执行） -->
          <Tip v-if="defTarget(row)" :text="'验证「' + defTarget(row)!.name + '」的分词效果'">
            <button class="sg-try" :aria-label="'验证 ' + defTarget(row)!.name + ' 的分词效果'" @click="goAnalyze(defTarget(row)!)">
              <FlaskConical :size="11" />
            </button>
          </Tip>
          <StatusPill v-if="row.def" class="sg-badge" tone="n" label="默认" title="集群默认值（未显式设置）" />
        </span>
      </template>
      <template #cell-v="{ row }">
        <Tip :text="'点击复制：' + (row.v || '（空）')">
          <span class="sg-v mono" tabindex="0" role="button" @keydown.enter.prevent="copyRow(row)" @keydown.space.prevent="copyRow(row)" @click="copyRow(row)">
            <!-- 引用行（键尾 .analyzer/.tokenizer/.filter/.char_filter/.normalizer）的值
 按逗号拆成可点名字——点名字=跳分词工具验证该组件；名字外区域仍是点击复制；
 链接语义钮走 role=link 范本（无 href 伪链接清零） -->
            <template v-if="analyzeRefs(row)"><template v-for="(t, ti) in analyzeRefs(row)" :key="ti"><!--
              --><Tip :text="'验证「' + t.name + '」的分词效果'"><a class="sg-analyze" role="link" tabindex="0" @keydown.enter.prevent.stop="goAnalyze(t)" @click.stop="goAnalyze(t)">{{ t.name }}</a></Tip><!--
              --><span v-if="ti < analyzeRefs(row)!.length - 1">, </span></template></template>
            <template v-else>{{ row.v === '' ? '—' : row.v }}</template>
          </span>
        </Tip>
      </template>
    </DataGrid>
    <!-- 裸 .empty 迁 EmptyState compact（settings 卡内嵌窄容器） -->
    <EmptyState v-else compact :icon="SlidersHorizontal" :text="emptyText" />
    <!-- 1380：行右键——此前只有「点值=复制 key: value」一条路。运维场景真正要的是
     「这条 setting 的 PUT 片段 / 只复制值 / 复制成 terms 查询」，都得手打。
     一级两项直达 + 一个分组（其余动作收进去），与表格右键同约定。 -->
    <CellContextMenu v-if="rowMenu" :x="rowMenu.x" :y="rowMenu.y" :title="displayKey(rowMenu.r.k)"
      :items="rowMenuItems" @close="rowMenu = null" />
  </div>
</template>

<script setup lang="ts">
/**
 * 全站统一 Settings 呈现组件（DataGrid mini 的设置单元格适配器）。
 * 契约：
 * - dot-key 只在「.」后断行（DotKey <wbr>），零词中撕裂、零溢出
 * - 值点击复制（key: value 全量），空值给 —
 * - 默认值行灰显 + 「默认」徽标（含默认值场景由调用方 mergeDefaultRows 合流传入）
 * - 内建过滤（key/value 双命中 + 命中计数）归 DataGrid searchable；
 *   行右键/菜单键归 DataGrid rowMenu（emit row-context-menu）。
 */
import { computed, ref } from 'vue';
import { useRouter } from 'vue-router';
import { FlaskConical, Copy, Braces, ClipboardList, SlidersHorizontal } from 'lucide-vue-next';
import { useAppStore } from '../stores/app';
import { copyText } from '../utils/format';
import { filterSettingRows, isStaticSettingKey, type SettingRow } from '../utils/settingsView';
import DataGrid, { type MiniTableColumn } from './DataGrid.vue';
import EmptyState from './EmptyState.vue';
import DotKey from './DotKey.vue';
import StatusPill from './StatusPill.vue';
import Tip from './Tip.vue';
import CellContextMenu, { type CcmItem } from './CellContextMenu.vue';

const props = withDefaults(defineProps<{
  rows: SettingRow[];
  /** 展示时剪掉的前缀（如 'index.'），title/复制仍是全量 key */
  stripPrefix?: string;
  filterable?: boolean;
  filterPlaceholder?: string;
  maxHeight?: string;
  emptyText?: string;
  /** 分析器联动上下文（所属索引名）——传入后 analysis.* 定义/引用行出现
 「试」/可点名字，跳 /analyze 预填并自动执行；不传零增量 */
  analyzeIndex?: string;
}>(), {
  stripPrefix: '',
  filterable: false,
  filterPlaceholder: '过滤 key / value…',
  maxHeight: '',
  emptyText: '无 settings',
  analyzeIndex: '',
});

const store = useAppStore();

/* 列声明：键列零收缩（长 dot-key 由 DotKey 断行），值列右对齐（宽容器同样右对齐，
   与原 container 查询宽档的「值紧随键列」语义一致，列边界由表格布局承担） */
const SG_COLS: MiniTableColumn[] = [
  { key: 'k', label: '设置键' },
  { key: 'v', label: '值', align: 'right' },
];
/* 检索口径与原 filterSettingRows 逐字同源（全量 key + value 双命中） */
function rowMatch(r: Record<string, unknown>, q: string): boolean {
  return filterSettingRows([r as unknown as SettingRow], q).length > 0;
}
function rowClassOf(r: SettingRow): string | undefined {
  return r.def ? 'sg-def' : undefined;
}

function displayKey(k: string): string {
  return props.stripPrefix && k.startsWith(props.stripPrefix) ? k.slice(props.stripPrefix.length) : k;
}

/* ═══ +1：静态键徽标 ═══
 ES 静态 index settings 清单——合并 utils/settingsView#isStaticSettingKey
 单源（MappingView 折叠节头「静态 M」摘要共用），本类只留调用。 */
function isStaticKey(k: string): boolean {
  return isStaticSettingKey(k);
}
async function copyRow(r: SettingRow) {
  if (await copyText(r.k + ': ' + r.v)) store.notify('success', '已复制 ' + displayKey(r.k));
}

/* ═══ 1380：行右键 ═══
   把这一条拼进 PUT /_settings 的片段、只要值、或直接生成 term 查询去核对库里的实际值。
   一级两项直达（复制键值 / 复制 PUT 片段），其余进「更多…」分组。 */
const rowMenu = ref<{ x: number; y: number; r: SettingRow } | null>(null);
function onRowCtx(p: { row: SettingRow; x: number; y: number }) {
  rowMenu.value = { x: p.x, y: p.y, r: p.row };
}
const rowMenuItems = computed<CcmItem[]>(() => {
  const m = rowMenu.value;
  if (!m) return [];
  const r = m.r;
  const putBody = JSON.stringify({ [r.k.replace(/^index\./, '')]: r.v }, null, 2);
  return [
    { key: 'copy-kv', label: '复制键值（key: value）', icon: Copy, run: () => void copyRow(r) },
    { key: 'copy-put', label: '复制 PUT 设置片段', icon: Braces, run: () => {
        void copyText(putBody).then(ok => store.notify(ok ? 'success' : 'error', ok ? '已复制 PUT 片段' : '复制失败'));
      } },
    { key: 'more-group', label: '更多…', icon: ClipboardList, sep: true, children: [
      { key: 'copy-key', label: '只复制键名', icon: Copy, run: () => {
          void copyText(r.k).then(ok => store.notify(ok ? 'success' : 'error', ok ? '已复制键名' : '复制失败'));
        } },
      { key: 'copy-val', label: '只复制值', icon: Copy, run: () => {
          void copyText(r.v).then(ok => store.notify(ok ? 'success' : 'error', ok ? '已复制值' : '复制失败'));
        } },
      { key: 'copy-term', label: '复制为查询片段（term）', icon: Braces, run: () => {
          const q = JSON.stringify({ term: { [r.k]: r.v } }, null, 2);
          void copyText(q).then(ok => store.notify(ok ? 'success' : 'error', ok ? '已复制 term 查询' : '复制失败'));
        } },
    ] },
  ];
});

/* ═══ ：分析器联动（analyzeIndex 传入才启用）═══
 定义行：index.analysis.<kind>.<name>(.*) 键 → 行名旁「试」钮（kind: analyzer/tokenizer/
 filter/char_filter/normalizer）；引用行：键尾 .analyzer/.tokenizer/.filter/.char_filter/
 .normalizer 的逗号分隔值 → 每个名字可点。目的地 /analyze?idx&kind&name 预填并自动执行。 */
const router = useRouter();
const DEF_CHILD_RE = /^index\.analysis\.(analyzer|tokenizer|filter|char_filter|normalizer)\.([^.]+)\./;
const REF_TAIL_RE = /\.(analyzer|tokenizer|filter|char_filter|normalizer)$/;
interface AnalyzeTarget { kind: string; name: string }
function defTarget(r: SettingRow): AnalyzeTarget | null {
  if (!props.analyzeIndex) return null;
  /* 引用尾段行（.tokenizer/.filter/…）的联动在值名字上（analyzeRefs），不重复出「试」钮 */
  if (REF_TAIL_RE.test(r.k)) return null;
  const m = r.k.match(DEF_CHILD_RE);
  return m ? { kind: m[1], name: m[2] } : null;
}
function analyzeRefs(r: SettingRow): AnalyzeTarget[] | null {
  if (!props.analyzeIndex || defTarget(r)) return null;
  const m = r.k.match(REF_TAIL_RE);
  if (!m || !r.v) return null;
  const names = r.v.split(',').map(s => s.trim()).filter(Boolean);
  /* 名字含空格/超长=不是组件名（自然语言值），整行保持原样 */
  if (!names.length || names.some(n => n.length > 64 || /\s/.test(n))) return null;
  return names.map(name => ({ name, kind: m[1] }));
}
function goAnalyze(t: AnalyzeTarget) {
  router.push({ path: '/analyze', query: { ...(props.analyzeIndex ? { idx: props.analyzeIndex } : {}), kind: t.kind, name: t.name } });
}
</script>

<style scoped>
.sg { min-width: 0; container-type: inline-size; }
/* 值列右对齐归列语义（SG_COLS align:'right'）；563 宽容器变体保留——
   全宽下值列左对齐，避免键值跨数百 px 视觉断裂；窄容器（IndexHub 右栏）不触发零变 */
@container (min-width: 760px) {
  .sg :deep(td.num-col), .sg :deep(th.dg-th-r) { text-align: left; }
}
.sg :deep(tr.sg-def) { opacity: .55; }
.sg-k { display: inline-flex; flex-wrap: wrap; align-items: baseline; min-width: 0; }
.sg-v {
  color: var(--tx0); cursor: pointer;
  overflow-wrap: anywhere; word-break: normal;
}
.sg-v:hover { color: var(--ac-hi); }
/* sg-badge/sg-static 改用 StatusPill（静态档 tone r / 默认档 tone n）——
 尺寸/色值归 .pill 单源（pillSingleTrack MERGED 同步更新登记），本类只留行内落位 */
.sg-badge { margin-left: var(--sp-1h); vertical-align: 1px; }
/* 分析器联动——「试」钮与可点名字（info 蓝虚线=链接语义） */
.sg-try {
  display: inline-flex; align-items: center; margin-left: 5px; padding: 1px var(--sp-1);
  border: 0; border-radius: var(--r-s); background: transparent; color: var(--info);
  cursor: pointer; vertical-align: 1px;
}
.sg-try:hover { color: var(--ac-hi); background: var(--ac-soft); }
.sg-analyze { color: var(--info); cursor: pointer; text-decoration: underline dotted; text-underline-offset: 2px; }
.sg-analyze:hover { color: var(--ac-hi); }
</style>
