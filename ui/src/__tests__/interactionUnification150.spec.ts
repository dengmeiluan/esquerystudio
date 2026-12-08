/**
 * v1.0.150 全链路交互与展示形态统一回归锁：
 * 1. CloudMonitorPanel 叠加图（index 写入 TPS / index 查询 QPS）：HistoryChart 裸 .hc 不强占 height:100%，
 *    杜绝绘图区下方空白与图例表溢出压盖页脚；
 * 2. DataGrid 非表态交互闭环：
 *    - 剔除纯操作空列（操作 / actions / ops），JSON / Tree / 卡片 / 行详情不再泄露 "操作": ""；
 *    - 智能识别业务主标识（索引 / 集群 / 节点 / id / name 等），下拉与抽屉标题不再退化为「第 1 行」；
 *    - 快筛与排序实时联动 JSON / Tree / 卡片四视图，不再出现「搜了没反应」的死控件；
 *    - 非表态自动收起表专属死控件（视图 ⋯ / 列选 / 布局 / 列筛 / 检视 / 列数），保留导出与放大；
 *    - 内建 [单条 | 全部] 展示范围一键切换；
 * 3. Lucene 四视图（表格 / JSON / Tree / 卡片）全部收编进 DataGrid 默认插槽与单行工具栏，根治 Tree/卡片空白与双层头部堆叠；
 * 4. DSL / 索引工作区 / Lucene / ES-SQL / DataGrid 文档与行详情统一右侧滑出抽屉（n-drawer + RowInspectorBody 默认字段表）。
 */
import { describe, it, expect, afterEach } from 'vitest';
import { createApp, h, nextTick } from 'vue';
import { createPinia } from 'pinia';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import DataGrid from '../components/DataGrid.vue';

const SRC = join(__dirname, '..');
const readSrc = (rel: string) => readFileSync(join(SRC, rel), 'utf-8');
const apps: Array<ReturnType<typeof createApp>> = [];

function tick(n = 4): Promise<void> {
  return Array.from({ length: n }).reduce<Promise<void>>(p => p.then(() => nextTick()), Promise.resolve());
}

function mountGrid(props: Record<string, unknown>, slots?: Record<string, any>) {
  const host = document.createElement('div');
  document.body.appendChild(host);
  const app = createApp({ render: () => h(DataGrid as any, props, slots) });
  app.use(createPinia());
  app.mount(host);
  apps.push(app);
  return host;
}

afterEach(() => {
  while (apps.length) apps.pop()!.unmount();
  document.body.innerHTML = '';
});

