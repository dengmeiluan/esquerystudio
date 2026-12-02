<!-- 表格「视图 ⋯」菜单统一件（ResultTable / QueryResultTable 共用一份）。
 双内核同一段菜单此前各自持有一份模板（行高三档 + 重置列宽 + 聚合行/转置/语义格式化），
 任何一次文案/aria/顺序修正都要改两处，改漏一处就是「换个页面手感不一样」。
 本件只承载菜单壳与项，状态与动作全部由宿主注入（AGAIN 通过 v-model 三枚开关：
 agg / transpose / sem，行高与列宽动作走 props 回调），因此不持有第二份业务状态。

 variant='full'     —— 工具行内「视图 ⋯」（行高·三档 / 重置全部列宽 / 表格视图三段），
                       RT 与 QRT 主工具行同款；
 variant='viewOnly' —— 无工具行通道的悬浮菜单（仅「表格视图」三段开关），QRT fsView 同款。

 pfx 决定菜单类名前缀（rt- / qrt-），确保两内核 DOM 与既有样式、守卫字面量逐字节不变。
 行动作统一经 emit 交给宿主关闭自己的菜单（QRT 悬浮分支用 'pick' 换 false 语义）。 -->
<template>
  <span class="menu-wrap" :class="{ 'qrt-fs-view': variant === 'viewOnly' }">
    <!-- 触发钮：full=工具行聚合钮；viewOnly=无工具行通道的悬浮图标钮 -->
    <button v-if="variant === 'full'" aria-label="视图设置" class="btn sm ghost" :class="[pfx + '-tool-btn', { on: open }]"
      aria-haspopup="menu" :aria-expanded="open" v-tip="'视图：行高、列宽'"
      @click.stop="emit('open-change', !open)">
      <SlidersHorizontal :size="13" /><span :class="pfx + '-tool-t'">视图 ⋯</span>
    </button>
    <button v-else class="btn sm ghost" :class="[pfx + '-fs-btn', { on: open, open }]"
      aria-label="视图设置" aria-haspopup="menu" :aria-expanded="open"
      v-tip="'表格视图：聚合行 / 转置 / 语义格式化'"
      @click.stop="emit('open-change', !open)">
      <Table :size="13" />
    </button>
    <div v-if="open" :class="pfx + '-menu'" role="menu" aria-label="视图设置" @click.stop
      :style="variant === 'full' && maxHeight ? { maxHeight: maxHeight + 'px' } : undefined">
      <template v-if="variant === 'full'">
        <div :class="pfx + '-m-t'">行高（当前：{{ rowHLabel }}）</div>
        <button :class="[pfx + '-mi', { on: rowH === 'compact' }]" role="menuitemradio" :aria-checked="rowH === 'compact'"
          @click="setRowH('compact'); emit('pick')">紧凑</button>
        <button :class="[pfx + '-mi', { on: rowH === 'standard' }]" role="menuitemradio" :aria-checked="rowH === 'standard'"
          @click="setRowH('standard'); emit('pick')">标准</button>
        <button :class="[pfx + '-mi', { on: rowH === 'cozy' }]" role="menuitemradio" :aria-checked="rowH === 'cozy'"
          @click="setRowH('cozy'); emit('pick')">宽松</button>
        <div :class="pfx + '-m-sep'" role="separator"></div>
        <button :aria-label="'重置全部列宽'" :class="pfx + '-mi'" role="menuitem" v-tip="'重置全部列宽（拖拽过的列回原始宽）'"
          :disabled="!widthsCount" @click="emit('reset-widths'); emit('pick')">
          ⤺ 重置全部列宽
        </button>
        <!-- 1143：表格级视图开关归位——聚合行/转置/语义格式化作用于整张表，
             不属于「某一列」的列头菜单；与行高/列宽同属「视图」心智一处可达。 -->
        <!-- 内核独有项（如 RT 的「快照 PNG」）经宿主插槽注入——共享件不复制业务动作，
 仅补同款分隔线包裹（无槽时零 DOM 增量） -->
        <template v-if="$slots.extra">
          <div :class="pfx + '-m-sep'" role="separator"></div>
          <slot name="extra" />
          <div :class="pfx + '-m-sep'" role="separator"></div>
        </template>
      </template>
      <div :class="pfx + '-m-t'">表格视图</div>
      <button :class="pfx + '-mi'" role="menuitemcheckbox" :aria-checked="agg"
        :aria-label="agg ? '聚合行：开' : '聚合行：关'"
        v-tip="'底部聚合行（数值列 Σ/avg；勾选行时只算所见集）'"
        @click="emit('update:agg', !agg); emit('pick')">
        {{ agg ? '✓ ' : '' }}聚合行
      </button>
      <button v-if="transposeEnabled" :class="pfx + '-mi'" role="menuitemcheckbox" :aria-checked="transpose"
        :aria-label="transpose ? '转置视图：开' : '转置视图：关'"
        v-tip="transposeTip"
        @click="emit('update:transpose', !transpose); emit('pick')">
        {{ transpose ? '✓ ' : '' }}转置视图
      </button>
      <button :class="pfx + '-mi'" role="menuitemcheckbox" :aria-checked="sem"
        :aria-label="sem ? '语义格式化：开' : '语义格式化：关'"
        v-tip="'语义格式化（bytes/时长/百分比只改显示；复制与导出恒原始值）'"
        @click="emit('update:sem', !sem); emit('pick')">
        {{ sem ? '✓ ' : '' }}语义格式化
      </button>
    </div>
  </span>
</template>

<script setup lang="ts">
import { SlidersHorizontal, Table } from 'lucide-vue-next';

withDefaults(defineProps<{
  /** 菜单形态：full=工具行（行高/列宽/表格视图）；viewOnly=仅表格视图（悬浮通道） */
  variant?: 'full' | 'viewOnly';
  /** 菜单类名前缀（rt / qrt）——保住两内核 DOM 与既有样式字面量 */
  pfx?: string;
  /** 触发器开合（宿主持有，点外/Esc 关闭同样归宿主） */
  open: boolean;
  /** 行高当前档与设置动作（full 档） */
  rowH?: string;
  rowHLabel?: string;
  setRowH?: (h: any) => void;
  /** 已拖拽列数（=0 时禁用「重置全部列宽」） */
  widthsCount?: number;
  /** 菜单最大高度（RT 按触发器到视口底算；QRT 不传=不限） */
  maxHeight?: number;
  /** 表格视图三段开关值 */
  agg: boolean;
  transpose: boolean;
  sem: boolean;
  /** 转置项可见性（hits 型 rows 无转置语义）与提示文案差异 */
  transposeEnabled?: boolean;
  transposeTip?: string;
}>(), {
  variant: 'full',
  pfx: 'rt',
  rowH: 'standard',
  rowHLabel: '标准',
  setRowH: undefined,
  widthsCount: 0,
  maxHeight: undefined,
  transposeEnabled: true,
  transposeTip: '转置视图（字段为行、文档为列）',
});

const emit = defineEmits<{
  (e: 'open-change', v: boolean): void;
  /** 任一项动作后请求宿主关闭菜单（RT=closeMenus()，QRT 悬浮=false） */
  (e: 'pick'): void;
  (e: 'reset-widths'): void;
  (e: 'update:agg', v: boolean): void;
  (e: 'update:transpose', v: boolean): void;
  (e: 'update:sem', v: boolean): void;
}>();
</script>
