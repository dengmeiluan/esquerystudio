<template>
  <!-- 全站统一搜索过滤条（页头过滤胶囊 + DataGrid 内建快筛 + 面板搜索单源合一） -->
  <div class="sfb" :class="[`sfb-${size}`, { 'is-filled': !!modelValue, 'is-disabled': disabled }]" v-bind="$attrs">
    <Search :size="size === 'sm' ? 12 : 13" class="sfb-ic" aria-hidden="true" />
    <TextInput
      ref="tiRef"
      :input-class="['sfb-i', inputClass].filter(Boolean).join(' ')"
      :model-value="modelValue"
      :placeholder="placeholder"
      :disabled="disabled"
      :aria-label="ariaLabel || placeholder"
      @update:model-value="emit('update:modelValue', $event)"
      @keydown.enter.prevent="emit('enter', $event)"
      @keydown.esc.prevent="onClear"
    />
    <span v-if="showCount" class="sfb-count mono" aria-live="polite">{{ matched }}/{{ total }}</span>
    <button
      v-if="clearable && modelValue && !disabled"
      type="button"
      class="sfb-clear"
      tabindex="-1"
      aria-label="清除检索词"
      v-tip="'清除检索词（Esc 亦可）'"
      @mousedown.prevent
      @click="onClear"
    ><X :size="11" /></button>
    <slot />
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue';
import { Search, X } from 'lucide-vue-next';
import TextInput from './TextInput.vue';

defineOptions({ inheritAttrs: false });

const props = withDefaults(defineProps<{
  modelValue: string;
  placeholder?: string;
  ariaLabel?: string;
  inputClass?: string;
  size?: 'md' | 'sm';
  clearable?: boolean;
  matched?: number;
  total?: number;
  disabled?: boolean;
}>(), {
  placeholder: '搜索…',
  ariaLabel: '',
  inputClass: '',
  size: 'md',
  clearable: false,
  matched: undefined,
  total: undefined,
  disabled: false,
});

const emit = defineEmits<{
  (e: 'update:modelValue', v: string): void;
  (e: 'enter', ev: KeyboardEvent): void;
  (e: 'clear'): void;
}>();

const tiRef = ref<{ focus: () => void; select: () => void } | null>(null);

const showCount = computed(() =>
  props.matched != null && props.total != null && props.modelValue.trim().length > 0,
);

function onClear() {
  if (!props.modelValue) return;
  emit('update:modelValue', '');
  emit('clear');
  tiRef.value?.focus();
}

defineExpose({
  focus: () => tiRef.value?.focus(),
  select: () => tiRef.value?.select(),
});
</script>

<style scoped>
.sfb {
  display: inline-flex;
  align-items: center;
  gap: var(--sp-1h);
  background: var(--panel);
  border: 1px solid var(--border-subtle);
  border-radius: var(--r-m);
  transition: border-color var(--tr), box-shadow var(--tr), background-color var(--tr);
}
.sfb:focus-within {
  border-color: var(--ac-line);
  box-shadow: var(--focus-ring);
}
.sfb.is-disabled {
  opacity: .55;
  cursor: not-allowed;
}
.sfb-ic {
  flex: none;
  color: var(--tx2);
  transition: color var(--tr);
}
.sfb:focus-within .sfb-ic {
  color: var(--ac-hi);
}
/* 紧凑档：表格工具行与高密度面板快筛（与 .btn.sm 同高对齐） */
.sfb-sm {
  min-height: 26px;
  padding: 0 var(--sp-2);
  gap: var(--sp-1);
  background: var(--bg2);
  border-color: var(--line);
  border-radius: var(--r-s);
  font-size: var(--fs-xs);
}
.sfb > :deep(.ti) {
  flex: 1;
  min-width: 0;
}
.sfb :deep(.sfb-i),
.sfb :deep(.sfb-i:focus) {
  flex: 1;
  min-width: 0;
  width: 100%;
  padding: 0 2px;
  background: transparent;
  border: 0;
  outline: 0;
  box-shadow: none;
  color: var(--text);
  font: inherit;
}
.sfb-sm :deep(.sfb-i) {
  height: 24px;
  font-size: var(--fs-xs);
}
.sfb-count {
  flex: none;
  font-size: var(--fs-2xs);
  color: var(--ac-hi);
  background: var(--ac-soft);
  padding: 0 var(--sp-1);
  border-radius: var(--r-xs);
  line-height: 16px;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
.sfb-clear {
  flex: none;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 16px;
  height: 16px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--tx2);
  cursor: pointer;
  transition: color var(--tr), background-color var(--tr), transform 120ms ease-out;
}
@media (hover: hover) and (pointer: fine) {
  .sfb-clear:hover {
    color: var(--tx0);
    background: var(--hover);
  }
}
.sfb-clear:active {
  transform: scale(0.92);
}
@media (prefers-reduced-motion: reduce) {
  .sfb, .sfb-ic, .sfb-clear { transition: none; }
}
</style>
