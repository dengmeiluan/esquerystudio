/* 测试挂具：RT（doc 档）语义的结果网格。
   合并裁决：ResultTable/QueryResultTable 已合并为唯一实现体 components/DataGrid.vue
   （mode='doc' | 'matrix'）。生产宿主一律显式传 mode；老 RT 行为锁按旧契约「默认 doc 档」
   挂载——这里只把默认值钉成 'doc'，不复制任何实现，props/事件/插槽全部透传给真身。 */
import DataGrid from '../components/DataGrid.vue';

export default {
  ...(DataGrid as any),
  props: { ...(DataGrid as any).props, mode: { type: String, default: 'doc' } },
} as typeof DataGrid;
