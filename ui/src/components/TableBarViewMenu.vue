<!-- 统一表格「视图 ⋯」菜单组件：
  · 单触发钮 + NPopover raw（传送到 body，绝不在滚动/溢出容器内被裁切）
  · 彻底修复原 DataGrid + TableBarViewMenu 双触发钮叠加 Bug
  · 内建 Esc 关闭并归还焦点给触发钮（无障碍键盘闭环） -->
<template>
  <n-popover
    trigger="click"
    placement="bottom-end"
    :show-arrow="false"
    raw
    :show="open"
    @update:show="onShow"
  >
    <template #trigger>
      <button
        v-if="variant === 'full'"
        ref="btnEl"
        type="button"
        aria-label="视图设置"
        class="btn sm ghost dg-tool-btn"
        :class="{ on: open }"
        aria-haspopup="menu"
        :aria-expanded="open"
        v-tip="'视图：行高、列宽、聚合行、转置与语义格式化'"
        @click.stop="emit('open-change', !open)"
      >
        <SlidersHorizontal :size="13" /><span class="dg-tool-t">视图 ⋯</span>
      </button>
      <button
        v-else
        ref="btnEl"
        type="button"
        class="btn sm ghost dg-fs-btn dg-fs-view-btn"
        :class="{ on: open, open }"
        aria-label="视图设置"
        aria-haspopup="menu"
        :aria-expanded="open"
        v-tip="'表格视图：聚合行 / 转置 / 语义格式化'"
        @click.stop="emit('open-change', !open)"
      >
        <Table :size="13" />
      </button>
    </template>
    <div
      v-if="open"
      class="dg-menu"
      style="background:var(--bg1)"
      role="menu"
      aria-label="视图设置"
      @click.stop
    >
      <template v-if="variant === 'full'">
        <div class="dg-m-t">行高（当前：{{ rowHLabel }}）</div>
        <button type="button" class="dg-mi" :class="{ on: rowH === 'compact' }" role="menuitemradio" :aria-checked="rowH === 'compact'"
          @click="setRowH?.('compact'); emit('pick')">
          <span class="dg-mi-check"><Check v-if="rowH === 'compact'" :size="11" /></span>紧凑
        </button>
        <button type="button" class="dg-mi" :class="{ on: rowH === 'standard' }" role="menuitemradio" :aria-checked="rowH === 'standard'"
          @click="setRowH?.('standard'); emit('pick')">
          <span class="dg-mi-check"><Check v-if="rowH === 'standard'" :size="11" /></span>标准
        </button>
        <button type="button" class="dg-mi" :class="{ on: rowH === 'cozy' }" role="menuitemradio" :aria-checked="rowH === 'cozy'"
          @click="setRowH?.('cozy'); emit('pick')">
          <span class="dg-mi-check"><Check v-if="rowH === 'cozy'" :size="11" /></span>宽松
        </button>
        <div class="dg-m-sep" role="separator"></div>
        <button type="button" aria-label="重置全部列宽" class="dg-mi" role="menuitem" v-tip="'重置全部列宽（拖拽过的列回原始宽）'"
          :disabled="!widthsCount" @click="emit('reset-widths'); emit('pick')">
          <span class="dg-mi-check"><RotateCcw :size="11" /></span>重置全部列宽
        </button>
        <template v-if="$slots.extra">
          <div class="dg-m-sep" role="separator"></div>
          <slot name="extra" />
        </template>
        <div class="dg-m-sep" role="separator"></div>
      </template>
      <div class="dg-m-t">表格视图</div>
      <button type="button" class="dg-mi" :class="{ on: agg }" role="menuitemcheckbox" :aria-checked="agg"
        :aria-label="agg ? '聚合行：开' : '聚合行：关'"
        v-tip="'底部聚合行（数值列 Σ/avg；勾选行时只算所见集）'"
        @click="emit('update:agg', !agg); emit('pick')">
        <span class="dg-mi-check"><Check v-if="agg" :size="11" /></span>聚合行
      </button>
      <button v-if="transposeEnabled" type="button" class="dg-mi" :class="{ on: transpose }" role="menuitemcheckbox" :aria-checked="transpose"
        :aria-label="transpose ? '转置视图：开' : '转置视图：关'"
        v-tip="transposeTip"
        @click="emit('update:transpose', !transpose); emit('pick')">
        <span class="dg-mi-check"><Check v-if="transpose" :size="11" /></span>转置视图
      </button>
      <button type="button" class="dg-mi" :class="{ on: sem }" role="menuitemcheckbox" :aria-checked="sem"
        :aria-label="sem ? '语义格式化：开' : '语义格式化：关'"
        v-tip="'语义格式化（bytes/时长/百分比只改显示；复制与导出恒原始值）'"
        @click="emit('update:sem', !sem); emit('pick')">
        <span class="dg-mi-check"><Check v-if="sem" :size="11" /></span>语义格式化
      </button>
      <button v-if="inlineFilterEnabled" type="button" class="dg-mi" :class="{ on: inlineFilter }" role="menuitemcheckbox" :aria-checked="inlineFilter"
        :aria-label="inlineFilter ? '列筛行：开' : '列筛行：关'"
        v-tip="'表头下方逐列快筛（支持 >100 / 10..50 / !=值 / =精确 / ~正则 / null；快捷键 /）'"
        @click="emit('update:inlineFilter', !inlineFilter); emit('pick')">
        <span class="dg-mi-check"><Check v-if="inlineFilter" :size="11" /></span>列筛行
      </button>
      <button v-if="inspectorEnabled" type="button" class="dg-mi" :class="{ on: inspector }" role="menuitemcheckbox" :aria-checked="inspector"
        :aria-label="inspector ? '值检视器：开' : '值检视器：关'"
        v-tip="'底部实时值检视面板（随选中单元格同步解码 JSON / 时间戳 / 数值；快捷键 I）'"
        @click="emit('update:inspector', !inspector); emit('pick')">
        <span class="dg-mi-check"><Check v-if="inspector" :size="11" /></span>值检视器
      </button>
    </div>
  </n-popover>
