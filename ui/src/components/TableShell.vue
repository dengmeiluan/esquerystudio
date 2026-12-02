<!-- W-D：RT/QRT 模板层公共壳（渐进第一刀：只收「模板结构+样式」，composables 接线仍留各自内核）。
 三件套同文件：
 · TableShell（default）——工具行卡壳：容器与右簇 div 的结构层合并（RT .rt-bar/.rt-bar-r 与
 QRT .qrt-bar/.qrt-bar-r 同构逐行），内容由内核经 bar-left/bar-right 槽注入。
 钮组不进壳： toolbarParityGuard 锚两内核源码字面量（行高·/ColPicker/RotateCcw/
 FileDown/cycleRowH），且两内核工具簇宿主能力各异（RT pending/快照/反选 vs QRT 四格式
 导出钮组）——该段微差不抽，宁少勿烂。
 · TableExpandRow —— 行内展开详情行（W7 起 RT/QRT 逐字节同构：tr.rt-expand + 头行 + JsonTree）。
 · TableBacktop —— 长列表回顶钮（双表同款）；class 由调用方透传，DOM 逐字节不变。
 未合并段（，两内核行为有微差，宁少勿烂）：tfoot 聚合行（RT 多勾选/操作列空位 cell）、
 空态/骨架四态链（RT 在 rt-wrap 内 5 条 h26 vs QRT 根级 v-if 链 3 条 h30）、列头双层
 （RT rt-th-in flex 包裹+lucide 排序图标 vs QRT 平铺+文本箭头）、截断提示行（文案差异 +
 autoRenderMore446/rtRenderMore525 锚源码字面量）。 -->
<script lang="ts">
import { defineComponent, h, resolveDirective, withDirectives, type Directive, type PropType, type VNode } from 'vue';
import { ArrowUp, X } from 'lucide-vue-next';
import JsonTree from './JsonTree.vue';
import { isMenuKey, menuKeyAnchor } from '../utils/menuKey';

/* 行内展开详情行——W7 双内核同构段合并。open=false 渲染 null（与原 v-if tr 同为占位，
 单根不产生 fragment，规避 T39 叠挂卸载断裂）。 */
