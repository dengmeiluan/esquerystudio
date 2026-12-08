<template>
  <div class="ja" :class="{ fill }">
    <div class="ja-bar">
      <span class="ja-dot" :class="'ja-' + validity" v-tip="validity === 'ok' ? 'JSON 合法' : validity === 'bad' ? 'JSON 非法' : '空'" />
      <span v-if="validity === 'bad'" class="ja-err" v-tip="errDetail">{{ errLocLabel }}{{ errMsg }}</span>
      <span v-else-if="versionHints.length" class="ja-ver-warn" v-tip="versionHints.join('；')">
        {{ versionHints[0] }}
      </span>
      <span style="flex:1" />
      <!-- 智能一键纠错（仅非法且非只读时浮现：去注释/单引号/未引键/尾逗号/补括号） -->
      <button v-if="!readonly && validity === 'bad'" type="button" class="ja-btn ja-fix"
        v-tip="'智能修复常见 JSON 错误（移除注释、单引号转双引号、补键名引号、去尾逗号、补闭合括号）'"
        @click="autoFix">
        <Sparkles :size="11" /> 智能修复
      </button>
      <!-- W2：readonly 态格式化/压缩（编辑动作）隐藏、复制保留——缺省分支零改动，
 既有消费方（不传 readonly）渲染逐字节不变 -->
      <button v-if="!readonly" type="button" class="ja-btn" v-tip="'格式化（2 空格缩进；支持自动清理注释与尾逗号）'" @click="fmt"><WrapText :size="11" /> 格式化</button>
      <button v-if="!readonly" type="button" class="ja-btn" v-tip="'压缩为单行'" @click="minify"><FoldVertical :size="11" /> 压缩</button>
      <button type="button" class="ja-btn" v-tip="'复制全文'" @click="copy"><Copy :size="11" /> 复制</button>
    </div>
    <!-- submit = MonacoEditor 既有 Ctrl+Enter（es-execute action）透传。
 纯新增 emit：不监听的既有消费方行为零变化（Ctrl+Enter 此前在 JsonArea 内即
 emit('execute') 无人接，透传后同样无人接）。 -->
    <MonacoEditor
      ref="meRef"
      :model-value="modelValue"
      language="json"
      :height="fill ? '100%' : `${rows * 19 + 16}px`"
      :readonly="readonly"
      :dsl-assist="dslAssist"
      :font-size="fontSize"
      @update:model-value="emit('update:modelValue', $event)"
      @execute="emit('submit')"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue';
import { getActivePinia } from 'pinia';
import { Copy, WrapText, FoldVertical, Sparkles } from 'lucide-vue-next';
import { copyText } from '../utils/format';
import { repairJson, jsonErrorPosition, diagnoseJsonVersionHints } from '../utils/jsonc';
import { useAppStore } from '../stores/app';
import MonacoEditor from './MonacoEditor.vue';
import type { BodyKind } from '../utils/dslCompletionContext';

/* placeholder 保留签名仅为 15 处调用零改动：Monaco 无 placeholder 概念，
 空态语义由 validity 圆点（ja-empty）承担 */
