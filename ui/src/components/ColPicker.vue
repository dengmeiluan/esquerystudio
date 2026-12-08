<template>
  <n-popover
    trigger="click"
    placement="bottom-end"
    :show-arrow="false"
    raw
    :show="open"
    @update:show="open = $event"
  >
    <template #trigger>
      <button
        ref="btnEl"
        type="button"
        class="btn sm ghost dg-tool-btn"
        :class="{ on: open }"
        aria-haspopup="true"
        :aria-expanded="open"
        v-tip="'选择显示的列（按索引记忆）'"
        :aria-label="`选择显示的列（当前 ${selected.length}/${cols.length} 列）`"
      >
        <Columns3 :size="13" />
        <span v-if="label" class="cp-label">{{ label }}</span>
      </button>
    </template>
    <div v-if="open" class="col-pick" role="dialog" aria-label="列选择">
      <div class="col-pick-hd">
        <span>列显示</span>
        <span class="col-pick-cnt mono">{{ selected.length }}/{{ cols.length }}</span>
      </div>
      <TextInput v-if="cols.length > 6" v-model="kw" input-class="inp" size="sm" clearable placeholder="搜字段…" aria-label="搜索字段" />
      <div class="col-pick-row">
        <button type="button" class="btn sm ghost" @click="emit('update:selected', cols.slice())">全选</button>
        <button type="button" class="btn sm ghost" @click="emit('update:selected', cols.slice(0, firstN))">前 {{ firstN }}</button>
        <button type="button" class="btn sm ghost cp-n-step" aria-label="减少默认列数" v-tip="'减少「前 N」的 N'" :disabled="firstN <= 1" @click="firstN = Math.max(1, firstN - 1)">−</button>
        <button type="button" class="btn sm ghost cp-n-step" aria-label="增加默认列数" v-tip="'增加「前 N」的 N'" :disabled="firstN >= 30" @click="firstN = Math.min(30, firstN + 1)">＋</button>
      </div>
      <div class="col-pick-list">
        <div v-for="c in filtered" :key="c" class="col-pick-item">
          <n-checkbox
            :checked="selected.includes(c)"
            :disabled="selected.length <= 1 && selected.includes(c)"
            size="small"
            v-tip="selected.length <= 1 && selected.includes(c) ? '至少保留一列' : ''"
            @update:checked="() => toggle(c)"
          >
            <span v-if="types?.[c]" class="cp-type mono mft-type" :data-t="types[c]">{{ types[c] }}</span>
            <span class="mono cp-name"><MarkText :text="c" :kw="kw" /></span>
          </n-checkbox>
          <span v-if="selected.includes(c)" class="cp-mv">
            <button type="button" class="btn xxs ghost cp-mv-btn" aria-label="上移" v-tip="'上移'" :disabled="c === selected[0]"
              @click.stop.prevent="move(c, -1)">▲</button>
            <button type="button" class="btn xxs ghost cp-mv-btn" aria-label="下移" v-tip="'下移'" :disabled="c === selected[selected.length - 1]"
              @click.stop.prevent="move(c, 1)">▼</button>
          </span>
          <button type="button" class="btn xxs ghost cp-mv-btn" aria-label="定位到该列" v-tip="'定位到该列（表格滚动过去并闪烁列头）'"
            @click.stop.prevent="emit('locate', c); open = false"><Crosshair :size="11" /></button>
        </div>
        <div v-if="!filtered.length" class="col-pick-none">无匹配字段</div>
      </div>
    </div>
  </n-popover>
</template>

<script setup lang="ts">
import { ref, computed, watch, nextTick, onBeforeUnmount } from 'vue';
import { NPopover, NCheckbox } from 'naive-ui';
import { Columns3, Crosshair } from 'lucide-vue-next';
import MarkText from './MarkText.vue';
import TextInput from './TextInput.vue';
import { usePref } from '../composables/urlState';

const props = defineProps<{
  cols: string[];
  selected: string[];
  label?: string;
  types?: Record<string, string>;
}>();