export const TableExpandRow = defineComponent({
  name: 'TableExpandRow',
  props: {
    open: { type: Boolean, default: false },
    colspan: { type: Number, required: true },
    label: { type: String, default: '' },
    /* RT 传 _id 作 tip；QRT 不传 → 值缺席（与两内核现状一致） */
    labelTitle: { type: String as PropType<string | undefined>, default: undefined },
    data: { type: Object as PropType<Record<string, any> | null>, default: null },
  },
  emits: { close: () => true },
  setup(props, { emit }) {
    /* 渲染函数挂全局 v-tip（模板指令等价）；app 未注册该指令时（部分单测挂具）退化为无 tip，
     与原生 title 缺席同形，不参与 DOM */
    const tipDir = resolveDirective('tip') as Directive | undefined;
    const tip = (v: VNode, value: unknown): VNode => (tipDir ? withDirectives(v, [[tipDir, value]]) : v);
    return () => props.open
      ? h('tr', { class: 'rt-expand' }, [
          h('td', { colspan: props.colspan }, [
            h('div', { class: 'rt-expand-hd mono' }, [
              tip(h('span', {}, props.label), props.labelTitle),
              tip(h('button', {
                class: 'rt-expand-close',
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

/* 长列表回顶钮—— RT/QRT 同款；class/aria-label 由调用方透传（attr fallthrough 落到根
 button），title 已迁 v-tip 指令（同样作用于根 button）—— a11y 守卫锚两内核源码
 aria-label="回到顶部" 字面量，串必须留在内核文件；样式仍留各自内核 scoped
 （子组件根继承父 scopeId，零样式迁移）。 */
export const TableBacktop = defineComponent({
  name: 'TableBacktop',
  emits: { top: () => true },
  setup(_, { emit }) {
    return () => h('button', { onClick: () => emit('top') }, [h(ArrowUp, { size: 13 }), ' 回顶']);
  },
});
</script>

<script setup lang="ts">
/* 工具行卡壳容器：RT/QRT 同一卡头语言（上圆角+无底边框+左计数/右工具簇）。
 类名以 props 注入（'rt-bar'/'rt-bar-r'、'qrt-bar'/'qrt-bar-r'）——守卫在内核源码
 indexOf 这些类名串定位钮序，串必须留在内核文件；子组件根元素继承父 scopeId，
 内核 scoped 的 .rt-bar/.qrt-bar 规则照常命中，样式零迁移。 */
/* 工具行菜单只消费坐标：鼠标右键与菜单键（Shift+F10）共用同一事件与菜单内容 */
const emit = defineEmits<{ (e: 'bar-contextmenu', ev: { clientX: number; clientY: number }): void }>();
function onBarKey(e: KeyboardEvent) {
  if (!isMenuKey(e)) return;
  e.preventDefault();
  const at = menuKeyAnchor(e);
  emit('bar-contextmenu', { clientX: at.x, clientY: at.y });
}

defineProps<{
  /* 卡头容器类（内核各自前缀：rt-bar / qrt-bar） */
  barClass: string;
  /* 右侧工具簇容器类（rt-bar-r / qrt-bar-r） */
  barRClass: string;
  /* 筛选组合档透传（缺省 'AND' 向后兼容——双内核提示行/弹层槽
 注入位已有档位钮，壳不自渲染，经 bar-left 作用域槽下发；既有非作用域槽用法对槽参
 零感知零影响，未接线消费方下批可经槽参或直连 useFilterMode 消费） */
  filterMode?: 'AND' | 'OR';
}>();
</script>

<template>
  <div :class="barClass" tabindex="0" @contextmenu.stop.prevent="emit('bar-contextmenu', $event)" @keydown.self="onBarKey">
    <!-- 1163 工具行右键：事件只转发坐标，菜单内容归内核（两表动作集不同）；stop 避免冒泡到页面级手势。
         根注释必须在 div 内：根级注释=fragment 根，叠加卸载断裂（T39 同款坑）。 -->
    <slot name="bar-left" :filter-mode="filterMode ?? 'AND'" />
    <div :class="barRClass">
      <slot name="bar-right" />
    </div>
  </div>
</template>

<!-- 展开行样式为何不 scoped：TableExpandRow 是渲染函数组件（named export），其 vnode 无
 本 SFC 模板 scopeId，scoped 规则打不中；类名 rt-expand 系仅 RT/QRT 两内核使用
 （合并前两处 scoped 定义逐字相同），全局单一出处=纯去重无泄漏面。 -->
<!-- 工具行右簇样式为何也不 scoped：.rt-bar-r/.qrt-bar-r div 是本壳模板内部元素（非槽内容），
 只带本壳 scopeId——且本壳 style 全部非 scoped，模板元素连 scopeId 都不分派（
 工蚁1 诊断锁实锤：.rt-bar-r 元素 data-v 属性为空）。内核 scoped 的右簇规则自 527 合并
 起从未命中（死规则，迁出），生效面只能住本壳全局 style：类名由 props 注入
 （'rt-bar-r'/'qrt-bar-r'），双内核类名锚定单源。 -->
<style>
/* ═══ ：行内展开详情行（RT/QRT 双份同构样式合并单一出处）═══ */
.rt-expand > td { background: var(--bg2); border-top: 1px solid var(--line); padding: var(--sp-2) var(--sp-2h); vertical-align: top; }
.rt-expand-hd { display: flex; align-items: center; justify-content: space-between; gap: var(--sp-2); font-size: var(--fs-xs); color: var(--tx2); margin-bottom: var(--sp-1); }
.rt-expand-close { border: 0; background: none; color: var(--tx2); cursor: pointer; padding: 0 var(--sp-0); }
.rt-expand-close:hover { color: var(--err); }

/* ═══ 工蚁1：工具行右簇纪律（壳级新家，RT/QRT 单源）═══
 根因：勾选态「反选」钮使右簇变宽，工具行收缩压力全落在左簇文本 item → 文本折行
 撑成两行、右簇溢出悬挂；且 527 合并后内核 scoped 右簇规则因 scopeId 不传播而失效，
 右簇实际裸 inline 排列（无 flex/gap/垂直居中）。纪律：
 · 右簇复活 flex 并禁 wrap（单行）+ flex-shrink:0（整簇不参与收缩分配——工具钮恒完整）；
 · 右簇子项全部 shrink:0（按钮/分隔条/ColPicker 不被压缩折行，.btn 自带 white-space:nowrap
 承接文本不折），26px 控制线零触；
 · 左簇收缩缓冲在两内核（.rt-info/.qrt-coln ellipsis——见各内核 554 注释）。
 ⚠本块须保持非 scoped：壳模板元素无 scopeId，scoped 编译出的 [data-v-x] 打不中。 */
.rt-bar-r, .qrt-bar-r { display: flex; gap: var(--sp-1); align-items: center; flex-wrap: nowrap; flex-shrink: 0; }
.rt-bar-r > *, .qrt-bar-r > * { flex-shrink: 0; }
/* 1164：工具行换行档（内核把 .rt-bar 放开 wrap）后，右簇成为第二行唯一的 flex item，
 父级 space-between 会把它摆在最左（实测 1148 下右缘还差 590px）。margin-left:auto
 把它压回右缘。必须住本壳全局 style：.rt-bar-r 是壳模板元素，内核 scoped 打不中
 （1164 实测：规则写在 ResultTable scoped 里 100% 不生效，右簇纹丝不动）。
 1174：阈值跟内核换行档（1250）对齐——两处各写各的会在 1181~1250 出现
 「内核已换行、右簇却没贴右」的半截态（右簇被顶到第二行最左）。 */
@media (max-width: 1250px) {
  .rt-bar-r { flex-wrap: wrap; margin-left: auto; }
}
/* 1188：margin-left:auto 改为**恒开**——换行可能由容器查询触发（工具行比窗口窄的场景，
   视口断点不触发），此时右簇是第二行唯一 flex item，没有 auto 就会被甩到最左
   （实测 1280 视口该入口 rightBeyond=-714，右簇贴左缘）。单行时 auto 与 space-between
   等价，宽档零变化。 */
.rt-bar > .rt-bar-r, .qrt-bar > .qrt-bar-r { margin-left: auto; }

/* ═══ 双内核同构样式单源（RT/QRT 前缀成对合并）═══
 每一条都曾在两个内核的 scoped 块里逐字重复（前缀不同、声明完全相同）。
 内核 scoped 无法互相命中壳/对侧元素，因此凡「两内核同一语义」的规则收在此处：
 选择器成对书写，前缀差异即唯一差异，改一处两端同时生效。
 仍留在内核 scoped 的是被 spec 逐字钉住源码的规则（漏斗静息/工具钮/回顶/截断行/
 视图分段/列宽柄/高亮标记等），以及只属于单侧数据模型的规则。 */

/* 视图分段 + ALT 视图体（RT viewSeg ↔ QRT viewSeg） */
.rt-view-seg, .qrt-view-seg { flex-wrap: nowrap; }
.rt-alt-body, .qrt-alt-body { border-top: 1px solid var(--line); margin-top: var(--sp-2); padding-top: var(--sp-1h); }
.rt-alt-body.is-cards, .qrt-alt-body.is-cards { display: grid; grid-template-columns: repeat(auto-fill, minmax(240px, 1fr)); gap: var(--sp-2h); align-content: start; }

/* 空值占位 + 搜索命中 + 数值列右对齐（同一单元格语义） */
.rt-null, .qrt-null { color: var(--tx2); opacity: .55; user-select: none; }
.rt-cell.rt-hit, .qrt-cell.qrt-hit { background: var(--warn-soft); }
.rt-cell.num-col, .qrt-cell.num-col { text-align: right; font-variant-numeric: tabular-nums; }
.rt-cell.expanded, .qrt-cell.expanded { white-space: normal; word-break: break-all; max-width: 520px; }

/* 高亮片段（hlSegment 净化后的 em/mark，与 rt-mark/MarkText 同视觉） */
.rt-hl em, .rt-hl mark, .qrt-hl em, .qrt-hl mark { font-style: normal; background: var(--warn); color: var(--tx-on-strong); border-radius: 2px; padding: 0 1px; }

/* 行详情侧拉体（rowDrawer opt-in，两侧同一版面） */
.rt-rdw-meta, .qrt-rdw-meta { font-size: var(--fs-xs); color: var(--tx2); padding: var(--sp-1h) var(--sp-2); margin-bottom: var(--sp-2); background: var(--bg2); border-radius: var(--r-s); }
.rt-rdw-row, .qrt-rdw-row { display: flex; align-items: flex-start; gap: var(--sp-2); padding: 5px var(--sp-0); border-bottom: 1px dashed var(--line); font-size: var(--fs-xs); }
.rt-rdw-k, .qrt-rdw-k { flex-shrink: 0; min-width: 110px; max-width: 40%; color: var(--ac-hi); overflow-wrap: anywhere; font-family: var(--mono); }
.rt-rdw-v, .qrt-rdw-v { flex: 1; min-width: 0; overflow-wrap: anywhere; white-space: pre-wrap; font-family: var(--mono); }

/* 列拖拽：源列弱化 */
.rt-th-name.rt-drag-src, .qrt-th-name.qrt-drag-src { opacity: .4; }

/* 转置视图：字段/键首列 sticky + 值列折行 */
.rt-transposed .rt-t-field, .rt-transposed .rt-t-key,
.qrt-transposed .qrt-t-field, .qrt-transposed .qrt-t-key { position: sticky; left: 0; z-index: 1; background: var(--bg2); box-shadow: inset -1px 0 0 var(--line); text-align: left; }
.rt-transposed .rt-t-field, .qrt-transposed .qrt-t-field { min-width: 140px; }
.rt-transposed .rt-t-key, .qrt-transposed .qrt-t-key { min-width: 120px; max-width: 220px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.rt-transposed .rt-t-val, .qrt-transposed .qrt-t-val { white-space: pre-wrap; word-break: break-word; max-width: 320px; vertical-align: top; }
/* 转置行数档 NSelect 密度（naive tiny 自带 22px 高，此处只收宽度与字号） */
.rt-t-n, .qrt-t-n { width: auto; font-size: var(--fs-xs); }

/* 冻结列：sticky 定位模式/层级/边缘分割（left 值仍由 frozenStyle 内联，两表基数不同） */
.rt-tbl th.rt-col-frozen, .rt-tbl td.rt-col-frozen,
.qrt-tbl th.qrt-col-frozen, .qrt-tbl td.qrt-col-frozen { position: sticky; z-index: 3; box-shadow: inset -1px 0 0 var(--line-strong); }
.rt-tbl td.rt-col-frozen, .qrt-tbl td.qrt-col-frozen { background: var(--bg1); }
.rt-tbl tbody tr:hover td.rt-col-frozen, .qrt-tbl tbody tr:hover td.qrt-col-frozen { background: var(--bg2); }

/* 视图/导出聚合菜单：条目与分组语言（两表同一套 menu/mi/m-t/m-sep）——
 基础形制跟状态档一起住这里；内核 scoped 不再各自持有（此前两处逐字重复）。 */
.menu-wrap { position: relative; }
.rt-menu, .qrt-menu { position: absolute; top: calc(100% + var(--sp-1)); right: 0; z-index: 60; background: var(--bg1); border: 1px solid var(--line-strong); border-radius: var(--r-m); box-shadow: 0 8px 24px rgba(0, 0, 0, .5); padding: var(--sp-1h); min-width: 230px; max-height: min(70dvh, 420px); overflow-y: auto; overscroll-behavior: contain; }
.rt-mi, .qrt-mi { display: flex; align-items: center; gap: var(--sp-2); width: 100%; padding: var(--sp-1h) var(--sp-2h); border: 0; background: transparent; border-radius: var(--r-s); color: var(--tx1); font-size: var(--fs-xs); cursor: pointer; text-align: left; white-space: nowrap; }
.rt-mi:hover:not(:disabled), .qrt-mi:hover:not(:disabled) { background: var(--bg2); color: var(--tx0); }
.rt-mi:disabled, .qrt-mi:disabled { color: var(--tx2); opacity: .55; cursor: default; }
.rt-mi.on, .qrt-mi.on { color: var(--ac-hi); }
.rt-m-t, .qrt-m-t { padding: var(--sp-1) var(--sp-2h) 0; font-size: var(--fs-2xs); color: var(--tx2); letter-spacing: .05em; }
.rt-m-sep, .qrt-m-sep { height: 1px; background: var(--line); margin: var(--sp-1) var(--sp-2); }

/* 表格行底实色（挡 zebra 透明罩在 0.5px 行高差下显出的假边） */
.rt-tbl tbody tr, .qrt-tbl tbody tr { background: var(--bg1); }
</style>
