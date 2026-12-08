/**
 * 1150 批：表头/工具行「元素平铺互相遮挡」的根因回归锁（单引擎统一容器查询架构）。
 *
 * ① 列头静息态只留列名（类型徽标 display:none 进 tooltip，未排序提示与漏斗静息 opacity:0、悬停才显），
 *    且固定保留 35px 沟槽 + min-width: 96px 防文字遮挡图标；
 * ② 工具行容器查询响应式分治（.dg container-name: dg）：
 *    - @container dg (max-width: 960px)：经 :deep() 隐藏 .dg-tool-t / .cp-label / .tpm-label（子组件标签 scoped 打不中，必须 :deep）；
 *    - @container dg (max-width: 720px)：经 :deep() 令 .dg-bar / .dg-bar-l / .dg-bar-r 折行，TableShell .dg-bar-r 常驻 margin-left: auto 贴右；
 *    - 折行断点（720px）严格小于掉标签断点（960px）：先掉文字、再折行，绝不裁切；
 * ③ 快滤框（统一收编进 SearchFilterBar.vue + DataGrid .dg-qsearch）收缩跟随：容器设最小地板宽、内层输入框 width: 100% + min-width: 0。
 */
import { describe, expect, it } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const dg = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');
const shell = readFileSync(join(__dirname, '../components/TableShell.vue'), 'utf-8');
const viewMenu = readFileSync(join(__dirname, '../components/TableBarViewMenu.vue'), 'utf-8');
const sfb = readFileSync(join(__dirname, '../components/SearchFilterBar.vue'), 'utf-8');

