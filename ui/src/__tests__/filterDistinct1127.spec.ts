import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

/* 1127：结果表两种筛选语义必须一眼可分——
 本地筛选=仅当前结果集（前端内存，不改查询）；下钻=改 SQL 条件并重查。
 统一重构后 TableFilteredHint.vue 已合并进 DataGrid.vue 单源（工具行内嵌 + 无工具行降级条）。 */
const qrt = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');

describe('1127 本地筛选 vs 查询下钻文案', () => {
  it('单元格菜单两项显式区分', () => {
    expect(qrt).toContain("label: '仅筛选当前结果（不改查询）'");
    /* 1439：文案随 condTarget（缺省 SQL，SQL 宿主渲染结果与旧字面量一致） */
    expect(qrt).toContain('label: `加入查询条件并重查（改 ${props.condTarget}）`');
    expect(qrt).toContain("condTarget: 'SQL'");
    expect(qrt).not.toContain("label: '按此值筛选'");
  });

  it('筛选态提示行 tooltip 说明仅前端、不改查询', () => {
    expect(qrt).toContain('仅筛选当前结果集（前端内存），不修改查询');
    expect(qrt).toContain('加入查询条件并重查');
  });

  it('无工具行通道（未开 barOn/lightBarOn）也渲染筛选态提示与清除入口', () => {
    /* 统一重构：barOn / lightBarOn 任一开启时由 TableShell #bar-left 承载；均关闭时走独立 .dg-filter-bar */
    expect(qrt).toContain('v-if="!barOn && !lightBarOn && activeFilterCount && !bodyHidden"');
    expect(qrt).toContain('class="dg-filter-bar"');
  });
});
