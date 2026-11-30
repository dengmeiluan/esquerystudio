import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { get, setHostToken, setToken, setAuthSettled, beginHostHandshake, __resetHostHandshake } from '../api';

/* 1129：iframe 开屏三连 401 的根治锁。
   产线实测：宿主凭证到达前的 /clusters、/cluster/aliases、/cloud/instances 裸发必然 401，
   既刷控制台错误也白烧 RTT。握手门在凭证未到时挂起业务请求，凭证到达或兜底到点放行；
   身份/握手端点（/auth/me、/auth/login、/setup/*）必须直通否则死锁。 */

const calls: { url: string }[] = [];

beforeEach(() => {
  calls.length = 0;
  localStorage.clear();
  __resetHostHandshake();
  setHostToken('');
  setAuthSettled(Promise.resolve());
  vi.stubGlobal('fetch', vi.fn(async (url: string) => {
    calls.push({ url });
    return new Response('{"ok":true}', { status: 200, headers: { 'Content-Type': 'application/json' } });
  }));
});
afterEach(() => { __resetHostHandshake(); vi.unstubAllGlobals(); });

const settle = (ms: number) => new Promise<void>(r => setTimeout(r, ms));

describe('宿主握手门（1129）', () => {
  it('未 begin 时请求直通（独立部署零回归）', async () => {
    await get('/clusters');
    expect(calls).toHaveLength(1);
  });

  it('begin 后业务请求挂起，凭证到达才发出', async () => {
    beginHostHandshake(5000);
    const p = get('/clusters');
    await settle(50);
    expect(calls).toHaveLength(0);
    setHostToken('host-abc');
    await p;
    expect(calls).toHaveLength(1);
  });

  it('凭证未到达则兜底到点放行（不死等）', async () => {
    beginHostHandshake(60);
    const p = get('/clusters');
    await settle(20);
    expect(calls).toHaveLength(0);
    await p;
    expect(calls).toHaveLength(1);
  });

  it('身份/握手豁免端点不等待（否则首探死锁）', async () => {
    beginHostHandshake(5000);
    const p = get('/auth/me');
    await settle(30);
    expect(calls).toHaveLength(1);
    setHostToken('host-abc');
    await p;
  });

  it('开屏三连（clusters/aliases/cloud instances）都被同一道门覆盖', async () => {
    beginHostHandshake(5000);
    const ps = [get('/clusters'), get('/cluster/aliases'), get('/cloud/instances?refresh=false')];
    await settle(50);
    expect(calls).toHaveLength(0);
    setHostToken('host-abc');
    await Promise.all(ps);
    expect(calls.map(c => c.url).map(u => u.replace(/^.*\/internal\/es\/index/, '')))
      .toEqual(['/clusters', '/cluster/aliases', '/cloud/instances?refresh=false']);
  });

  it('已有内置凭证时 begin 不设门（被无关壳页套嵌的独立部署不白等）', async () => {
    setToken('inner-token');
    beginHostHandshake(5000);
    await get('/clusters');
    expect(calls).toHaveLength(1);
  });

  it('门一旦放行，后续请求不再等待', async () => {
    beginHostHandshake(40);
    await settle(70);
    await get('/clusters');
    await get('/cluster/aliases');
    expect(calls).toHaveLength(2);
  });
});
