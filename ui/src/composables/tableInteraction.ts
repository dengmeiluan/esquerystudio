/* 表格网格交互单源（RT/QRT 双内核共用）——
 这些动作逐字相同，此前在两个内核里各写一份：右键菜单开合（文档级点外关闭 / Esc 关闭 /
 视口菜单定位）、列头菜单键盘可达（ContextMenu / Shift+F10）、列宽键盘微调、行展开
 开合树（Set 拷贝语义）。行为差异只在调用方持有的 ref 与数据源，故全部以参数注入。

 为什么单源：同一套「表格操作」在两个结果网格里各维护一份，任何一次修正（坐标偏移、
 键位放行、钳位口径）都得改两处，改漏一处就是「换个页面手感不一样」。 */

import { ref, onBeforeUnmount, type Ref } from 'vue';
import { COL_W_MAX, COL_W_MIN } from './useColFit';

/** 单元格/列头/工具行右键菜单坐标（共用形状）。 */
export type MenuAnchor = { x: number; y: number };
export type ColMenuAnchor = { x: number; y: number; col: string };

/**
 * 文档级「点外关闭 + Esc 关闭」注册器（可带多个菜单）。
 * 返回 close()（一次性关掉所有登记的菜单）与手动解绑；挂载即绑，卸载自动解绑。
 */
export function useDocMenuDismiss(close: () => void) {
  function onDocClick(e: Event) {
    if (!(e.target as HTMLElement | null)?.closest('.menu-wrap')) close();
  }
  function onDocEsc(e: KeyboardEvent) { if (e.key === 'Escape') close(); }
  document.addEventListener('click', onDocClick);
  document.addEventListener('keydown', onDocEsc);
  onBeforeUnmount(() => {
    document.removeEventListener('click', onDocClick);
    document.removeEventListener('keydown', onDocEsc);
  });
  return { onDocClick, onDocEsc };
}

/**
 * 列头/单元格/工具行右键菜单锚点 + 列头菜单键盘可达。
 * openBar/openCell/openCol/toggleRowExpand 与数据无关，纯坐标与开合语义。
 */
export function useTableMenus(opts: {
  /** 列宽写回（nudgeColWidth 钳位区间与 useColFit 同源） */
  setColWidth: (col: string, w: number) => void;
  /** 当前列宽读数（键盘微调基点；缺省 160 与两内核同口径） */
  getColWidth: (col: string) => number;
  /** 单元格菜单关闭——内核自有 cellMenu 形状（RT 挂 hit、QRT 挂 ri/ci），故由调用方清 */
  closeCellMenu: () => void;
}) {
  const barMenu = ref<MenuAnchor | null>(null);
  const colMenu = ref<ColMenuAnchor | null>(null);
  const expandedRows = ref<Set<string>>(new Set());

  /** 工具行右键（鼠标右键与菜单键共用同一坐标入口） */
  function openBarMenu(e: { clientX: number; clientY: number }) {
    barMenu.value = { x: e.clientX, y: e.clientY };
  }
  function openColMenu(e: MouseEvent, col: string) {
    colMenu.value = { x: e.clientX, y: e.clientY, col };
  }
  /* 列头键盘菜单（键盘可达闭环）——ContextMenu 键 / Shift+F10 打开列管理，
     enter/space 排序快捷键在本函数里直接放行 */
  function onColMenuKey(e: KeyboardEvent, col: string) {
    if (e.key !== 'ContextMenu' && !(e.key === 'F10' && e.shiftKey)) return;
    e.preventDefault();
    const r = (e.currentTarget as HTMLElement).getBoundingClientRect();
    colMenu.value = { x: r.left + 8, y: r.bottom + 4, col };
  }
  /* 行展开开合（Set 拷贝语义——直接 mutate 原 Set 不触发渲染） */
  function toggleRowExpand(k: string) {
    const n = new Set(expandedRows.value);
    if (n.has(k)) n.delete(k); else n.add(k);
    expandedRows.value = n;
  }
  /* 列宽键盘微调（←/→ 每击 ±32px，与 useColFit.COL_W_MIN/MAX 同源钳位） */
  function nudgeColWidth(col: string, delta: number) {
    const cur = opts.getColWidth(col) ?? 160;
    opts.setColWidth(col, Math.min(COL_W_MAX, Math.max(COL_W_MIN, cur + delta)));
  }
  return {
    barMenu, colMenu, expandedRows,
    openBarMenu, openColMenu, onColMenuKey, toggleRowExpand, nudgeColWidth,
    closeCellMenu: opts.closeCellMenu,
  };
}

