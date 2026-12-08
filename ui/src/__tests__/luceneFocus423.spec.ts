/**
 * 四百二十三批：Lucene 结果表接聚焦放大——401 FocusableSurface 能力推广到高频查询页。
 * 五百六十一批同步更新（表格头收口）：QRT 移出外层 FS 常驻（表格/JSON 双档同渲染），
 * 聚焦放大换 QRT 内建聚焦面（FS headless，pane-id=qrt.table；:hide-body 分档 + 
 * hideBody→true 自动退聚焦=RT 552 rtFix552 对称件）；seg+JSONL 寄居 QRT #bar-prepend；
 * JSON 树聚焦面（lucene.json）保留、JSON 聚焦态工具行保留（460 批锚）。锁意图不变：
 * 大结果集全屏浏览可用（能力由内建聚焦承接）+ 展示形式切换双向可达。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const v = readFileSync(join(__dirname, '../views/LuceneQueryView.vue'), 'utf-8');

describe('Lucene 结果表聚焦放大（423 批→v1.0.150 四视图单容器全链路收口）', () => {
  it('DataGrid 常驻 + hide-body 视图分档 + 内建聚焦统一承载四视图（外层双 FS 退役）', () => {
    expect(v, '表格档外层 FS 已退役（DataGrid 内建聚焦承接）').not.toMatch(/<FocusableSurface v-if="viewMode === 'table'"/);
    expect(v, 'DataGrid 常驻：:hide-body 分档在场').toMatch(/:hide-body="viewMode !== 'table'"/);
    expect(v, '内建聚焦启用（:focusable=false 退役）').not.toContain(':focusable="false"');
    expect(v, '全部 alt 视图收编进 DataGrid 默认插槽，共享统一全屏聚焦面').toContain('<AltHitsViews');
  });

  it('四视图 seg（表格/JSON/Tree/卡片）寄居 DataGrid #bar-prepend，分页由 DataGrid 统一承载', () => {
    expect(v).toMatch(/<template #bar-prepend>[\s\S]*?<div class="seg" role="group" aria-label="展示形态">/);
    expect(v).toMatch(/<button type="button" :class="\{ on: viewMode === 'json' \}" :aria-pressed="viewMode === 'json'" @click="viewMode = 'json'">JSON<\/button>/);
    expect(v).toMatch(/:pager-in-head="true"/);
    expect(v).toMatch(/@update:page="goPage" @update:page-size="setSize"/);
  });

  it('JSON / Tree / 卡片视图容器统一充满结果 pane（根治 Tree/卡片空白）', () => {
    expect(v).toContain('class="lc-alt-wrap scroll-y"');
    expect(v).toContain('flex: 1 1 auto;');
  });
});
