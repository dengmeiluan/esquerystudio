/**
 * v1.0.149 全链路表格能力统一与可视化闭环回归测试：
 * 覆盖 6 张实站截图暴露的全部缺口：
 *  1. DataGrid 三档（doc / matrix / miniDbx）直达列筛 & 值检视器 & 导出 & 统一 RowInspectorBody 抽屉（裸 mini 表零回归）
 *  2. ES-SQL 派生 JSON/Tree 视图彻底清除假 "_id": "1"，优先用真实主键列
 *  3. Lucene 查询 hideBody 消除双分页器堆叠 + 升级四视图（表格 / 文档 JSON / Tree / 卡片）
 *  4. DSL / IndexHub 文档弹窗统一 RowInspectorBody（字段表 / Tree / JSON + 搜索 + 隐藏空值 + Epoch 毫秒时间戳解码 + 上下条步进）
 *  5. PIT 四视图 + Sandbox 表格切换 + 核心数据/治理/诊断视图 row-drawer 全覆盖
 *  6. 云监控与实时大屏：整数 Y 轴刻度整数化、健康口径说明去伪告警橙色、扩展观测表完整 DBX + 索引级时序表格视图
 */
import { describe, it, expect, beforeEach } from 'vitest';
import { createApp, h, nextTick } from 'vue';
import { createPinia } from 'pinia';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

import DataGrid from '../components/DataGrid.vue';
import HistoryChart from '../components/HistoryChart.vue';
import { fmtTick } from '../utils/monitorSeries';

const readSrc = (rel: string) => readFileSync(join(__dirname, '..', rel), 'utf-8');

const host = document.createElement('div');
document.body.appendChild(host);
const apps: ReturnType<typeof createApp>[] = [];

async function tick(n = 6) {
  for (let i = 0; i < n; i++) {
    await nextTick();
    await Promise.resolve();
  }
}

async function mountComp(comp: any, props: Record<string, any>) {
  const app = createApp({ setup: () => () => h(comp, props) });
  app.use(createPinia());
  app.mount(host);
  apps.push(app);
  await tick(10);
  return app;
}

beforeEach(() => {
  localStorage.clear();
  sessionStorage.clear();
  apps.forEach(a => { try { a.unmount(); } catch { /* ignore */ } });
  apps.length = 0;
  host.innerHTML = '';
});

describe('① DataGrid 全路径 DBX 能力闭环（doc / matrix / miniDbx / bare mini）', () => {
  it('mini 数据表（sortable + rowDrawer + exportName）自动激活 DBX：列筛、值检视器、导出与统一 RowInspectorBody 抽屉', async () => {
    const cols = [
      { key: 'name', label: '索引' },
      { key: 'docs', label: '文档数', align: 'right' as const },
      { key: 'issueTime', label: '发布时间' },
    ];
    const rows = [
      { name: 'orders-2026', docs: 450, issueTime: 1622089637000 },
      { name: 'logs-2026', docs: 40, issueTime: 1622131200000 },
    ];
    await mountComp(DataGrid, {
      mode: 'mini',
      columns: cols,
      rows,
      sortable: true,
      searchable: true,
      rowDrawer: true,
      exportName: 'mini-dbx-test',
    });

    const filterBtn = host.querySelector('[data-test="dg-btn-inline-filter"]') as HTMLButtonElement | null;
    const insBtn = host.querySelector('[data-test="dg-btn-inspector"]') as HTMLButtonElement | null;
    const expBtn = [...host.querySelectorAll('button')].find(b => (b.textContent || '').includes('导出'));
    expect(filterBtn, 'miniDbx 必须直出 1-click 列筛按钮').toBeTruthy();
    expect(insBtn, 'miniDbx 必须直出 1-click 检视按钮').toBeTruthy();
    expect(expBtn, 'miniDbx 必须直出导出 ▾ 按钮').toBeTruthy();

    /* 开启表头列筛行并输入 >100 过滤数值列 */
    filterBtn!.click();
    await tick();
    const filterRow = host.querySelector('[data-test="dg-filter-row"]');
    expect(filterRow, '点击列筛应展开表头列筛行').toBeTruthy();
    const docsInp = filterRow!.querySelector('input[aria-label*="文档数"]') as HTMLInputElement;
    expect(docsInp).toBeTruthy();
    docsInp.value = '>100';
    docsInp.dispatchEvent(new Event('input', { bubbles: true }));
    await tick();
    expect(host.querySelectorAll('tbody tr').length, '>100 后应仅留 orders-2026 一行').toBe(1);
    expect(host.querySelector('.dg-dbx-badge')?.textContent?.trim()).toBe('1');

    /* 点击时间戳单元格 → 活动格高亮 + 状态栏 + 值检视器 + 行详情统一检视体 */
    const tsTd = host.querySelector('tbody td[data-col="issueTime"]') as HTMLElement;
    expect(tsTd).toBeTruthy();
    tsTd.click();
    await tick();
    expect(tsTd.classList.contains('dg-cell-active'), '点击格应点亮活动格').toBe(true);
    expect(host.querySelector('[data-test="dg-active-cell-bar"]'), 'miniDbx 选格应浮现活动格状态条').toBeTruthy();

    insBtn!.click();
    await tick();
    const inspector = host.querySelector('[data-test="dg-inspector"]') as HTMLElement | null;
    expect(inspector, '点击检视应打开底部值检视器').toBeTruthy();
    expect(inspector!.textContent, '值检视器应解码 13 位 epoch 毫秒时间戳').toContain('2021-05-27');

    /* 状态栏一键打开行详情统一 RowInspectorBody */
    const openRdw = host.querySelector('[data-test="dg-open-row-drawer"]') as HTMLButtonElement | null;
    expect(openRdw, 'rowDrawer 开启时状态栏应提供行详情直达钮').toBeTruthy();
    openRdw!.click();
    await tick(12);
    const rib = document.querySelector('[data-test="row-inspector-body"]') as HTMLElement | null;
    expect(rib, '应打开统一 RowInspectorBody').toBeTruthy();
    expect(rib!.querySelector('.rib-time-chip')?.textContent, '字段表应自动附带 Epoch 时间解码芯片').toContain('2021-05-27');
    /* 三视图切换（字段表 / Tree / JSON） */
    (rib!.querySelector('[data-test="rib-mode-json"]') as HTMLButtonElement).click();
    await tick();
    expect(rib!.querySelector('.rib-json')?.textContent).toContain('orders-2026');
    (rib!.querySelector('[data-test="rib-mode-tree"]') as HTMLButtonElement).click();
    await tick();
    expect(rib!.querySelector('.rib-tree-wrap')).toBeTruthy();
  });

  it('裸 mini 表（无 searchable/sortable/exportName/tableBar/rowDrawer）保持极简无污染', async () => {
    await mountComp(DataGrid, {
      mode: 'mini',
      columns: [{ key: 'k', label: '键' }, { key: 'v', label: '值' }],
      rows: [{ k: 'alpha', v: '1' }],
    });
    expect(host.querySelector('[data-test="dg-btn-inline-filter"]')).toBeNull();
    expect(host.querySelector('[data-test="dg-btn-inspector"]')).toBeNull();
    expect(host.querySelector('.dg-bar')).toBeNull();
  });
});

