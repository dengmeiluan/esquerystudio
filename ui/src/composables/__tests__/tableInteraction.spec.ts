/* 表格网格交互单源看守（tableInteraction.ts）——
 * 这些动作曾是 RT/QRT 各写一份的逐字重复；抽成单源后，这里锁纯逻辑与可注入的行为，
 * 防止有人又在某个内核里手抄一份（那就是「两套搬来搬去」回潮）。
 */
import { describe, it, expect, vi, afterEach } from 'vitest';
import { ref, nextTick } from 'vue';
import {
  useTableMenus, useTouchRegion, isSearchHitKey, isSearchCurMatch, handleDocFindKey,
} from '../tableInteraction';
import { cellText, fullText, objChip, cellCls, MAX_CELL } from '../../utils/tableCellText';

afterEach(() => { vi.useRealTimers(); });

describe('useTableMenus', () => {
  function make() {
    const widths = ref<Record<string, number>>({ a: 100 });
    let closed = 0;
    const t = useTableMenus({
      getColWidth: c => widths.value[c] ?? 160,
      setColWidth: (c, w) => { widths.value = { ...widths.value, [c]: w }; },
      closeCellMenu: () => { closed += 1; },
    });
    return { t, widths, getClosed: () => closed };
  }

  it('列宽键盘微调钳位在 [COL_W_MIN, COL_W_MAX]（与 useColFit 同源）', () => {
    const { t, widths } = make();
    t.nudgeColWidth('a', -10000);
    expect(widths.value.a).toBe(60);
    t.nudgeColWidth('a', 10000);
    expect(widths.value.a).toBe(600);
  });

  it('行展开开合是 Set 拷贝语义（直接 mutate 不触发渲染）', () => {
    const { t } = make();
    t.toggleRowExpand('r1');
    expect(t.expandedRows.value.has('r1')).toBe(true);
    t.toggleRowExpand('r1');
    expect(t.expandedRows.value.has('r1')).toBe(false);
  });

  it('closeCellMenu 委托给调用方（各自内核的 cellMenu 形状不同）', () => {
    const { t, getClosed } = make();
    t.closeCellMenu();
    expect(getClosed()).toBe(1);
  });

  it('列头键盘菜单：ContextMenu / Shift+F10 打开，其它键放行', () => {
    const { t } = make();
    const el = { getBoundingClientRect: () => ({ left: 10, bottom: 20, top: 0, right: 0, width: 0, height: 0 }) };
    const ctx = { key: 'ContextMenu', preventDefault: vi.fn(), currentTarget: el } as any;
    t.onColMenuKey(ctx, 'col');
    expect(ctx.preventDefault).toHaveBeenCalled();
    expect(t.colMenu.value?.col).toBe('col');
  });
});

describe('useTouchRegion', () => {
  it('长按 500ms 设起点；点对角成矩形；第三次前需重新长按', async () => {
    vi.useFakeTimers();
    const region = ref<null | { ri1: number; ri2: number; ci1: number; ci2: number }>(null);
    const t = useTouchRegion(region);
    const ev = { pointerType: 'touch' } as any;
    t.onCellPointerDown(ev, 1, 1);
    expect(t.touchAnchor.value).toBeNull();
    vi.advanceTimersByTime(500);
    expect(t.touchAnchor.value).toEqual({ ri: 1, ci: 1 });
    t.onCellPointerDown(ev, 3, 4);
    expect(region.value).toEqual({ ri1: 1, ri2: 3, ci1: 1, ci2: 4 });
    expect(t.touchAnchor.value).toBeNull();
  });

  it('合成 mousedown 时间窗短路：手势后 700ms 内为真，之后为假', () => {
    vi.useFakeTimers();
    const region = ref<any>(null);
    const t = useTouchRegion(region);
    t.onCellPointerDown({ pointerType: 'touch' } as any, 0, 0);
    expect(t.isSyntheticTouchDown()).toBe(true);
    vi.advanceTimersByTime(800);
    expect(t.isSyntheticTouchDown()).toBe(false);
  });

  it('鼠标指针不进入触屏手势', () => {
    const region = ref<any>(null);
    const t = useTouchRegion(region);
    t.onCellPointerDown({ pointerType: 'mouse' } as any, 2, 2);
    expect(t.isSyntheticTouchDown()).toBe(false);
    expect(t.touchAnchor.value).toBeNull();
  });

  it('clearRegion 清矩形与起点', () => {
    const region = ref<any>({ ri1: 0, ri2: 1, ci1: 0, ci2: 1 });
    const t = useTouchRegion(region);
    t.touchAnchor.value = { ri: 0, ci: 0 };
    t.clearRegion();
    expect(region.value).toBeNull();
    expect(t.touchAnchor.value).toBeNull();
  });
});

