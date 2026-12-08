#!/usr/bin/env node
/*
 * 表格与核心组件绝对统一架构门禁：
 *  1. 全站仅 components/DataGrid.vue 允许渲染 <table>，且其它组件不得在 #rows 槽外手写 <td>；
 *  2. DataGrid.vue 内部必须为真正单引擎单样式体系（.dg-*）：
 *     - 严禁回流独立 miniMode 第二套表格模板或 cx() 双前缀运行时映射；
 *     - 严禁回流 .qrt- / .rt- / .mt- 多套镜像重复样式；
 *  3. 严禁出现手写 div 伪表格（cm-insight-table / df-cmp-row / mcp-perm-head / mcp-perm-row）；
 *  4. 严禁复活已合并退役的重复组件（LiveChartCard / TableQSearch / TableRefreshBtn / TableFilteredHint）。
 *
 * 用法：node scripts/check-table-kernel.mjs
 */
import { existsSync, readFileSync, readdirSync, statSync } from 'node:fs';
import { join, relative, resolve, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const uiSrc = join(root, 'ui', 'src');

const TABLE_KERNELS = new Set([
  'components/DataGrid.vue',
]);

const CELL_FRAGMENTS = new Set([
  'components/TableAggFoot.vue',
]);

/** 已合并退役的重复职责组件（禁止复活） */
const RETIRED_DUPLICATES = [
  'components/LiveChartCard.vue',
  'components/TableQSearch.vue',
  'components/TableRefreshBtn.vue',
  'components/TableFilteredHint.vue',
  'components/ResultTable.vue',
  'components/QueryResultTable.vue',
  'components/MiniTable.vue',
];

/** 禁止回流的 div 伪表格类名 */
const BANNED_DIV_TABLES = [
  /\bcm-insight-table\b/,
  /\bcm-insight-row\b/,
  /\bdf-cmp-row\b/,
  /\bmcp-perm-head\b/,
  /\bmcp-perm-row\b/,
];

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

const fails = [];

/* 1) 禁止复活已合并退役的重复组件 */
for (const rel of RETIRED_DUPLICATES) {
  if (existsSync(join(uiSrc, rel))) {
    fails.push(`退役重复组件复活：ui/src/${rel}`);
  }
}

/* 2) DataGrid.vue 单引擎深度审计（杜绝假统一与多前缀镜像 CSS） */
const dgPath = join(uiSrc, 'components/DataGrid.vue');
const dgSrc = readFileSync(dgPath, 'utf8');
if (/\bfunction\s+cx\s*\(/.test(dgSrc) || /\bcx\s*\(['"]/.test(dgSrc)) {
  fails.push('DataGrid.vue 严禁使用 cx() 运行时类名前缀映射（必须单一 .dg-* 命名）');
}
if (/v-if=["']miniMode["']/.test(dgSrc) || /\bclass=["'][^"']*\bmt-bar\b/.test(dgSrc)) {
  fails.push('DataGrid.vue 严禁在模板内以 v-if="miniMode" 分叉独立小表引擎');
}
if (/\.qrt-tbl\b|\.rt-tbl\b|\.mt-qsearch\b/.test(dgSrc)) {
  fails.push('DataGrid.vue 严禁回流 .qrt-tbl / .rt-tbl / .mt-qsearch 多前缀重复样式');
}
if (/void\s+s\s*;/.test(dgSrc)) {
  fails.push('DataGrid.vue 禁止空实现分页大小回调（void s;）');
}

/* 3) 全站 .vue 扫描：零外部 <table>、零槽外 <td>、零 div 伪表格 */
for (const file of walk(uiSrc)) {
  const rel = relative(uiSrc, file).replace(/\\/g, '/');
  const source = readFileSync(file, 'utf8');
  const scriptIdx = source.indexOf('<script');
  const tplRaw = scriptIdx >= 0 ? source.slice(0, scriptIdx) : source;
  const tpl = tplRaw.replace(/<!--[\s\S]*?-->/g, '');

  for (const re of BANNED_DIV_TABLES) {
    if (re.test(tpl)) fails.push(`禁止手写 div 伪表格（${re.source}）：ui/src/${rel}`);
  }

  if (TABLE_KERNELS.has(rel) || CELL_FRAGMENTS.has(rel)) continue;
  if (/<table[\s>]/.test(tpl)) fails.push(`出现原始 <table>，必须改走 DataGrid 统一件：ui/src/${rel}`);

  const depth = [];
  const tagRe = /<(\/?)DataGrid\b|(<td[\s>])/g;
  let tm;
  while ((tm = tagRe.exec(tpl))) {
    if (tm[1]) { depth.pop(); continue; }
    if (tm[2]) {
      if (!depth.length) fails.push(`在 DataGrid #rows 槽之外手写 <td>：ui/src/${rel}`);
      continue;
    }
    const gt = tpl.indexOf('>', tm.index);
    if (gt > -1) depth.push(gt);
  }
}

if (fails.length) {
  console.error('[table-kernel] FAIL — 统一组件架构门禁未通过：');
  for (const f of [...new Set(fails)]) console.error('  - ' + f);
  process.exit(1);
}

console.log('[table-kernel] OK — 全站唯一单引擎 DataGrid（.dg-* 单源，零 miniMode 分叉/cx() 映射/多前缀 CSS/div 伪表格），已合并组件无复活。');
