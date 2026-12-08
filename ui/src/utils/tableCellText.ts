/* 结果网格单元格格式化单源（RT/QRT 共用）——
 两个内核此前各写一份渲染链的显示口径：空对象折叠 chip、值截断、类型语义类。
 这几个是纯函数、无组件状态，抽到此处后「看到的表格」两端同口径同上限。

 不放进 ResultTable/QueryResultTable 各自的 scoped 脚本：那不是「一套代码」——
 一个改上限、一个没改，就又是「换个页面截断长度不一样」。 */

/** 单元格值统一截断上限（RT/QRT 同值；超长仍可单击展开或看完整值弹层）。 */
export const MAX_CELL = 160;

/**
 * 值 → 显示串（对象 JSON 串化后截断）。
 * null/undefined 返回空串（由单元格渲染层决定占位符 Ø）。
 */
export function cellText(v: unknown, max = MAX_CELL): string {
  if (v === null || v === undefined) return '';
  const s = typeof v === 'object' ? JSON.stringify(v) : String(v);
  return s.length > max ? s.slice(0, max) + '…' : s;
}

/**
 * 完整值（不截断）串化——v-tip / 复制 / 抽屉全文同源。
 */
export function fullText(v: unknown): string {
  if (v === null || v === undefined) return '';
  return typeof v === 'object' ? JSON.stringify(v) : String(v);
}

/**
 * 长 JSON 对象折叠预览（plain object）——首键短预览 + `{…}N 键` chip 形态。
 * 数组 / 空对象 / 非对象不折叠（返回 null，渲染层回落截断串）。
 */
export function objChip(v: unknown): { label: string; n: number } | null {
  if (!v || typeof v !== 'object' || Array.isArray(v)) return null;
  const keys = Object.keys(v as Record<string, unknown>);
  if (!keys.length) return null;
  const f = (v as Record<string, unknown>)[keys[0]];
  const fs = f == null ? '' : typeof f === 'object' ? JSON.stringify(f) : String(f);
  const preview = fs.length > 24 ? fs.slice(0, 24) + '…' : fs;
  return { label: keys[0] + ': ' + preview, n: keys.length };
}

/**
 * 值 → 语法语义类（JSON 视图四色的单元格版：null/bool/number）。
 * 供 tr class 与单元格底色分档共用。
 */
export function cellCls(v: unknown): string {
  if (v === null || v === undefined) return 'j-null';
  if (typeof v === 'boolean') return 'j-bool';
  if (typeof v === 'number') return 'j-num';
  return '';
}
