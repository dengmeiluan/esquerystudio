import { describe, it, expect, beforeEach, afterEach } from 'vitest';
import { existsSync, readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { createApp, h, nextTick, ref } from 'vue';
import { createPinia } from 'pinia';
import DataGrid from '../components/DataGrid.vue';
import ColPicker from '../components/ColPicker.vue';
import HistoryChart from '../components/HistoryChart.vue';
import SceneResumeTip from '../components/SceneResumeTip.vue';
import { toggleViewSwitch, openViewMenu } from './helpers/viewSwitch';

const tick = async (n = 6) => {
  for (let i = 0; i < n; i++) {
    await nextTick();
    await Promise.resolve();
  }
};

let mountHost: HTMLElement | null = null;
let app: ReturnType<typeof createApp> | null = null;

function mountComp(render: () => any) {
  mountHost = document.createElement('div');
  document.body.appendChild(mountHost);
  app = createApp({ render });
  app.use(createPinia());
  app.directive('tip', {});
  app.mount(mountHost);
  return mountHost;
}

beforeEach(() => {
  localStorage.clear();
  sessionStorage.clear();
});

afterEach(() => {
  app?.unmount();
  app = null;
  mountHost?.remove();
  mountHost = null;
  document.body.innerHTML = '';
});

describe('全站表格与核心组件绝对统一重构回归', () => {
  it('架构静态守卫：单引擎 DataGrid 零 cx()/miniMode 双引擎/多前缀 CSS，重复组件彻底删除', () => {
    const srcRoot = resolve(__dirname, '..');
    const dgSrc = readFileSync(resolve(srcRoot, 'components/DataGrid.vue'), 'utf8');
    expect(dgSrc).not.toMatch(/\bfunction\s+cx\s*\(/);
    expect(dgSrc).not.toMatch(/v-if=["']miniMode["']/);
    expect(dgSrc).not.toMatch(/\.qrt-tbl\b|\.rt-tbl\b|\.mt-qsearch\b/);
    expect(dgSrc).not.toMatch(/void\s+s\s*;/);

    for (const dead of [
      'components/LiveChartCard.vue',
      'components/TableQSearch.vue',
      'components/TableRefreshBtn.vue',
      'components/TableFilteredHint.vue',
    ]) {
      expect(existsSync(resolve(srcRoot, dead))).toBe(false);
    }

    const xmTipSrc = readFileSync(resolve(srcRoot, 'components/XmJobResumeTip.vue'), 'utf8');
    expect(xmTipSrc).toContain('<SceneResumeTip');
    expect(xmTipSrc).not.toContain('.xjrt');
  });

  it('修复 Bug 1：紧凑/mini 模式客户端分页切换每页条数真实生效且搜索联动归零', async () => {
    const cols = [
      { key: 'id', label: 'ID', mono: true },
      { key: 'name', label: '名称' },
      { key: 'val', label: '数值', align: 'right' as const },
    ];
    const rows = Array.from({ length: 25 }, (_, i) => ({
      id: `item-${String(i + 1).padStart(2, '0')}`,
      name: i < 5 ? `alpha-${i}` : `beta-${i}`,
      val: (25 - i) * 10,
    }));

    const el = mountComp(() => h(DataGrid, {
      mode: 'mini',
      columns: cols,
      rows,
      rowKey: 'id',
      pageSize: 10,
      searchable: true,
      sortable: true,
    }));
    await tick();

    // 初始第 1 页应渲染 10 行，共 3 页
    expect(el.querySelectorAll('tbody tr').length).toBe(10);
    expect(el.textContent).toContain('/ 3');

    // 打开每页条数弹层并切换到 20/页
    const psel = el.querySelector<HTMLButtonElement>('.pgn-psel');
    expect(psel).toBeTruthy();
    psel!.click();
    await tick();
    const opt20 = [...document.querySelectorAll<HTMLButtonElement>('.pgn-psize-opt')]
      .find(b => b.textContent?.includes('20/页'));
    expect(opt20).toBeTruthy();
    opt20!.click();
    await tick();

    // 切换每页条数后真实渲染 20 行、总页数变为 2
    expect(el.querySelectorAll('tbody tr').length).toBe(20);
    expect(el.textContent).toContain('/ 2');

    // 统一 SearchFilterBar 实时筛选 + 命中/总数计数
    const inp = el.querySelector<HTMLInputElement>('.dg-qsearch-inp');
    expect(inp).toBeTruthy();
    inp!.value = 'alpha';
    inp!.dispatchEvent(new Event('input', { bubbles: true }));
    await tick();
    expect(el.querySelectorAll('tbody tr').length).toBe(5);
    expect(el.querySelector('.sfb-count')?.textContent?.trim()).toBe('5/25');

    // 一键清空恢复全量（20 行/页）
    const clearBtn = el.querySelector<HTMLButtonElement>('.sfb-clear');
    expect(clearBtn).toBeTruthy();
    clearBtn!.click();
    await tick();
    expect(el.querySelectorAll('tbody tr').length).toBe(20);
  });

  it('修复 Bug 2 & 3：视图设置单触发钮无重复，且导出与视图菜单互斥打开', async () => {
    const el = mountComp(() => h(DataGrid, {
      cols: ['name', 'score'],
      rows: [['alice', 100], ['bob', 200]],
      storageKey: 'test:menus-mutex',
      sortable: true,
    }));
    await tick();

    expect(el.querySelectorAll('button[aria-label="视图设置"]').length).toBe(1);
    await openViewMenu(el);
    // 打开后仍只有 1 颗视图设置触发钮（绝不出现第二颗重复触发钮）
    expect(el.querySelectorAll('button[aria-label="视图设置"]').length).toBe(1);
    expect(document.querySelectorAll('.dg-menu[aria-label="视图设置"]').length).toBe(1);

    // 点导出按钮：导出菜单打开且视图菜单自动关闭
    const expBtn = [...el.querySelectorAll<HTMLButtonElement>('button')]
      .find(b => (b.getAttribute('aria-label') ?? '').startsWith('导出当前视图'));
    expect(expBtn).toBeTruthy();
    expBtn!.click();
    await tick();
    expect(document.querySelectorAll('.dg-menu[aria-label="导出当前视图"]').length).toBe(1);
    expect(document.querySelectorAll('.dg-menu[aria-label="视图设置"]').length).toBe(0);
  });

  it('修复 Bug 5 & 6：selectable 矩阵表聚合行按勾选列精确对齐且首冻结列不遮盖序号列', async () => {
    localStorage.setItem('es_tbl_freeze:test:sel-align', '1');
    const el = mountComp(() => h(DataGrid, {
      cols: ['name', 'score'],
      rows: [['alice', 10], ['bob', 20]],
      selectable: true,
      storageKey: 'test:sel-align',
    }));
    await tick();

    // 勾选列 + 序号列 + 2 数据列 = 4 列
    const ths = el.querySelectorAll('thead th');
    expect(ths.length).toBe(4);
    expect(el.querySelector('table')?.classList.contains('has-sel')).toBe(true);

    // 冻结第 0 业务列 left 必须为 46(chk) + 52(idx) = 98px，不能是 52px
    const frozenTh = el.querySelector<HTMLElement>('thead th[data-col="name"]');
    expect(frozenTh?.style.left).toBe('98px');

    // 打开聚合行：tfoot 列数必须与 thead 完全一致（4 列），且 Σ 30 落在第 4 列（score）
    const ok = await toggleViewSwitch('聚合行', el);
    expect(ok).toBe(true);
    const aggTds = el.querySelectorAll('tfoot tr.dg-agg-row td');
    expect(aggTds.length).toBe(4);
    expect(aggTds[0]?.classList.contains('dg-chk')).toBe(true);
    expect(aggTds[1]?.classList.contains('dg-idx')).toBe(true);
    expect(aggTds[2]?.textContent?.trim()).toBe('');
    expect(aggTds[3]?.textContent).toContain('Σ 30');
  });

  it('修复 Bug 12：ColPicker 禁止取消勾选最后一列', async () => {
    const picked = ref(['a']);
    const el = mountComp(() => h(ColPicker, {
      cols: ['a', 'b'],
      selected: picked.value,
      label: '列选',
      'onUpdate:selected': (v: string[]) => { picked.value = v; },
    }));
    await tick();

    el.querySelector<HTMLButtonElement>('button')?.click();
    await tick();
    const cbs = document.querySelectorAll('.col-pick-item .n-checkbox');
    expect(cbs.length).toBe(2);
    // 最后一列 'a' 为禁用态，点击不会清空 selected
    expect(cbs[0]?.classList.contains('n-checkbox--disabled')).toBe(true);
    (cbs[0] as HTMLElement).click();
    await tick();
    expect(picked.value).toEqual(['a']);
  });

  it('修复 Bug 13：传入 rowKey 时轮询刷新重排不丢失已勾选行', async () => {
    const rows = ref<any[][]>([['job-1', 'RUNNING'], ['job-2', 'DONE']]);
    const lastSel = ref<any[]>([]);
    const el = mountComp(() => h(DataGrid, {
      cols: ['jobId', 'status'],
      rows: rows.value,
      selectable: true,
      rowKey: 'jobId',
      'onSelection-change': (r: unknown[]) => { lastSel.value = r; },
    }));
    await tick();

    // 勾选 job-1（第 1 行）
    const firstRowCb = el.querySelector<HTMLElement>('tbody tr:first-child td.dg-chk .n-checkbox');
    firstRowCb!.click();
    await tick();
    expect(lastSel.value.length).toBe(1);
    expect(lastSel.value[0][0]).toBe('job-1');

    // 模拟轮询刷新：新数组且顺序变化（job-1 移到第 2 行）
    rows.value = [['job-2', 'DONE'], ['job-1', 'RUNNING'], ['job-3', 'RUNNING']];
    await tick();
    const checkedRows = el.querySelectorAll('tbody tr.sel');
    expect(checkedRows.length).toBe(1);
    expect(checkedRows[0]?.textContent).toContain('job-1');
  });

  it('HistoryChart 合并实时 KPI 卡模式：采样不足显示等待态，满 2 点绘制曲线与大数 KPI', async () => {
    const pts = ref([{ t: 1000, v: 42 }]);
    const el = mountComp(() => h(HistoryChart, {
      card: true,
      hideLegend: true,
      title: 'Heap 使用趋势',
      unit: '%',
      scaleMode: 'pct',
      curText: '42.0%',
      curColor: 'var(--warn)',
      window: '5 分钟',
      threshold: 80,
      waitText: '等待下一次采样…',
      series: [{ name: 'Heap', points: pts.value }],
    }));
    await tick();

    expect(el.querySelector('.hc-card')).toBeTruthy();
    expect(el.querySelector('.hc-cur')?.textContent).toBe('42.0%');
    expect(el.querySelector('.hc-wait')?.textContent).toContain('等待下一次采样');
    expect(el.querySelector('svg.hc-svg')).toBeNull();

    pts.value = [{ t: 1000, v: 42 }, { t: 6000, v: 64 }];
    await tick();
    expect(el.querySelector('svg.hc-svg')).toBeTruthy();
    expect(el.querySelector('.hc-ymax')?.textContent).toBe('100.0%');
  });

  it('SceneResumeTip 单源支持自定义前缀、后缀与动作文案', async () => {
    let resumed = false;
    let closed = false;
    const el = mountComp(() => h(SceneResumeTip, {
      show: true,
      prefix: '进行中的迁移作业：',
      label: 'src_idx → dst_idx',
      suffix: '（65%）',
      actionText: '查看',
      closeAriaLabel: '关闭迁移作业提示',
      onResume: () => { resumed = true; },
      onClose: () => { closed = true; },
    }));
    await tick();

    expect(el.textContent).toContain('进行中的迁移作业：');
    expect(el.textContent).toContain('src_idx → dst_idx');
    expect(el.textContent).toContain('（65%）');
    el.querySelector<HTMLButtonElement>('.srt-go')!.click();
    el.querySelector<HTMLButtonElement>('.srt-x')!.click();
    expect(resumed).toBe(true);
    expect(closed).toBe(true);
  });
});
