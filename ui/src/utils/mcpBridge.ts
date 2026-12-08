import { MCP_GROUP_ACTIONS, MCP_GROUP_DESCRIPTIONS } from '../platform/browserMcp';
import { writeStoredRaw, removeStoredRaw } from './safeJson';

const MCP_PREFILL_KEY = 'esquerystudio.mcp.prefill';

export interface McpWorkbenchRoute {
  path: string;
  query?: Record<string, string>;
  label: string;
}

export interface McpPrefillPayload {
  tool: string;
  group: string;
  action: string;
  args: Record<string, any>;
}

const LEGACY_TO_QUALIFIED = new Map<string, { group: string; action: string }>();
for (const [group, actions] of Object.entries(MCP_GROUP_ACTIONS)) {
  for (const [action, legacy] of Object.entries(actions)) {
    LEGACY_TO_QUALIFIED.set(legacy, { group, action });
  }
}

function parseToolParts(rawTool: string): { group: string; action: string; legacy: string } | null {
  const raw = String(rawTool || '').trim();
  if (!raw) return null;
  if (raw.includes(':')) {
    const [group, action] = raw.split(':', 2);
    const legacy = MCP_GROUP_ACTIONS[group]?.[action];
    if (legacy) return { group, action, legacy };
    if (MCP_GROUP_ACTIONS[group]) return { group, action: action || '', legacy: '' };
  }
  const hit = LEGACY_TO_QUALIFIED.get(raw);
  if (hit) return { group: hit.group, action: hit.action, legacy: raw };
  if (MCP_GROUP_ACTIONS[raw]) {
    const first = Object.entries(MCP_GROUP_ACTIONS[raw])[0];
    return { group: raw, action: first?.[0] || '', legacy: first?.[1] || '' };
  }
  return null;
}

/** 将 group:action / 组名 / 内部实现名统一解析为 McpPanel.selectTool 可消费的实现名。 */
export function resolveMcpLegacyTool(rawTool: string): string {
  return parseToolParts(rawTool)?.legacy || '';
}

/**
 * 反向闭环：将任意 MCP 工具（组:action 或内部名）映射到最精确的控制台工作台路由，
 * 供 MCP 审计与安全中心审计详情一键直达对应页面核对/复现。
 */
export function routeForMcpTool(
  rawTool: string,
  opts?: { index?: string; connection?: string },
): McpWorkbenchRoute | null {
  const parts = parseToolParts(rawTool);
  if (!parts) return null;
  const { group, action } = parts;
  const idx = opts?.index?.trim();

  switch (group) {
    case 'es_search':
      if (action.startsWith('pit_') || action.startsWith('scroll_')) {
        return { path: '/search', query: { mode: 'pit', ...(idx ? { idx } : {}) }, label: 'PIT / Scroll 深分页' };
      }
      if (action === 'explain' || action === 'rank_eval') {
        return { path: '/score-explain', label: '相关性打分解释' };
      }
      if (action === 'search_template' || action === 'render_template') {
        return { path: '/search-templates', label: '搜索模板' };
      }
      return { path: '/search', query: { mode: 'dsl', ...(idx ? { idx } : {}) }, label: 'DSL 查询工作台' };
    case 'es_sql':
      return { path: '/search', query: { mode: 'sql', ...(idx ? { idx } : {}) }, label: action === 'esql' ? 'ES|QL 控制台' : 'SQL 控制台' };
    case 'es_documents':
      return { path: '/browser', query: idx ? { idx } : undefined, label: '数据浏览器' };
    case 'es_indices':
      if (action === 'mapping' || action === 'put_mapping') return { path: '/mapping', label: 'Mapping 结构' };
      if (action === 'aliases' || action === 'alias') return { path: '/aliases', query: idx ? { idx } : undefined, label: '别名管理' };
      if (action === 'settings' || action === 'update_settings' || action === 'settings_defaults') return { path: '/index-settings', label: '索引设置' };
      if (action === 'config_validate') return { path: '/config-validator', label: '配置质量校验' };
      if (action === 'config_drift') return { path: '/config-drift', label: '配置漂移核对' };
      return { path: '/indices', label: '索引工作区' };
    case 'es_data_streams':
    case 'es_templates':
      return { path: '/templates', label: '模板与数据流' };
    case 'es_analysis':
      if (action === 'synonyms_upsert') return { path: '/synonyms', label: '同义词管理' };
      if (action === 'settings' || action === 'update_settings') return { path: '/analysis-settings', label: '分词器配置' };
      return { path: '/analyze', label: '分词调试' };
    case 'es_cluster':
      if (action === 'cat_shards' || action === 'cat_allocation' || action === 'allocation_explain' || action === 'shard_stores' || action === 'reroute') {
        return { path: '/topology', label: '分布式分片拓扑' };
      }
      if (action === 'pending_tasks' || action === 'tasks' || action === 'task_detail' || action === 'task_cancel') return { path: '/tasks', label: 'ES 任务管理' };
      if (action === 'remote_clusters') return { path: '/remote-clusters', label: '跨集群远程配置' };
      if (action === 'plugins') return { path: '/plugins', label: '集群插件' };
      if (action === 'settings' || action === 'update_settings') return { path: '/cluster-settings', label: '集群设置' };
      if (action === 'ops_audit') return { path: '/security', label: '安全与审计中心' };
      if (action === 'capabilities') return { path: '/overview', label: '集群能力总览' };
      return { path: '/live', label: '实时监控大屏' };
    case 'es_batch':
      if (action === 'reindex_preview') return { path: '/reindex-preview', label: 'Reindex 预览' };
      if (action === 'reindex') return { path: '/reindex-advanced', label: '高级 Reindex' };
      return { path: '/update-by-query', label: '批量更新/删除' };
    case 'es_transforms':
      return { path: '/lifecycle', label: '数据生命周期' };
    case 'es_snapshots':
      return { path: '/snapshots', label: '快照与恢复' };
    case 'es_lifecycle':
      if (action.startsWith('slm_')) return { path: '/slm', label: 'SLM 快照策略' };
      return { path: '/ilm', label: 'ILM 生命周期' };
    case 'es_automation':
      if (action.startsWith('script')) return { path: '/painless-lab', label: 'Painless 脚本台' };
      if (action.startsWith('watch')) return { path: '/watcher', label: 'Watcher 告警' };
      return { path: '/devtools', label: 'DevTools' };
    case 'es_adhoc_rebuild':
      return { path: '/adhoc-rebuild', label: '托管重建' };
    case 'es_xmigrate':
      return { path: '/xmigrate', label: '跨集群迁移' };
    case 'cloud':
      return { path: '/cloud', label: '云监控工作台' };
    case 'es_connections':
      return { path: '/overview', label: '集群总览' };
    case 'es_rest':
      return { path: '/devtools', label: 'DevTools' };
    default:
      return { path: '/mcp', query: { tab: 'tools' }, label: 'MCP 控制台' };
  }
}

