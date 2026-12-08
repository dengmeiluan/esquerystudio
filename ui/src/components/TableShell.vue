<!-- 统一表格公共壳（单源 .dg-*，彻底消除旧 rt-/qrt- 双前缀重复样式）：
  · TableShell（default）：统一表格工具行卡头（左簇槽 + 右簇槽 + 右键/菜单键上下文入口）
  · TableExpandRow：行内展开 JSON 详情行（单根 tr，避免 fragment）
  · TableBacktop：长列表悬浮回顶胶囊（DataGrid 与全局页内滚动共用） -->
<script lang="ts">
import { defineComponent, h, resolveDirective, withDirectives, type Directive, type PropType, type VNode } from 'vue';
import { ArrowUp, X } from 'lucide-vue-next';
import JsonTree from './JsonTree.vue';
import { isMenuKey, menuKeyAnchor } from '../utils/menuKey';

export const TableExpandRow = defineComponent({
  name: 'TableExpandRow',
  props: {
    open: { type: Boolean, default: false },
    colspan: { type: Number, required: true },
    label: { type: String, default: '' },
    labelTitle: { type: String as PropType<string | undefined>, default: undefined },
    data: { type: Object as PropType<Record<string, any> | null>, default: null },
  },
  emits: { close: () => true },
  setup(props, { emit }) {
    const tipDir = resolveDirective('tip') as Directive | undefined;
    const tip = (v: VNode, value: unknown): VNode => (tipDir ? withDirectives(v, [[tipDir, value]]) : v);
    return () => props.open
      ? h('tr', { class: 'dg-expand' }, [
          h('td', { colspan: props.colspan }, [
            h('div', { class: 'dg-expand-hd mono' }, [
              tip(h('span', {}, props.label), props.labelTitle),
              tip(h('button', {
                type: 'button',
                class: 'dg-expand-close',
                'aria-label': '收起此行详情',
                onClick: () => emit('close'),
              }, [h(X, { size: 11 })]), '收起此行详情（Esc 全部收起）'),
            ]),
            h(JsonTree, { data: props.data, tools: true, maxChildren: 200, maxStrLen: 4000 }),
          ]),
        ])
      : null;
  },
});

export const TableBacktop = defineComponent({
  name: 'TableBacktop',
  emits: { top: () => true },
  setup(_, { emit }) {
    return () => h('button', { type: 'button', onClick: () => emit('top') }, [h(ArrowUp, { size: 13 }), ' 回顶']);
  },
});
</script>

<script setup lang="ts">
const emit = defineEmits<{ (e: 'bar-contextmenu', ev: { clientX: number; clientY: number }): void }>();

function onBarKey(e: KeyboardEvent) {
  if (!isMenuKey(e)) return;
  e.preventDefault();
  const at = menuKeyAnchor(e);
  emit('bar-contextmenu', { clientX: at.x, clientY: at.y });
}

withDefaults(defineProps<{
  /** 筛选组合档透传（供 bar-left 作用域槽消费） */
  filterMode?: 'AND' | 'OR';
  /** 紧凑无边框形态（用于轻量内嵌表工具行） */
  bare?: boolean;
}>(), {
  filterMode: 'AND',
  bare: false,
});
</script>

<template>
  <div class="dg-bar" :class="{ 'dg-bar-bare': bare }" tabindex="0"
       @contextmenu.stop.prevent="emit('bar-contextmenu', $event)"
       @keydown.self="onBarKey">
    <div class="dg-bar-l">
      <slot name="bar-left" :filter-mode="filterMode" />
    </div>
    <div v-if="$slots['bar-right']" class="dg-bar-r">
      <slot name="bar-right" />
    </div>
  </div>
</template>

<!-- 单一全局 .dg-* 壳层与子组件样式（TableExpandRow / TableShell / TableBarViewMenu 共用） -->
<style>
/* 工具行卡头（单一出处） */
.dg-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--sp-2);
  padding: 5px var(--sp-2h);
  background: var(--bg1);
  border: 1px solid var(--line);
  border-bottom: 0;
  border-radius: var(--r-m) var(--r-m) 0 0;
  flex-wrap: nowrap;
  min-height: 36px;
}
.dg-bar:focus-visible {
  outline: none;
  box-shadow: inset 0 0 0 1px var(--ac-line);
}
.dg-bar.dg-bar-bare {
  padding: 0 0 var(--sp-1h);
  min-height: 28px;
  background: transparent;
  border: 0;
  border-radius: 0;
}
.dg-bar-l {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
  flex: 1 1 auto;
  min-width: 0;
  flex-wrap: nowrap;
}
.dg-bar-r {
  display: flex;
  gap: var(--sp-1);
  align-items: center;
  flex-wrap: nowrap;
  flex-shrink: 0;
  margin-left: auto;
}
.dg-bar-r > * {
  flex-shrink: 0;
}
.dg-bar-div {
  display: inline-block;
  width: 1px;
  height: 16px;
  background: var(--line);
  margin: 0 var(--sp-0);
}