/** 框选矩形 + 触屏长按起点（RT/QRT 同形状，状态由本件持有，内核只消费）。 */
export type RegionRect = { ri1: number; ri2: number; ci1: number; ci2: number };

/**
 * 触屏两击框选手势单源（RT/QRT 同一实现）。
 * 长按 500ms 设起点 → 点对角成矩形；同一手势时间窗内短路触屏 tap 合成的 mousedown
 * （否则它会把刚建好的矩形立刻清空）。状态（region/touchAnchor/手势时间戳）全部住本件，
 * 内核只读 region/touchAnchor 渲染色块与浮条，不再各自持有一套 let 变量。
 */
export function useTouchRegion(region: Ref<RegionRect | null>) {
  const touchAnchor = ref<{ ri: number; ci: number } | null>(null);
  let touchTimer: ReturnType<typeof setTimeout> | null = null;
  let lastPointerWasTouch = false;
  let touchStamp = 0;

  /** 触屏 tap 合成的 mousedown 是否应被短路（同一手势窗口内） */
  function isSyntheticTouchDown(): boolean {
    return lastPointerWasTouch && Date.now() - touchStamp < 700;
  }
  function cancelTouchTimer() {
    if (touchTimer) { clearTimeout(touchTimer); touchTimer = null; }
  }
  function onCellPointerDown(e: PointerEvent, ri: number, ci: number) {
    if (e.pointerType !== 'touch') return;
    lastPointerWasTouch = true;
    touchStamp = Date.now();
    cancelTouchTimer();
    /* 已有起点：这一下就是第二个角 */
    if (touchAnchor.value) {
      const a = touchAnchor.value;
      region.value = {
        ri1: Math.min(a.ri, ri), ri2: Math.max(a.ri, ri),
        ci1: Math.min(a.ci, ci), ci2: Math.max(a.ci, ci),
      };
      touchAnchor.value = null;
      return;
    }
    touchTimer = setTimeout(() => {
      touchAnchor.value = { ri, ci };
      touchTimer = null;
    }, 500);
  }
  function onCellPointerUp() {
    if (touchTimer) cancelTouchTimer();
  }
  function clearRegion() { region.value = null; touchAnchor.value = null; cancelTouchTimer(); }
  return {
    touchAnchor,
    isSyntheticTouchDown, cancelTouchTimer,
    onCellPointerDown, onCellPointerUp, clearRegion,
  };
}

/* ── 结果内查找（Ctrl+F）命中判定 —— 纯函数，两内核查表键空间同为 `ri:ci` ── */
export function isSearchHitKey(matchSet: Set<string>, ri: number, ci: number): boolean {
  return matchSet.has(ri + ':' + ci);
}
export function isSearchCurMatch(
  matches: ReadonlyArray<{ ri: number; ci: number }>, cur: number, ri: number, ci: number,
): boolean {
  const m = matches[cur - 1];
  return !!m && m.ri === ri && m.ci === ci;
}

/**
 * Ctrl/Cmd+F 结果内查找的文档级键盘接管单源。
 * 输入框/可编辑区/ Monaco 内不接管；表格不可见（display:none / KeepAlive 未挂载）不接管；
 * 已被更早监听者接管的（defaultPrevented）不重复接管。
 */
export function handleDocFindKey(
  e: KeyboardEvent,
  opts: { root: HTMLElement | null; openSearch: () => void },
): void {
  if (!(e.ctrlKey || e.metaKey) || e.shiftKey || e.altKey) return;
  if (e.key.toLowerCase() !== 'f') return;
  if (e.defaultPrevented) return;
  const t = e.target as HTMLElement | null;
  /* Document/Window 作为 target（文档级派发）时无 closest/tagName 语义，按非输入态处理 */
  const isEditable = !!t && typeof (t as any).closest === 'function'
    && (t.tagName === 'INPUT' || t.tagName === 'TEXTAREA' || t.tagName === 'SELECT' || t.isContentEditable || t.closest('.monaco-editor'));
  if (isEditable) return;
  const root = opts.root;
  if (!root || root.offsetParent === null) return;
  e.preventDefault();
  e.stopPropagation();
  void opts.openSearch();
}