const emit = defineEmits<{
  (e: 'update:selected', v: string[]): void;
  (e: 'locate', col: string): void;
}>();

const open = ref(false);
const kw = ref('');
const btnEl = ref<HTMLButtonElement | null>(null);
const firstN = usePref<number>('table.firstn', 6);

const filtered = computed(() => {
  const k = kw.value.trim().toLowerCase();
  return k ? props.cols.filter(c => c.toLowerCase().includes(k)) : props.cols;
});

function toggle(c: string) {
  if (props.selected.includes(c)) {
    /* 至少保留一列：禁止把最后一列取消勾选造成空表闪回 */
    if (props.selected.length <= 1) return;
    emit('update:selected', props.selected.filter(x => x !== c));
  } else {
    emit('update:selected', [...props.selected, c]);
  }
}

function move(c: string, dir: -1 | 1) {
  const next = props.selected.slice();
  const i = next.indexOf(c);
  const j = i + dir;
  if (i < 0 || j < 0 || j >= next.length) return;
  [next[i], next[j]] = [next[j]!, next[i]!];
  emit('update:selected', next);
}

function onEsc(e: KeyboardEvent) {
  if (e.key !== 'Escape') return;
  e.stopPropagation();
  if (kw.value) { kw.value = ''; return; }
  open.value = false;
  nextTick(() => btnEl.value?.focus());
}

watch(open, (v) => {
  if (v) {
    kw.value = '';
    document.addEventListener('keydown', onEsc, true);
  } else {
    document.removeEventListener('keydown', onEsc, true);
  }
});

onBeforeUnmount(() => document.removeEventListener('keydown', onEsc, true));
</script>

<style scoped>
.col-pick {
  display: flex;
  flex-direction: column;
  gap: var(--sp-1);
  min-width: 244px;
  max-width: 340px;
  padding: var(--sp-1h);
  background: var(--bg1);
  border: 1px solid var(--line-strong);
  border-radius: var(--r-m);
  box-shadow: var(--shadow-pop);
}
.col-pick-hd {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: var(--fs-xs);
  font-weight: 600;
  color: var(--tx1);
  padding: 0 var(--sp-1);
}
.col-pick-cnt {
  font-size: var(--fs-2xs);
  color: var(--ac-hi);
  background: var(--ac-soft);
  padding: 0 var(--sp-1h);
  border-radius: 99px;
  font-variant-numeric: tabular-nums;
}
.col-pick-row {
  display: flex;
  align-items: center;
  gap: var(--sp-1);
  padding-bottom: var(--sp-1);
  border-bottom: 1px solid var(--line);
}
.col-pick-list {
  display: flex;
  flex-direction: column;
  gap: 1px;
  max-height: 260px;
  overflow-y: auto;
  overscroll-behavior: contain;
}
.col-pick-item {
  display: flex;
  align-items: center;
  gap: var(--sp-1h);
  padding: var(--sp-1) var(--sp-1h);
  border-radius: var(--r-xs);
  cursor: pointer;
  font-size: var(--fs-sm);
  transition: background-color var(--tr);
}
.col-pick-item:hover {
  background: var(--bg2);
}
.col-pick-none {
  padding: var(--sp-2h);
  text-align: center;
  color: var(--tx2);
  font-size: var(--fs-sm);
}
.cp-label {
  font-size: var(--fs-sm);
}
.cp-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.cp-type {
  flex: none;
  font-size: var(--fs-2xs);
  padding: 0 5px;
  border-radius: var(--r-xs);
  line-height: 16px;
}
:where(.cp-type) {
  color: var(--muted);
  background: var(--hl);
}
.cp-mv {
  flex: none;
  display: inline-flex;
  gap: var(--sp-0);
  margin-left: auto;
}
.cp-mv-btn {
  padding: 0 var(--sp-1);
  line-height: 16px;
  height: 16px;
  font-size: var(--fs-2xs);
}
</style>
