/* 列宽适应内容与冻结列样式单源——统一 DataGrid 唯一实现，消除静态偏移与双前缀硬编码。
 * 测量口径：列头名 scrollWidth + 前 200 行数据行（自动跳过 .dg-expand 展开详情行）取最大，
 * 钳位 COL_W_MIN~COL_W_MAX（+16px 内衬）；无布局引擎/空列安全 no-op。 */

export const COL_W_MIN = 60;
export const COL_W_MAX = 600;
export const FROZEN_DEFAULT_W = 180;

export function frozenStyleOf(
  visibleCols: readonly string[],
  colWidths: Record<string, number>,
  col: string,
  freezeN: number,
  basePx: number,
  on: boolean,
): Record<string, string> | undefined {
  const idx = visibleCols.indexOf(col);
  if (!on || idx < 0 || idx >= freezeN) return undefined;
  let left = basePx;
  for (let i = 0; i < idx; i++) left += colWidths[visibleCols[i]] ?? FROZEN_DEFAULT_W;
  const w = colWidths[col] ?? FROZEN_DEFAULT_W;
  return { left: left + 'px', width: w + 'px', maxWidth: w + 'px', minWidth: w + 'px' };
}

export function useColFit(opts: {
  /** 测量根（表格组件根元素） */
  rootEl: () => HTMLElement | null;
  /** 参与适应的列集（当前可见列；fitAll 遍历它） */
  cols: () => string[];
  /** 列头名元素选择器（缺省 '.dg-th-name'） */
  nameSel?: string;
  /** 数据列在 tr.children 中的起始偏移（前置固定列数，支持动态 getter 适配勾选/序号列显隐） */
  cellOffset: number | (() => number);
  /** 列宽写回 */
  setWidth: (col: string, w: number) => void;
}) {
  const nameSel = opts.nameSel ?? '.dg-th-name';
  function fitCol(col: string) {
    const root = opts.rootEl();
    const idx = opts.cols().indexOf(col);
    if (idx < 0 || !root) return;
    const offset = typeof opts.cellOffset === 'function' ? opts.cellOffset() : opts.cellOffset;
    let max = 0;
    const name = typeof CSS !== 'undefined' && CSS.escape ? CSS.escape(col) : col;
    const th = root.querySelector(`thead th[data-col="${name}"] ${nameSel}`) as HTMLElement | null;
    if (th) max = Math.max(max, th.scrollWidth);
    const rows = root.querySelectorAll('tbody tr');
    let scanned = 0;
    for (let ri = 0; ri < rows.length && scanned < 200; ri++) {
      const tr = rows[ri];
      if (!tr || tr.classList?.contains('dg-expand') || tr.classList?.contains('dg-nomatch') || tr.classList?.contains('dg-trunc-row')) continue;
      scanned++;
      const cell = tr.children[offset + idx] as HTMLElement | undefined;
      if (cell) max = Math.max(max, cell.scrollWidth);
    }
    if (!max) return;
    opts.setWidth(col, Math.min(COL_W_MAX, Math.max(COL_W_MIN, max + 16)));
  }
  function fitAll() {
    for (const c of opts.cols()) fitCol(c);
  }
  return { fitCol, fitAll };
}