describe('search hit / doc find helpers', () => {
  it('isSearchHitKey 键空间 ri:ci', () => {
    const s = new Set(['1:2']);
    expect(isSearchHitKey(s, 1, 2)).toBe(true);
    expect(isSearchHitKey(s, 2, 1)).toBe(false);
  });
  it('isSearchCurMatch 按 1 起游标取当前命中', () => {
    const matches = [{ ri: 5, ci: 1 }, { ri: 6, ci: 3 }];
    expect(isSearchCurMatch(matches, 2, 6, 3)).toBe(true);
    expect(isSearchCurMatch(matches, 2, 5, 1)).toBe(false);
    expect(isSearchCurMatch(matches, 9, 6, 3)).toBe(false);
  });
  it('handleDocFindKey：Ctrl+F 且可见时接管并 openSearch', () => {
    const openSearch = vi.fn();
    const root = document.createElement('div');
    /* offsetParent 在 happy-dom 非布局环境恒 null；用 getter 模拟「表格可见」 */
    Object.defineProperty(root, 'offsetParent', { value: document.body });
    const target = document.createElement('div');
    const e = { ctrlKey: true, metaKey: false, shiftKey: false, altKey: false, key: 'f', target, defaultPrevented: false, preventDefault: vi.fn(), stopPropagation: vi.fn() } as any;
    handleDocFindKey(e, { root, openSearch });
    expect(openSearch).toHaveBeenCalled();
    expect(e.preventDefault).toHaveBeenCalled();
  });
  it('handleDocFindKey：输入框内不接管', () => {
    const openSearch = vi.fn();
    const root = document.createElement('div');
    Object.defineProperty(root, 'offsetParent', { value: document.body });
    const target = document.createElement('input');
    const e = { ctrlKey: true, metaKey: false, shiftKey: false, altKey: false, key: 'f', target, defaultPrevented: false, preventDefault: vi.fn(), stopPropagation: vi.fn() } as any;
    handleDocFindKey(e, { root, openSearch });
    expect(openSearch).not.toHaveBeenCalled();
  });
});

describe('tableCellText', () => {
  it('cellText 截断到 MAX_CELL 加省略号；空值空串', () => {
    expect(cellText(null)).toBe('');
    expect(cellText('abc')).toBe('abc');
    expect(cellText('x'.repeat(200))).toBe('x'.repeat(MAX_CELL) + '…');
  });
  it('fullText 不截断', () => {
    expect(fullText({ a: 1 })).toBe('{"a":1}');
  });
  it('objChip 只折叠非空 plain object', () => {
    expect(objChip([1, 2])).toBeNull();
    expect(objChip({})).toBeNull();
    expect(objChip({ k: 'v', z: 1 })).toEqual({ label: 'k: v', n: 2 });
  });
  it('cellCls 类型语义类', () => {
    expect(cellCls(null)).toBe('j-null');
    expect(cellCls(true)).toBe('j-bool');
    expect(cellCls(3)).toBe('j-num');
    expect(cellCls('s')).toBe('');
  });
});
