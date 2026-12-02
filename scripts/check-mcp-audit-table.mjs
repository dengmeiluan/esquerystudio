#!/usr/bin/env node
/*
 * MCP 审计表统一件接线门禁（实报缺陷回归）：
 * 用户实报「调用审计表行高虚高、requestId 被压成逐字换行 8 行、列宽失控」。
 * 根因：宿主走语义小表行自治槽时，列宽只写在 <th> 上，自动布局把宽列压塌。
 * 修法：统一表格件（DataGrid mode=mini）增加 fixed（colgroup 列宽对整表生效）+ clamp（单行省略）+ pageSize（长清单分页）。
 * 本门禁钉住「修复真的接上了」——McpPanel 必须：fixed、声明式列宽、clamp、pageSize，
 * 且行自治槽必须消费槽给的分页切片（rows 形参），否则分页对大表无效。
 *
 * 用法：node scripts/check-mcp-audit-table.mjs
 */
import { readFileSync } from 'node:fs';
import { join, resolve, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const mcp = readFileSync(join(root, 'ui', 'src', 'components', 'McpPanel.vue'), 'utf8');

const fails = [];
function need(cond, msg) { if (!cond) fails.push(msg); }

/* 1) 审计表（DataGrid mode=mini）开 fixed 并声明 pageSize */
need(/<DataGrid[^>]*table-class="'mcp-audit-table'"[^>]*fixed/.test(mcp.replace(/\s+/g, ' ')) ||
  /:table-class="'mcp-audit-table'"[^>]*fixed/.test(mcp), '审计表统一件未开 fixed（列宽对整表生效）');
need(/:page-size="\d+"/.test(mcp), '审计表未声明 pageSize（长清单无分页）');

/* 2) AUDIT_COLS 每列有 width，关键长列（method/ua/requestId）clamp */
const colsBlock = mcp.slice(mcp.indexOf('const AUDIT_COLS'), mcp.indexOf('];', mcp.indexOf('const AUDIT_COLS')));
const colEntries = [...colsBlock.matchAll(/\{\s*key:\s*'([^']+)'[^}]*\}/g)].map(m => m[0]);
need(colEntries.length >= 9, 'AUDIT_COLS 列数异常（应 ≥9）');
for (const e of colEntries) need(/width:\s*'/.test(e), '列缺 width：' + e.replace(/\s+/g, ' ').slice(0, 60));
for (const k of ['method', 'ua', 'requestId']) {
  const e = colEntries.find(c => c.includes("key: '" + k + "'"));
  need(e && /clamp:\s*true/.test(e), `长列 ${k} 未声明 clamp（会逐字换行撑高行高）`);
}

/* 3) 行自治槽消费分页切片（否则分页器在场但行永远全量） */
need(/#rows="\{[^}]*rows:\s*pageRows/.test(mcp), '#rows 槽未消费分页切片 pageRows（分页对大表无效）');

if (fails.length) {
  console.error('[mcp-audit-table] FAIL — 审计表统一件接线缺陷：');
  for (const f of fails) console.error('  - ' + f);
  process.exit(1);
}
console.log('[mcp-audit-table] OK — 审计表走统一件（DataGrid mode=mini）fixed + 声明列宽 + clamp + pageSize，行自治槽消费分页切片（实报逐字换行/行高虚高已回归）。');