const props = withDefaults(defineProps<{
  modelValue: string;
  rows?: number;
  placeholder?: string;
  fill?: boolean;
  /* v3.0.1:透传 MonacoEditor dslAssist——DSL 编辑器统一字段智能补全(IndexHub 查询 tab 等),默认关不影响既有调用方
 契约补 analyzers 可选字段(MonacoEditor.vue 同名契约此前分叉——Monaco 侧 524+1 已扩,
 本统一件漏跟),对象整体透传内层 Monaco,缺席=analyzer 值位通道关,15 处既有调用零改动
 契约再补 terms 可选字段(533 同款对齐——Monaco 侧 658 已扩,值位动态候选
 top20 经整体透传直达内层 Monaco,缺席=零注册行为逐字节现状) */
  dslAssist?: { fields: () => { path: string; type: string }[]; bodyKind?: () => BodyKind; analyzers?: () => string[]; terms?: (field: string, prefix: string) => Promise<string[]> };
  /* W2：readonly 通道——薄透传内层 Monaco readOnly（MonacoEditor 契约既有，含运行时
 watch 追随），缺省 false=既有行为逐字节不变、既有消费方零感知。readonly 态最小确定解：
 格式化/压缩（编辑动作）隐藏、复制保留；高度模型不动（rows 换算/fill 原样）——消费方要
 「随内容生长至封顶」用 rows=min(内容行数,封顶行数) 表达（纯内容函数，无 DOM 测量回路，
 Xmigrate 源配置预览即此消费形态） */
  readonly?: boolean;
  /* 字号薄透传——内层 Monaco 既有可选 prop（同步补 watch 响应缺角），
 缺席=undefined 透传、内层 withDefaults 缺省档 12.5 承接，既有 21 处消费方零感知；
 IH 查询 tab 编辑器（ih.font）首消费 */
  fontSize?: number;
}>(), { rows: 10, placeholder: '', fill: false, readonly: false });
const emit = defineEmits<{
  (e: 'update:modelValue', v: string): void;
  /* Ctrl+Enter 提交透传（来源 MonacoEditor 既有 execute action），可选监听零影响 */
  (e: 'submit'): void;
}>();
/* store 惰性取用：notify 只发生在按钮回调路径（非法 JSON 格式化/压缩、复制结果），
 setup 顶层不取 store——组件挂载不再强制 pinia 在场，无 pinia 的消费端 spec 零耦合；
 回调实际触发时 pinia 必已由宿主挂好（App 及所有挂按钮的用法都在 pinia 之内） */
function notifyStore() { return useAppStore(); }
const errMsg = ref('');
const errDetail = ref('');
const errLocLabel = ref('');

const validity = computed<'ok' | 'bad' | 'empty'>(() => {
  const s = (props.modelValue || '').trim();
  if (!s) { errMsg.value = ''; errDetail.value = ''; errLocLabel.value = ''; return 'empty'; }
  try {
    JSON.parse(s);
    errMsg.value = '';
    errDetail.value = '';
    errLocLabel.value = '';
    return 'ok';
  } catch (e: any) {
    const full = String(e?.message || '');
    const loc = jsonErrorPosition(props.modelValue || '', full);
    errLocLabel.value = loc ? `L${loc.line}:${loc.col} · ` : '';
    errDetail.value = full;
    errMsg.value = full.slice(0, 60);
    return 'bad';
  }
});

/* 多集群版本无感诊断：仅在 pinia 已激活且当前集群 ES 版本已知时给出高版本特性兼容提示 */
const versionHints = computed(() => {
  if (!getActivePinia() || validity.value !== 'ok') return [];
  const caps = useAppStore().esCaps;
  return diagnoseJsonVersionHints(props.modelValue || '', caps);
});

function autoFix() {
  const r = repairJson(props.modelValue || '');
  if (r.ok) {
    emit('update:modelValue', r.fixed);
    if (getActivePinia()) notifyStore().notify('success', `已智能修复：${r.changes.join('、')}`);
  } else if (getActivePinia()) {
    notifyStore().notify('warning', '无法自动修复：' + (r.error || '请检查 JSON 结构'));
  }
}
function fmt() {
  try { emit('update:modelValue', JSON.stringify(JSON.parse(props.modelValue), null, 2)); }
  catch {
    const r = repairJson(props.modelValue || '');
    if (r.ok) {
      emit('update:modelValue', r.fixed);
      if (getActivePinia()) notifyStore().notify('success', `已修复并格式化（${r.changes.join('、')}）`);
    } else if (getActivePinia()) {
      notifyStore().notify('warning', 'JSON 非法，无法格式化');
    }
  }
}
function minify() {
  try { emit('update:modelValue', JSON.stringify(JSON.parse(props.modelValue))); }
  catch {
    const r = repairJson(props.modelValue || '');
    if (r.ok) {
      emit('update:modelValue', JSON.stringify(JSON.parse(r.fixed)));
      if (getActivePinia()) notifyStore().notify('success', `已修复并压缩（${r.changes.join('、')}）`);
    } else if (getActivePinia()) {
      notifyStore().notify('warning', 'JSON 非法，无法压缩');
    }
  }
}
async function copy() {
  const ok = await copyText(props.modelValue || '');
  notifyStore().notify(ok ? 'success' : 'error', ok ? '已复制' : '复制失败');
}