describe('② ES-SQL 派生 JSON 视图零假 _id + hideBody 零双分页器', () => {
  it('rows 型 viewSeg JSON 视图不注入假 "_id": "1"，文档选择器优先用真实 id 列', async () => {
    await mountComp(DataGrid, {
      cols: ['id', 'title', 'issueTime'],
      rows: [
        [46071316, '信托裁员', 1622089637000],
        [46154918, '空调工程', 1622131200000],
      ],
      viewSeg: true,
      rowDrawer: true,
      searchable: true,
      sortable: true,
      storageKey: 'sql:no-fake-id',
    });

    const jsonTab = [...host.querySelectorAll('.dg-view-seg button')].find(b => b.textContent?.trim() === 'JSON') as HTMLButtonElement;
    expect(jsonTab).toBeTruthy();
    jsonTab.click();
    await tick();
    const pre = host.querySelector('.dg-alt-body pre.json-view') as HTMLElement;
    expect(pre).toBeTruthy();
    expect(pre.textContent, '不得伪造 _id 字段').not.toContain('"_id"');
    expect(pre.textContent, '真实业务字段完整保留').toContain('46071316');
    expect(host.querySelector('.ah-docnav')?.textContent, '文档下拉应显示真实 id 而非 1').toContain('46071316');
    expect(host.querySelector('.ah-docnav-pos')?.textContent?.trim()).toBe('1/2');
  });

  it('hideBody=true 时不渲染底部分页器（根治 Lucene JSON 模式双分页器堆叠）', async () => {
    await mountComp(DataGrid, {
      cols: ['id', 'title'],
      rows: [[1, 'a'], [2, 'b']],
      total: 200,
      page: 1,
      pageSize: 20,
      hideBody: true,
    });
    expect(host.querySelector('.dg-pgr'), 'hideBody=true 时宿主接管内容面，DataGrid 不得重复画底部分页器').toBeNull();
  });
});