</template>

<script setup lang="ts">
import { nextTick, onBeforeUnmount, ref, watch } from 'vue';
import { NPopover } from 'naive-ui';
import { Check, RotateCcw, SlidersHorizontal, Table } from 'lucide-vue-next';

const props = withDefaults(defineProps<{
  variant?: 'full' | 'viewOnly';
  open: boolean;
  rowH?: string;
  rowHLabel?: string;
  setRowH?: (h: any) => void;
  widthsCount?: number;
  agg: boolean;
  transpose: boolean;
  sem: boolean;
  transposeEnabled?: boolean;
  transposeTip?: string;
  inlineFilter?: boolean;
  inlineFilterEnabled?: boolean;
  inspector?: boolean;
  inspectorEnabled?: boolean;
}>(), {
  variant: 'full',
  rowH: 'standard',
  rowHLabel: '标准',
  setRowH: undefined,
  widthsCount: 0,
  transposeEnabled: true,
  transposeTip: '转置视图（字段为行、数据为列）',
  inlineFilter: false,
  inlineFilterEnabled: false,
  inspector: false,
  inspectorEnabled: false,
});

const emit = defineEmits<{
  (e: 'open-change', v: boolean): void;
  (e: 'pick'): void;
  (e: 'reset-widths'): void;
  (e: 'update:agg', v: boolean): void;
  (e: 'update:transpose', v: boolean): void;
  (e: 'update:sem', v: boolean): void;
  (e: 'update:inlineFilter', v: boolean): void;
  (e: 'update:inspector', v: boolean): void;
}>();

const btnEl = ref<HTMLButtonElement | null>(null);

function onShow(v: boolean) {
  if (v !== props.open) emit('open-change', v);
}

function onEsc(e: KeyboardEvent) {
  if (e.key !== 'Escape') return;
  e.stopPropagation();
  emit('open-change', false);
  nextTick(() => btnEl.value?.focus());
}

watch(() => props.open, (v) => {
  if (v) document.addEventListener('keydown', onEsc, true);
  else document.removeEventListener('keydown', onEsc, true);
}, { immediate: true });

onBeforeUnmount(() => document.removeEventListener('keydown', onEsc, true));
</script>