/* 外部聚焦入口（粘贴导入弹窗打开即聚焦，替代原裸 textarea 的 autofocus）。
 MonacoEditor 已 expose getEditor，此处仅转发——未挂载/已销毁/测试 stub 无该能力时
 双可选链静默，不抛错。 */
const meRef = ref<InstanceType<typeof MonacoEditor> | null>(null);
function focus() { meRef.value?.getEditor?.()?.focus(); }
/* setMarkers 透传——父面把 lint findings 注入内层 Monaco 划线
 （MonacoEditor 已 expose setMarkers，此前全站仅 DslQueryView 直挂 Monaco 消费；
 JsonArea 统一件包了内层 Monaco，父面拿不到实例，此处补同签名出口）。
 severity 结构类型与 MonacoEditor.setMarkers 泛型约束同形（info 由调用方降级 hint 后再喂，
 DslQueryView 同口径）；未挂载/测试 stub 时可选链静默返回 undefined。 */
type MarkerFinding = { message: string; suggestion: string; severity: 'warning' | 'hint' | 'error'; anchor: string; nth: number; rule?: string };
function setMarkers(findings: MarkerFinding[]) {
  return meRef.value?.setMarkers?.(findings);
}
/* getEditor 透传——父面拿内层 Monaco 实例（IndexHub Ctrl+I 补全接线等
 useMonacoLocate/DevToolsView registerFormatKeybind 同通道；MonacoEditor :931 已 expose
 getEditor，此处仅转发）。全站多宿主（AR/IH/Doc）共用本组件，expose 纯增量：
 未挂载/已销毁/测试 stub 无该能力时双可选链静默，不抛错。 */
function getEditor() { return meRef.value?.getEditor?.(); }
defineExpose({ focus, setMarkers, getEditor });
</script>

<style scoped>
.ja { display: flex; flex-direction: column; border: 1px solid var(--line); border-radius: var(--r-s); overflow: hidden; background: var(--bg0); }
.ja:focus-within { border-color: var(--ac); }
.ja-bar { display: flex; align-items: center; gap: var(--sp-1h); padding: 3px var(--sp-2); border-bottom: 1px solid var(--line); background: var(--bg1); }
.ja-dot { width: 7px; height: 7px; border-radius: 50%; flex-shrink: 0; }
/* 状态类带 ja- 前缀：裸 empty 会被 theme.css 全局空态类 .empty 的 padding 撑成大椭圆 */
.ja-dot.ja-ok { background: var(--ok); }
.ja-dot.ja-bad { background: var(--err); }
.ja-dot.ja-empty { background: var(--tx2); opacity: .5; }
.ja-err { font-size: var(--fs-xs); color: var(--err); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 50%; }
.ja-ver-warn { font-size: var(--fs-2xs); color: var(--warn); background: var(--warn-soft); border: 1px solid var(--warn-line); border-radius: var(--r-xs); padding: 0 var(--sp-1h); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 52%; }
.ja-btn {
  display: inline-flex; align-items: center; gap: 3px; font-size: var(--fs-xs);
  background: none; border: none; cursor: pointer; color: var(--tx2);
  padding: var(--sp-0) 5px; border-radius: var(--r-xs); font-family: inherit;
}
.ja-btn:hover { color: var(--tx0); background: var(--bg2); }
.ja-btn.ja-fix { color: var(--ac-hi); background: var(--ac-soft); border: 1px solid var(--ac-line); font-weight: 560; }
.ja-btn.ja-fix:hover { background: color-mix(in srgb, var(--ac) 22%, transparent); color: var(--tx0); }
/* MonacoEditor 的 .monaco-host 自带 border/radius，与 .ja 外壳叠加出双层边框——组件内统一剥掉 */
.ja :deep(.monaco-host) { border: none; border-radius: 0; }
/* fill：调用方卡片给定高度/flex 容器时编辑器吃满剩余高度。
 内联 height 由 !important 接管，MonacoEditor automaticLayout 跟随容器尺寸 */
.ja.fill { flex: 1; min-height: 0; }
.ja.fill :deep(.monaco-host) { height: auto !important; flex: 1; min-height: 0; }
</style>
