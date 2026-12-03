#!/usr/bin/env node
/*
 * 表格内核统一门禁：全站「以表格形式展示的数据」只允许经唯一表格件渲染。
 *
 * 判定：
 *  - components/DataGrid.vue —— 唯一表格件（mode='doc' 文档网格 / 'matrix' 结果矩阵 /
 *    'mini' 语义小表；原 ResultTable / QueryResultTable / MiniTable 全部并入单件）
 *  其它任何 .vue 出现原始 <table> 标记即红——要么改走统一件（声明式列 + cell 槽 /
 *  行自治 #rows 槽），要么该数据域本身就该新建统一件并在此登记（登记须写清理由）。
 *
 * 为什么必须门禁：本仓库曾出现 McpPanel 审计流水表（9 列、可展开行）与
 * CloudMonitor 图例表各自手写 <table> + 私有表头样式，导致「同一产品里三种表格语言」。
 * 2026-12-01 裁决：RT/QRT 两套结果网格合并成 DataGrid.vue 单件（mode 分档）；
 * 同批把 MiniTable 语义小表也并入同一件（mode='mini'），全站只剩一套表格实现。
 *
 * 用法：node scripts/check-table-kernel.mjs
 */
import { readFileSync, readdirSync, statSync } from 'node:fs';
import { join, relative, resolve, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const uiSrc = join(root, 'ui', 'src');

/** 允许持有 <table> 的唯一实现体（表格统一件本体）。 */
const TABLE_KERNELS = new Set([
  'components/DataGrid.vue',
]);

/** 允许在统一件槽外手写 <td> 的片段件：它们本身不是独立表格，
 *  只渲染 <tfoot> 聚合行，由 RT/QRT 注入到统一件的表格骨架上（无壳/表头/空态可重复）。 */
const CELL_FRAGMENTS = new Set([
  'components/TableAggFoot.vue',
]);

/** .spec.ts / 测试挂具不算渲染面（它们直接造 DOM 断言，不服务用户）。 */
function walk(dir) {
  const out = [];
  for (const name of readdirSync(dir)) {
    const p = join(dir, name);
    const st = statSync(p);
    if (st.isDirectory()) {
      if (name === '__tests__' || name === 'node_modules') continue;
      out.push(...walk(p));
    } else if (name.endsWith('.vue')) out.push(p);
  }
  return out;
}

const violations = [];
const strayCells = [];
for (const file of walk(uiSrc)) {
  const rel = relative(uiSrc, file).replace(/\\/g, '/');
  if (TABLE_KERNELS.has(rel) || CELL_FRAGMENTS.has(rel)) continue;
  const source = readFileSync(file, 'utf8');
  /* 模板区（<script> 之前的 <template> 段）；注释里的示例代码不算渲染面 */
  const tplMatch = source.match(/<template>[\s\S]*?<\/template>/);
  if (!tplMatch) continue;
  const tpl = tplMatch[0].replace(/<!--[\s\S]*?-->/g, '');
  if (/<table[\s>]/.test(tpl)) violations.push(rel);
  /* 单元格归属：宿主只有 MiniTable 的 #rows 行自治槽里才允许手写 <td>；
     槽外的裸 <td> 说明它绕过了统一件（壳/表头/空态/列宽都会各自再长一份）。
     开标签按「最近一个 <DataGrid … >」计深，闭标签统一出栈——这样宿主自绘的
     <tr>/<td … class="…"> 与槽内嵌的统一件都能正确归属。 */
  const depth = [];
  const tagRe = /<(\/?)DataGrid\b|(<td[\s>])/g;
  let tm;
  while ((tm = tagRe.exec(tpl))) {
    if (tm[1]) { depth.pop(); continue; }
    if (tm[2]) {
      if (!depth.length) strayCells.push(rel);
      continue;
    }
    /* MiniTable 开标签：找到该标签自身的 '>'（跨行属性安全） */
    const gt = tpl.indexOf('>', tm.index);
    if (gt > -1) depth.push(gt);
  }
}

if (strayCells.length) {
  console.error('[table-kernel] FAIL — 以下文件在 DataGrid #rows 槽之外手写 <td>（绕过统一件）：');
  for (const v of [...new Set(strayCells)]) console.error('  - ui/src/' + v);
  console.error('  以表格形式展示的数据必须整表改用统一件；行级特殊交互走统一件的 #rows 行自治槽。');
  process.exit(1);
}

if (violations.length) {
  console.error('[table-kernel] FAIL — 以下文件出现原始 <table>，必须改走统一件：');
  for (const v of violations) console.error('  - ui/src/' + v);
  console.error('  统一件：DataGrid（doc 文档网格 / matrix 结果矩阵 / mini 语义小表，同一实现分档）。');
  console.error('  确需新增表格域实现体，请在 scripts/check-table-kernel.mjs 的 TABLE_KERNELS 登记并写明理由。');
  process.exit(1);
}

console.log(`[table-kernel] OK — 全站 ${TABLE_KERNELS.size} 个表格统一件之外无原始 <table>，` +
  '且骨架/表头/空态/检索/排序/分页/列宽只由统一件渲染（宿主仅经 #rows 行自治槽给行内容）；' +
  'DataGrid 一个实现承载三档：doc 文档网格 / matrix 结果矩阵 / mini 语义小表——工具行/筛选/导出/视图档/空态/分页同一套壳与样式单源。');
