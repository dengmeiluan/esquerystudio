import { writeStoredRaw } from './safeJson';

export interface DslWorksheet {
  id: string;
  title: string;
  dsl: string;
  lastTotal?: number | null;
  lastTook?: number | null;
}

export const MAX_DSL_WORKSHEETS = 8;

const STORAGE_PREFIX = 'esquerystudio.dsl.sheets:';

function storageKey(scopeKey: string): string {
  return STORAGE_PREFIX + (scopeKey || 'host');
}

function makeDefaultSheet(dsl: string, index = 1): DslWorksheet {
  return {
    id: `ws-${Date.now().toString(36)}-${index}`,
    title: `查询 ${index}`,
    dsl,
    lastTotal: null,
    lastTook: null,
  };
}

/** 读取当前目标环境的 DSL 多草稿页签列表（至少返回 1 个兜底页签）。 */
export function loadDslWorksheets(scopeKey: string, fallbackDsl: string): DslWorksheet[] {
  try {
    const raw = localStorage.getItem(storageKey(scopeKey));
    if (!raw) return [makeDefaultSheet(fallbackDsl, 1)];
    const parsed = JSON.parse(raw);
    if (!Array.isArray(parsed) || !parsed.length) return [makeDefaultSheet(fallbackDsl, 1)];
    const valid: DslWorksheet[] = [];
    for (const item of parsed.slice(0, MAX_DSL_WORKSHEETS)) {
      if (!item || typeof item !== 'object') continue;
      const id = String((item as any).id || '').trim();
      const title = String((item as any).title || '').trim();
      const dsl = typeof (item as any).dsl === 'string' ? (item as any).dsl : fallbackDsl;
      if (!id) continue;
      valid.push({
        id,
        title: title || `查询 ${valid.length + 1}`,
        dsl,
        lastTotal: typeof (item as any).lastTotal === 'number' ? (item as any).lastTotal : null,
        lastTook: typeof (item as any).lastTook === 'number' ? (item as any).lastTook : null,
      });
    }
    return valid.length ? valid : [makeDefaultSheet(fallbackDsl, 1)];
  } catch {
    return [makeDefaultSheet(fallbackDsl, 1)];
  }
}

/** 持久化当前目标环境的 DSL 多草稿页签列表（最多保留 8 个）。 */
export function saveDslWorksheets(scopeKey: string, sheets: DslWorksheet[]): void {
  const trimmed = sheets.slice(0, MAX_DSL_WORKSHEETS).map(s => ({
    id: s.id,
    title: s.title,
    dsl: s.dsl,
    lastTotal: s.lastTotal ?? null,
    lastTook: s.lastTook ?? null,
  }));
  writeStoredRaw(localStorage, storageKey(scopeKey), JSON.stringify(trimmed));
}

/** 创建下一个新草稿页签（支持空白新建或基于现有页签克隆），并确保名称不与既有页签冲突。 */
export function createNextWorksheet(
  sheets: DslWorksheet[],
  seedDsl: string,
  cloneFromTitle?: string,
): DslWorksheet {
  const existingTitles = new Set(sheets.map(s => s.title));
  let title = '';
  if (cloneFromTitle) {
    const base = cloneFromTitle.replace(/\s*副本(\d+)?$/, '').trim() || '查询';
    title = `${base} 副本`;
    let n = 2;
    while (existingTitles.has(title)) {
      title = `${base} 副本${n}`;
      n += 1;
    }
  } else {
    let idx = sheets.length + 1;
    while (existingTitles.has(`查询 ${idx}`)) idx += 1;
    title = `查询 ${idx}`;
  }
  const uniq = `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 6)}`;
  return {
    id: `ws-${uniq}`,
    title,
    dsl: seedDsl,
    lastTotal: null,
    lastTook: null,
  };
}

/** 格式化页签上最近一次执行的轻量摘要（命中条数 · 耗时 ms）。 */
export function formatWorksheetBadge(sheet: Pick<DslWorksheet, 'lastTotal' | 'lastTook'>): string {
  if (typeof sheet.lastTotal !== 'number' || !Number.isFinite(sheet.lastTotal)) return '';
  const total = sheet.lastTotal >= 10000
    ? `${(sheet.lastTotal / 1000).toFixed(1)}k`
    : String(sheet.lastTotal);
  if (typeof sheet.lastTook === 'number' && Number.isFinite(sheet.lastTook)) {
    return `${total} · ${sheet.lastTook}ms`;
  }
  return total;
}
