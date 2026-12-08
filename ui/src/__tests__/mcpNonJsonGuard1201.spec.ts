/**
 * MCP 自检/试跑的非 JSON 响应防误判（2026-12-01 用户实报）：
 * 生产 es.innodealing.com 根路径部署时 nginx 没有 /mcp 路由，
 * 请求落到静态页 302→HTML；此前 res.json().catch(()=>null) 把 HTML
 * 当空对象，面板显示「自检通过 · 协议 ? · 0 工具」且试运行「成功但无响应」。
 * 本 spec 锁三处：自检 rpcServer、试跑 callServerTool、凭证校验 GET
 * 都必须先读 text 再解析，解析失败要显式报错并带上端点地址。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const panel = readFileSync(join(__dirname, '../components/McpPanel.vue'), 'utf-8');

describe('MCP 面板：非 JSON 响应必须显式失败', () => {
  it('rpcServer 不再用 res.json().catch(() => null) 吞掉解析失败', () => {
    expect(panel).not.toContain("const payload = await res.json().catch(() => null);\n  if (!res.ok) throw new Error(payload?.error?.message || `HTTP ${res.status}`);");
    expect(panel).toContain('端点返回的不是 JSON');
    expect(panel).toContain('const text = await res.text();');
  });

  it('callServerTool 同口径拒绝非 JSON（302→HTML 不得显示为成功）', () => {
    const at = panel.indexOf('async function callServerTool');
    expect(at).toBeGreaterThan(0);
    const body = panel.slice(at, at + 2200);
    expect(body).toContain('端点返回的不是 JSON');
    expect(body).toContain('const rawText = await res.text();');
  });

  it('validateServerToken 的 GET 校验也拒绝非 JSON 后置 valid', () => {
    const at = panel.indexOf('async function validateServerToken');
    expect(at).toBeGreaterThan(0);
    const body = panel.slice(at, at + 2000);
    expect(body).toContain('端点返回的不是 JSON');
  });

  it('请求都声明 Accept: application/json, text/event-stream（Streamable HTTP 协商）', () => {
    /* 自检与试跑两处 POST 必须协商；GET 校验只要 JSON */
    expect((panel.match(/Accept: 'application\/json, text\/event-stream'/g) ?? []).length).toBeGreaterThanOrEqual(2);
  });
});