describe('① CloudMonitor 叠加图防溢出回归锁', () => {
  it('HistoryChart 裸 .hc 不声明 height:100%（仅 .hc-card 等高卡使用），CloudMonitorPanel 叠加卡纵向 flex 约束图例表', () => {
    const hc = readSrc('components/HistoryChart.vue');
    expect(hc).toMatch(/\.hc \{ min-width: 0; display: flex; flex-direction: column; \}/);
    expect(hc).toMatch(/\.hc\.hc-card \{\s*height: 100%;/);

    const cm = readSrc('components/CloudMonitorPanel.vue');
    expect(cm).toContain('.cm-chart > :deep(.hc) { flex: 1 1 auto; }');
    expect(cm).toMatch(/\.cm-ov-card \{[\s\S]*?display:\s*flex;[\s\S]*?flex-direction:\s*column;/);
    expect(cm).toContain('body-max-height="260px"');
  });
});

describe('② DataGrid 非表态交互统一：剔除操作列、智能主标识、四视图筛选同步、隐藏表专属死控件、单条/全部切换', () => {
  const COLS = ['健康', '索引', '状态', '文档数', '操作'];
  const ROWS = [
    ['green', 'announcement_unmatched_data', 'open', 120, ''],
    ['yellow', 'onshore_bond_sentiment_news', 'open', 2379532, ''],
  ];

  it('JSON / Tree / 卡片 / 行详情剔除空操作列，且以索引名作主标识而非「第 1 行」', async () => {
    const host = mountGrid({
      cols: COLS,
      rows: ROWS,
      tableBar: true,
      searchable: true,
      rowDrawer: true,
      viewSeg: true,
    });
    await tick();

    /* 切到 JSON 视图 */
    const jsonBtn = [...host.querySelectorAll<HTMLButtonElement>('.dg-view-seg button')]
      .find(b => b.textContent?.trim() === 'JSON')!;
    jsonBtn.click();
    await tick();

    const alt = host.querySelector('.dg-alt-body') as HTMLElement;
    expect(alt).toBeTruthy();
    const jsonText = alt.textContent || '';
    expect(jsonText, '不得泄露空操作列').not.toContain('"操作"');
    expect(jsonText, '展示真实业务字段').toContain('announcement_unmatched_data');

    /* 导航条下拉与提示识别业务索引名 */
    const selTip = alt.querySelector('.ah-docnav-sel')?.getAttribute('data-tip')
      || alt.querySelector('.ah-docnav')?.textContent || '';
    expect(selTip).not.toContain('第 1 行');

    /* 非表态隐藏表专属死控件（视图/列选/布局/列筛/检视） */
    expect(host.querySelector('[data-test="dg-btn-inline-filter"]')).toBeNull();
    expect(host.querySelector('[data-test="dg-btn-inspector"]')).toBeNull();
    expect(host.querySelector('.cp-label')).toBeNull();
    expect(host.querySelector('.tpm-label')).toBeNull();

    /* 切换 [单条 | 全部] 到「全部」后两条记录全部展示 */
    const allBtn = alt.querySelector<HTMLButtonElement>('[data-test="ah-scope-all"]');
    expect(allBtn, '多条记录必须给出单条/全部切换').toBeTruthy();
    allBtn!.click();
    await tick();
    expect(alt.textContent || '').toContain('onshore_bond_sentiment_news');

    /* 切回单条并点「打开文档」→ 行详情抽屉标题含业务标识且无「操作」列 */
    const singleBtn = alt.querySelector<HTMLButtonElement>('[data-test="ah-scope-single"]')!;
    singleBtn.click();
    await tick();
    const openBtn = alt.querySelector<HTMLButtonElement>('.ah-nav-open')!;
    openBtn.click();
    await tick(10);
    const drawer = document.body.querySelector('.n-drawer') as HTMLElement | null;
    expect(drawer, '行详情抽屉打开').toBeTruthy();
    expect(drawer!.textContent || '').toContain('announcement_unmatched_data');
    expect(drawer!.textContent || '').not.toContain('操作');
  });

  it('快筛框在 JSON / 卡片视图下实时联动过滤结果（不再是死控件）', async () => {
    const host = mountGrid({
      cols: COLS,
      rows: ROWS,
      tableBar: true,
      searchable: true,
      rowDrawer: true,
      viewSeg: true,
    });
    await tick();

    const cardsBtn = [...host.querySelectorAll<HTMLButtonElement>('.dg-view-seg button')]
      .find(b => b.textContent?.trim() === '卡片')!;
    cardsBtn.click();
    await tick();
    expect(host.querySelectorAll('.dg-alt-body .dq-card').length).toBe(2);

    const inp = host.querySelector<HTMLInputElement>('.dg-qsearch input')!;
    inp.value = 'sentiment';
    inp.dispatchEvent(new Event('input', { bubbles: true }));
    await tick();

    const cards = host.querySelectorAll('.dg-alt-body .dq-card');
    expect(cards.length, '快筛实时同步卡片视图').toBe(1);
    expect(cards[0].textContent || '').toContain('onshore_bond_sentiment_news');
  });
});

describe('③ Lucene 四视图收编与 DSL / IndexHub 详情抽屉全链路统一', () => {
  it('Lucene：四视图均在 DataGrid 默认插槽内，单行工具栏无重复 .lc-card-hd 堆叠，且标签统一为 表格/JSON/Tree/卡片', () => {
    const lc = readSrc('views/LuceneQueryView.vue');
    expect(lc).toContain('>JSON</button>');
    expect(lc).not.toContain('>文档 JSON</button>');
    expect(lc).toContain(':pager-in-head="true"');
    const dgStart = lc.indexOf('<DataGrid ref="resultTbl"');
    const dgEnd = lc.indexOf('</DataGrid>', dgStart);
    const treeIdx = lc.indexOf('v-else-if="viewMode === \'tree\'"');
    const cardsIdx = lc.indexOf('v-else-if="viewMode === \'cards\'"');
    expect(treeIdx, 'Tree 视图必须在 DataGrid 内').toBeGreaterThan(dgStart);
    expect(treeIdx).toBeLessThan(dgEnd);
    expect(cardsIdx, '卡片视图必须在 DataGrid 内').toBeGreaterThan(dgStart);
    expect(cardsIdx).toBeLessThan(dgEnd);
  });

  it('DSL & IndexHub 文档详情统一为右侧滑出抽屉（n-drawer）+ RowInspectorBody 默认字段表', () => {
    const dq = readSrc('views/DslQueryView.vue');
    expect(dq).toContain('<n-drawer v-model:show="docOpen" :width="docDrawerW" placement="right">');
    expect(dq).toContain('default-mode="kv"');
    expect(dq).not.toContain('<n-modal v-model:show="docOpen"');

    const ih = readSrc('views/IndexHubView.vue');
    expect(ih).toContain('<n-drawer v-model:show="docOpen" :width="docDrawerW" placement="right">');
    expect(ih).toContain('default-mode="kv"');
    expect(ih).not.toContain('<n-modal v-model:show="docOpen"');
  });
});
