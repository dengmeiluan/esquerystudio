/* 测试挂具：矩阵档（rows 型）结果网格。
   合并裁决：DataGrid.vue 是唯一实现体（mode='doc' | 'matrix'），默认已是 matrix；
   本壳只把类型收敛成可传任意 props 的组件形态，方便老 spec 的 h(comp, props) 写法。 */
import DataGrid from '../components/DataGrid.vue';

export default DataGrid as unknown as new () => { $props: Record<string, any> };
