import { describe, it, expect, beforeEach, vi } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { MCP_GROUP_ACTIONS } from '../platform/browserMcp';
import {
  MCP_GROUP_LAUNCH_SPECS,
  resolveMcpLegacyTool,
  routeForMcpTool,
  buildMcpCallSnippet,
  openInMcpWorkbench,
  consumeMcpPrefill,
} from '../utils/mcpBridge';

beforeEach(() => {
  sessionStorage.clear();
});

describe('Step 9：页面 ↔ MCP 双向闭环桥接（mcpBridge 单源）', () => {
  it('resolveMcpLegacyTool 同时解析 group:action 与 legacy 实现名', () => {
    expect(resolveMcpLegacyTool('es_search:search')).toBe('es_search');
    expect(resolveMcpLegacyTool('es_sql:esql')).toBe('es_esql');
    expect(resolveMcpLegacyTool('es_cluster:capabilities')).toBe('es_cluster_capabilities');
    expect(resolveMcpLegacyTool('es_rest:call')).toBe('es_rest');
    expect(resolveMcpLegacyTool('cloud:insights')).toBe('cloud_insights');
    expect(resolveMcpLegacyTool('es_get_mapping')).toBe('es_get_mapping');
    expect(resolveMcpLegacyTool('unknown_xyz')).toBe('');
  });

  it('routeForMcpTool 覆盖全部 18 组 MCP 工具并精确映射到对应控制台页面', () => {
    expect(routeForMcpTool('es_search:search')).toMatchObject({ path: '/search', query: { mode: 'dsl' } });
    expect(routeForMcpTool('es_search:pit_open')).toMatchObject({ path: '/search', query: { mode: 'pit' } });
    expect(routeForMcpTool('es_sql:esql')).toMatchObject({ path: '/search', query: { mode: 'sql' } });
    expect(routeForMcpTool('es_indices:mapping')).toMatchObject({ path: '/mapping' });
    expect(routeForMcpTool('es_indices:aliases')).toMatchObject({ path: '/aliases' });
    expect(routeForMcpTool('es_cluster:cat_shards')).toMatchObject({ path: '/topology' });
    expect(routeForMcpTool('es_cluster:health')).toMatchObject({ path: '/live' });
    expect(routeForMcpTool('es_cluster:ops_audit')).toMatchObject({ path: '/security' });
    expect(routeForMcpTool('es_xmigrate:smart_sync')).toMatchObject({ path: '/xmigrate' });
    expect(routeForMcpTool('es_adhoc_rebuild:prepare')).toMatchObject({ path: '/adhoc-rebuild' });
    expect(routeForMcpTool('cloud:insights')).toMatchObject({ path: '/cloud' });
    expect(routeForMcpTool('es_rest:call')).toMatchObject({ path: '/devtools' });
    for (const [group, actions] of Object.entries(MCP_GROUP_ACTIONS)) {
      const firstAction = Object.keys(actions)[0];
      const r = routeForMcpTool(`${group}:${firstAction}`);
      expect(r, `组 ${group}:${firstAction} 必须有控制台路由`).toBeTruthy();
      expect(r!.path.startsWith('/')).toBe(true);
    }
  });

  it('buildMcpCallSnippet 产出标准 JSON-RPC 2.0 tools/call 片段并过滤空字段', () => {
    const snippet = buildMcpCallSnippet('es_search', 'search', {
      index: 'orders',
      body: { size: 5 },
      connection: '',
    });
    const parsed = JSON.parse(snippet);
    expect(parsed.jsonrpc).toBe('2.0');
    expect(parsed.method).toBe('tools/call');
    expect(parsed.params.name).toBe('es_search');
    expect(parsed.params.arguments).toEqual({ action: 'search', index: 'orders', body: { size: 5 } });
  });

  it('openInMcpWorkbench 写入一次性 sessionStorage 预填并跳转 /mcp?tab=tools', () => {
    const push = vi.fn();
    const ok = openInMcpWorkbench({ push }, 'es_sql', 'esql', { query: 'FROM logs | LIMIT 10' });
    expect(ok).toBe(true);
    expect(push).toHaveBeenCalledWith({ path: '/mcp', query: { tab: 'tools', tool: 'es_sql:esql' } });

    const consumed = consumeMcpPrefill();
    expect(consumed).toEqual({
      tool: 'es_esql',
      group: 'es_sql',
      action: 'esql',
      args: { query: 'FROM logs | LIMIT 10' },
    });
    /* 读后即焚，刷新不重放 */
    expect(consumeMcpPrefill()).toBeNull();
  });

  it('Wave 3：MCP_GROUP_LAUNCH_SPECS 覆盖全部 18 组并接入命令面板与核心工作台', () => {
    expect(MCP_GROUP_LAUNCH_SPECS).toHaveLength(18);
    expect(MCP_GROUP_LAUNCH_SPECS.every(s => s.actionCount > 0 && !!s.defaultAction)).toBe(true);
    const totalActions = MCP_GROUP_LAUNCH_SPECS.reduce((acc, s) => acc + s.actionCount, 0);
    expect(totalActions).toBe(184);

    const read = (p: string) => readFileSync(join(__dirname, '..', p), 'utf8');
    expect(read('components/CmdPalette.vue')).toContain('MCP_GROUP_LAUNCH_SPECS');
    expect(read('views/OverviewView.vue')).toContain('openCapsInMcp');
    expect(read('views/IndexHubView.vue')).toContain('openCurInMcp');
    expect(read('views/BrowserView.vue')).toContain('openBrowserInMcp');
    expect(read('views/LiveDashboardView.vue')).toContain('openLiveInMcp');
  });
});