/* 行内展开详情行 */
.dg-expand > td {
  background: var(--bg2);
  border-top: 1px solid var(--line);
  padding: var(--sp-2) var(--sp-2h);
  vertical-align: top;
}
.dg-expand-hd {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--sp-2);
  font-size: var(--fs-xs);
  color: var(--tx2);
  margin-bottom: var(--sp-1);
}
.dg-expand-close {
  border: 0;
  background: none;
  color: var(--tx2);
  cursor: pointer;
  padding: 0 var(--sp-0);
  transition: color var(--tr);
}
.dg-expand-close:hover {
  color: var(--err);
}

/* 聚合浮层菜单（导出 / 视图 统一浮层语言，经 NPopover raw 传送到 body 永不裁切） */
.dg-menu {
  display: flex;
  flex-direction: column;
  gap: 1px;
  background: var(--bg1);
  background-color: var(--bg1) !important;
  border: 1px solid var(--line-strong);
  border-radius: var(--r-m);
  box-shadow: var(--shadow-pop);
  padding: var(--sp-1);
  min-width: 224px;
  max-height: min(70dvh, 420px);
  overflow-y: auto;
  overscroll-behavior: contain;
  isolation: isolate;
}
.n-popover.dg-menu,
.n-popover-shared .dg-menu {
  background-color: var(--bg1) !important;
}
.dg-mi {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
  width: 100%;
  padding: var(--sp-1h) var(--sp-2h);
  border: 0;
  background: transparent;
  border-radius: var(--r-s);
  color: var(--tx1);
  font-size: var(--fs-xs);
  font-family: inherit;
  cursor: pointer;
  text-align: left;
  white-space: nowrap;
  transition: background-color var(--tr), color var(--tr);
}
@media (hover: hover) and (pointer: fine) {
  .dg-mi:hover:not(:disabled) {
    background: var(--bg2);
    color: var(--tx0);
  }
}
.dg-mi:disabled {
  color: var(--tx2);
  opacity: .5;
  cursor: not-allowed;
}
.dg-mi.on {
  color: var(--ac-hi);
  background: var(--ac-soft);
  font-weight: 500;
}
.dg-mi-check {
  width: 12px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  color: var(--ac-hi);
}
.dg-mi-f {
  font-family: var(--mono);
  font-size: var(--fs-2xs);
  color: var(--ac-hi);
  width: var(--sp-5);
  flex-shrink: 0;
}
.dg-m-t {
  padding: var(--sp-1) var(--sp-2h) var(--sp-0);
  font-size: var(--fs-2xs);
  font-weight: 600;
  color: var(--tx2);
  letter-spacing: .05em;
}
.dg-m-sep {
  height: 1px;
  background: var(--line);
  margin: var(--sp-1) var(--sp-1h);
}
.dg-tool-btn {
  display: inline-flex;
  align-items: center;
  gap: var(--sp-1);
  font-size: var(--fs-sm);
}
.dg-tool-btn.on {
  border-color: var(--ac-line);
  color: var(--ac-hi);
  background: var(--ac-soft);
}

/* 视图分段 + ALT 视图体 */
.dg-view-seg {
  flex-wrap: nowrap;
}
.dg-alt-body {
  border: 1px solid var(--line);
  border-radius: 0 0 var(--r-m) var(--r-m);
  margin-top: 0;
  padding: var(--sp-2);
  background: var(--bg1);
}
.dg-alt-body.is-cards {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(250px, 1fr));
  gap: var(--sp-2h);
  align-content: start;
}

/* 行详情侧拉体 */
.dg-rdw-meta {
  font-size: var(--fs-xs);
  color: var(--tx2);
  padding: var(--sp-1h) var(--sp-2);
  margin-bottom: var(--sp-2);
  background: var(--bg2);
  border-radius: var(--r-s);
}
.dg-rdw-row {
  display: flex;
  align-items: flex-start;
  gap: var(--sp-2);
  padding: 5px var(--sp-0);
  border-bottom: 1px dashed var(--line);
  font-size: var(--fs-xs);
}
.dg-rdw-k {
  flex-shrink: 0;
  min-width: 110px;
  max-width: 40%;
  color: var(--ac-hi);
  overflow-wrap: anywhere;
  font-family: var(--mono);
}
.dg-rdw-v {
  flex: 1;
  min-width: 0;
  overflow-wrap: anywhere;
  white-space: pre-wrap;
  font-family: var(--mono);
}

@media (prefers-reduced-motion: reduce) {
  .dg-expand-close, .dg-mi { transition: none; }
}
</style>
