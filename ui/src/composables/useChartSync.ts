import { reactive } from 'vue';

export interface ChartSyncState {
  sourceId: string;
  t: number | null;
  frac: number | null;
}

/* 跨图联动十字线单源状态（按 syncGroup 隔离）：
   同一大屏/监控面板内多张 HistoryChart 共享悬停时间点，悬停任一图时其余兄弟图同步标线与贴线圆点。 */
const groups = reactive<Record<string, ChartSyncState>>({});

function ensure(group: string): ChartSyncState {
  if (!groups[group]) {
    groups[group] = { sourceId: '', t: null, frac: null };
  }
  return groups[group];
}

export function setChartSync(group: string, sourceId: string, t: number | null, frac: number | null): void {
  if (!group) return;
  const g = ensure(group);
  g.sourceId = sourceId;
  g.t = t;
  g.frac = frac;
}

export function clearChartSync(group: string, sourceId: string): void {
  if (!group) return;
  const g = groups[group];
  if (!g || g.sourceId !== sourceId) return;
  g.sourceId = '';
  g.t = null;
  g.frac = null;
}

export function getChartSync(group: string | undefined): ChartSyncState | null {
  if (!group) return null;
  return ensure(group);
}