/** 生成标准 MCP JSON-RPC 2.0 `tools/call` 调用片段（组 + action 形态，供复制或交给 AI Agent）。 */
export function buildMcpCallSnippet(group: string, action: string, args: Record<string, any> = {}): string {
  const cleanedArgs: Record<string, any> = { action };
  for (const [k, v] of Object.entries(args || {})) {
    if (v !== undefined && v !== null && v !== '') cleanedArgs[k] = v;
  }
  return JSON.stringify({
    jsonrpc: '2.0',
    id: 1,
    method: 'tools/call',
    params: {
      name: group,
      arguments: cleanedArgs,
    },
  }, null, 2);
}

/** 正向闭环：把当前页面上下文（DSL/SQL/ES|QL/REST/索引/云实例）写入预填槽并跳转 MCP 工具目录试跑。 */
export function openInMcpWorkbench(
  router: { push: (to: any) => any } | null | undefined,
  group: string,
  action: string,
  args: Record<string, any> = {},
): boolean {
  const legacy = MCP_GROUP_ACTIONS[group]?.[action] || '';
  if (!legacy) return false;
  const cleanedArgs: Record<string, any> = {};
  for (const [k, v] of Object.entries(args || {})) {
    if (v !== undefined && v !== null && v !== '') cleanedArgs[k] = v;
  }
  const payload: McpPrefillPayload = { tool: legacy, group, action, args: cleanedArgs };
  writeStoredRaw(sessionStorage, MCP_PREFILL_KEY, JSON.stringify(payload));
  if (router) {
    void router.push({ path: '/mcp', query: { tab: 'tools', tool: `${group}:${action}` } });
  }
  return true;
}

export interface McpGroupLaunchSpec {
  group: string;
  defaultAction: string;
  actionCount: number;
  description: string;
  workbenchLabel: string;
  usesIndex: boolean;
}

const INDEX_SCOPED_GROUPS = new Set([
  'es_search', 'es_sql', 'es_documents', 'es_indices', 'es_analysis', 'es_batch', 'es_adhoc_rebuild',
]);

/** 全量 18 个 MCP 工具组一键启动元数据（由 MCP_GROUP_ACTIONS 单源派生，供命令面板与工作台直达共用）。 */
export const MCP_GROUP_LAUNCH_SPECS: McpGroupLaunchSpec[] = Object.entries(MCP_GROUP_ACTIONS).map(([group, actions]) => {
  const keys = Object.keys(actions);
  const preferred =
    group === 'es_search' ? 'search'
      : group === 'es_sql' ? 'query'
        : group === 'es_cluster' ? 'health'
          : group === 'es_indices' ? 'stats'
            : group === 'es_documents' ? 'search'
              : group === 'es_rest' ? 'call'
                : group === 'cloud' ? 'instances'
                  : (keys[0] || '');
  const defaultAction = actions[preferred] ? preferred : (keys[0] || '');
  const route = routeForMcpTool(`${group}:${defaultAction}`);
  return {
    group,
    defaultAction,
    actionCount: keys.length,
    description: MCP_GROUP_DESCRIPTIONS[group] || group,
    workbenchLabel: route?.label || 'MCP 控制台',
    usesIndex: INDEX_SCOPED_GROUPS.has(group),
  };
});

/** 消费一次页面跳入的 MCP 工具预填载荷（读后即焚，避免刷新重放）。 */
export function consumeMcpPrefill(): McpPrefillPayload | null {
  try {
    const raw = sessionStorage.getItem(MCP_PREFILL_KEY);
    if (!raw) return null;
    removeStoredRaw(sessionStorage, MCP_PREFILL_KEY);
    const parsed = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object' || !parsed.tool) return null;
    return parsed as McpPrefillPayload;
  } catch {
    return null;
  }
}