describe('③ 图表 Y 轴整数刻度与常规口径说明配色治理', () => {
  it('fmtTick：计数/大数值消除 191.4/95.7/9.9/4.95/1028.5/514.3 小数噪声，保留 <4 与 %/doc/s 小数', () => {
    expect(fmtTick(191.4, '')).toBe('191');
    expect(fmtTick(95.7, '')).toBe('96');
    expect(fmtTick(9.9, '')).toBe('10');
    expect(fmtTick(4.95, '')).toBe('5');
    expect(fmtTick(1028.5, 'Count')).toBe('1029');
    expect(fmtTick(514.3, 'Count')).toBe('514');
    expect(fmtTick(511.5, '个')).toBe('512');
    expect(fmtTick(255.8, '个')).toBe('256');
    expect(fmtTick(1813.5, 'count/s')).toBe('1814');
    /* 低量级与浮点单位保护 */
    expect(fmtTick(0.75, 'Count')).toBe('0.75');
    expect(fmtTick(0.5, 'Count')).toBe('0.5');
    expect(fmtTick(0.25, 'Count')).toBe('0.25');
    expect(fmtTick(43.04, '%')).toBe('43.0%');
    expect(fmtTick(5.239, 'doc/s')).toBe('5.24');
  });

  it('HistoryChart：健康说明（0=正常 / 已按峰值展示 / E-Mon 高级监控）走平静灰，仅真正预测/异常走暖色告警', async () => {
    const pts = [{ t: 1_700_000_000_000, v: 174 }, { t: 1_700_000_060_000, v: 174 }];
    await mountComp(HistoryChart, {
      title: '集群索引数',
      series: [{ name: 'es-cn-prod', points: pts }],
      note: '该指标仅返回 峰值，已按峰值展示',
    });
    const calmNote = host.querySelector('.hc-note') as HTMLElement;
    expect(calmNote).toBeTruthy();
    expect(calmNote.classList.contains('hc-note-warn'), '常规峰值口径说明不得染告警橙').toBe(false);

    apps.forEach(a => a.unmount());
    apps.length = 0;
    host.innerHTML = '';
    await mountComp(HistoryChart, {
      title: '磁盘使用率',
      unit: '%',
      series: [{ name: 'qa', points: [{ t: 1_700_000_000_000, v: 78 }, { t: 1_700_000_060_000, v: 81 }] }],
      note: '腾讯云QA 预计 12.3 天后磁盘达 85%',
    });
    const warnNote = host.querySelector('.hc-note') as HTMLElement;
    expect(warnNote.classList.contains('hc-note-warn'), '预测触阈告警应保留暖色提醒').toBe(true);
  });
});

describe('④ 全链路视图源码契约锁（6 通道 + 云监控 + 实时大屏 + 治理视图）', () => {
  it('DSL & IndexHub 文档弹窗统一挂载 RowInspectorBody', () => {
    expect(readSrc('views/DslQueryView.vue')).toContain('<RowInspectorBody');
    expect(readSrc('views/IndexHubView.vue')).toContain('<RowInspectorBody');
  });

  it('Lucene 四视图统一 + PIT 四视图 + Sandbox 表格模式 + AltHitsViews 游标定位', () => {
    const lc = readSrc('views/LuceneQueryView.vue');
    expect(lc).toContain("viewMode === 'tree'");
    expect(lc).toContain("viewMode === 'cards'");
    expect(lc).toContain(':pager-in-head="true"');
    expect(lc).toContain('<RowInspectorBody');

    const pit = readSrc('views/PitScrollView.vue');
    expect(pit).toContain('view-seg');
    expect(pit).toContain('export-ndjson');

    const sb = readSrc('views/SearchSandboxView.vue');
    expect(sb).toContain('data-test="ss-hits-table"');
    expect(sb).toContain('<DataGrid');

    const alt = readSrc('components/AltHitsViews.vue');
    expect(alt).toContain('ah-doc-flash');
    expect(alt).toContain('scrollToDocCursor');
  });

  it('CloudMonitor 扩展观测表升级完整 DBX + 索引级时序表格视图 + LiveDashboard 五表 DBX', () => {
    const cm = readSrc('components/CloudMonitorPanel.vue');
    expect(cm).toContain('table-bar');
    expect(cm).toContain('export-name="cloud-insights"');
    expect(cm).toContain('data-test="cm-idx-view-table"');
    expect(cm).toContain('export-name="cloud-index-series"');
    expect(cm).toContain('<TimeCell');

    const ld = readSrc('views/LiveDashboardView.vue');
    for (const name of ['live-top-stats', 'live-top-indices', 'live-slow-requests', 'live-alert-history', 'live-node-watermarks']) {
      expect(ld, `实时大屏表 ${name} 应接入 DBX 导出`).toContain(`export-name="${name}"`);
    }
  });

  it('核心数据/治理/诊断视图全员接入 row-drawer', () => {
    for (const file of [
      'views/BrowserView.vue',
      'views/OverviewView.vue',
      'views/SecurityView.vue',
      'views/DiagView.vue',
      'views/HealthReportView.vue',
      'views/SearchTemplatesView.vue',
    ]) {
      expect(readSrc(file), `${file} 必须接入 row-drawer`).toContain('row-drawer');
    }
  });
});