describe('1150：工具行窄档只留图标（:deep 必须，子组件标签 scoped 打不中）', () => {
  it('DataGrid 声明 container-name: dg，窄容器用 :deep 命中工具钮/ColPicker/TablePresetMenu 标签', () => {
    expect(dg).toMatch(/\.dg\s*\{[^}]*container-type:\s*inline-size;[^}]*container-name:\s*dg;/);
    expect(dg).toMatch(/@container dg \(max-width:\s*960px\)\s*\{\s*\.dg :deep\(\.dg-tool-t\),\s*\.dg :deep\(\.cp-label\),\s*\.dg :deep\(\.tpm-label\)\s*\{\s*display:\s*none;\s*\}/);
  });

  it('不得回退成裸选择器（裸 .dg-bar .cp-label 恒不命中子组件=假修复）', () => {
    expect(dg).not.toMatch(/\.dg-bar \.cp-label/);
    expect(dg).not.toMatch(/\.dg-bar \.tpm-label/);
  });

  it('窄容器换行兜底（先掉文字再换行，绝不裁切）且 TableShell .dg-bar-r 始终贴右', () => {
    const lblMatch = dg.match(/@container dg \(max-width:\s*(\d+)px\)\s*\{[^}]*\.dg :deep\(\.dg-tool-t\)/);
    const wrapMatch = dg.match(/@container dg \(max-width:\s*(\d+)px\)\s*\{[^}]*\.dg :deep\(\.dg-bar\)\s*\{\s*flex-wrap:\s*wrap;/);
    expect(lblMatch, '掉标签容器断点必须存在').toBeTruthy();
    expect(wrapMatch, '换行容器断点必须存在').toBeTruthy();
    expect(Number(wrapMatch![1]), '换行阈值严格小于掉标签阈值（先掉文字，再换行）')
      .toBeLessThan(Number(lblMatch![1]));
    expect(dg).toMatch(/\.dg :deep\(\.dg-bar-l\),\s*\.dg :deep\(\.dg-bar-r\)\s*\{\s*flex-wrap:\s*wrap;\s*\}/);
    /* 右簇贴右纪律住 TableShell 全局样式（scopeId 不传播防线） */
    expect(shell).toMatch(/\.dg-bar-r\s*\{[^}]*margin-left:\s*auto;/);
    expect(dg, '内核 scoped 不得持有裸 .dg-bar-r 贴右规则').not.toMatch(/\.dg-bar-r\s*\{\s*flex-wrap:\s*wrap;\s*margin-left:\s*auto;/);
  });
});

describe('1150/1151：列头静息态只显示列名，且任何态都不压住列名文字', () => {
  it('类型徽标不占布局宽、不浮出盖字（类型进 thTitle tooltip）', () => {
    expect(dg).toMatch(/\.dg-th-sub,\s*\.dg-th-type\s*\{\s*display:\s*none;\s*\}/);
    expect(dg).not.toMatch(/\.dg-th-type\s*\{[^}]*position:\s*absolute/);
    expect(dg).toContain("const head = type ? type + ' · ' + colLabel(c) : colLabel(c);");
    expect(dg).toContain('v-tip="colToolsOn ? thTitle(c) : undefined"');
  });

  it('未排序 ⇅ 与漏斗静息 opacity:0、悬停显形，列名预留完整沟槽（≥35px）+ 最小列宽（≥96px）', () => {
    expect(dg).toMatch(/\.dg-sort-i\s*\{[^}]*opacity:\s*0;/);
    expect(dg).toMatch(/\.dg-funnel\s*\{[^}]*opacity:\s*0;/);
    expect(dg).toMatch(/\.dg-tbl th:hover \.dg-sort-i/);
    const padMatch = dg.match(/\.dg-tbl th\.has-tools \.dg-th-name\s*\{[^}]*padding-right:\s*(\d+)px;/);
    expect(padMatch, '带工具列头列名必须预留右内衬').toBeTruthy();
    expect(Number(padMatch![1]), '内衬须容得下漏斗+排序双槽').toBeGreaterThanOrEqual(35);
    const minWMatch = dg.match(/\.dg-tbl th\.has-tools\s*\{[^}]*min-width:\s*(\d+)px;/);
    expect(minWMatch, '带工具列头须设最小宽防压扁').toBeTruthy();
    expect(Number(minWMatch![1])).toBeGreaterThanOrEqual(96);
  });
});

describe('1154：窄档工具钮（导出 ▾ / 视图 ⋯ / 刷新）均包进 .dg-tool-t 随窄档隐藏', () => {
  it('导出 ▾ / 视图 ⋯ 文案包进 .dg-tool-t，窄容器通过 :deep(.dg-tool-t) 统一隐藏', () => {
    expect(dg).toContain('<span class="dg-tool-t">导出 ▾</span>');
    expect(dg).toContain('<span class="dg-tool-t">刷新</span>');
    expect(viewMenu).toContain('<span class="dg-tool-t">视图 ⋯</span>');
    expect(dg).toMatch(/@container dg \(max-width:\s*960px\)[\s\S]{0,160}\.dg :deep\(\.dg-tool-t\)/);
    /* 不得回退成图标后裸文本 */
    expect(dg).not.toMatch(/:size="13" \/> 导出 ▾/);
  });
});

describe('1150/1166：快滤框（SearchFilterBar + .dg-qsearch）收缩跟随，不压住相邻按钮', () => {
  it('地板宽落在 .dg-qsearch 容器上，SearchFilterBar 输入框 width:100% + min-width:0 跟随收缩', () => {
    const qsearchBlk = dg.match(/\.dg-qsearch\s*\{[^}]*\}/)?.[0] ?? '';
    expect(qsearchBlk, '.dg-qsearch 规则必须存在').toBeTruthy();
    const minW = Number((qsearchBlk.match(/min-width:\s*(\d+)px/) ?? [])[1] ?? 0);
    expect(minW, '地板宽合理常驻（80–120px，不得膨胀至 160px）').toBeGreaterThanOrEqual(80);
    expect(minW).toBeLessThanOrEqual(120);
    expect(qsearchBlk).not.toContain('min-width: 160px');

    expect(sfb).toMatch(/\.sfb > :deep\(\.ti\)\s*\{\s*flex:\s*1;\s*min-width:\s*0;\s*\}/);
    expect(sfb).toMatch(/\.sfb :deep\(\.sfb-i\),[\s\S]*?min-width:\s*0;\s*width:\s*100%;/);
  });
});
