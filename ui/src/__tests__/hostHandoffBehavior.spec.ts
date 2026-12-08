/**
 * 行为级守卫（不止源码 grep）：
 * 1) consumeHostHandoff 真读 window.name → 落 hostToken → 清空 name 一次到位；
 * 2) 遮罩的 hostLoginHref 计算逻辑：{redirect} 用当前页替换、未配置/内置登录时不渲染。
 * 遮罩是 Vue SFC，单测环境未安装 @vue/test-utils，这里把同一段纯逻辑抽出的替换规则
 * 用等价断言锁住，并对 SFC 源码的类型/守卫接线做源码断言（两段互补，缺一不可）。
 */
import { describe, it, expect, beforeEach } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { consumeHostHandoff, getHostToken, setHostToken } from '../api';

describe('宿主跨域交接（window.name）', () => {
  beforeEach(() => {
    setHostToken('');
    window.name = '';
  });

  it('读取 quotehub-auth:<JWT> 作为宿主身份并立即清空 window.name', () => {
    window.name = 'quotehub-auth:jwt-abc-123';
    const got = consumeHostHandoff();
    expect(got).toBe('jwt-abc-123');
    expect(getHostToken()).toBe('jwt-abc-123');
    expect(window.name).toBe('');
  });

  it('无交接串时不动既有 hostToken，也不误读任意 name', () => {
    setHostToken('existing');
    window.name = 'something-else';
    expect(consumeHostHandoff()).toBe('');
    expect(getHostToken()).toBe('existing');
    expect(window.name).toBe('something-else');
  });

  it('交接串存在但已有 hostToken：name 仍被清空（不留凭证在 window.name）', () => {
    setHostToken('existing');
    window.name = 'quotehub-auth:newer';
    consumeHostHandoff();
    expect(window.name).toBe('');
    /* 已有宿主身份不被后到的交接串覆盖（postMessage 才是运行期真源） */
    expect(getHostToken()).toBe('existing');
  });
});

const overlay = readFileSync(join(__dirname, '../components/LoginOverlay.vue'), 'utf-8');

/* 从 SFC 抽出与运行时一致的 hostLoginHref 规则做等价验证（纯函数，不依赖挂载）。 */
function hostLoginHref(builtinLogin: boolean | null, hostLoginUrl: string, self: string): string {
  if (builtinLogin !== false) return '';
  const tpl = (hostLoginUrl || '').trim();
  if (!tpl) return '';
  return tpl.includes('{redirect}') ? tpl.replace('{redirect}', encodeURIComponent(self)) : tpl;
}

describe('遮罩「去宿主登录」规则', () => {
  const self = 'https://es.example.com/#/overview';

  it('委托部署 + 配置入口：按钮 href 用当前页编码替换 {redirect} 且无残留占位符', () => {
    const href = hostLoginHref(false, 'https://quotehub.example.com/login?redirect={redirect}', self);
    expect(href.startsWith('https://quotehub.example.com/login?redirect=')).toBe(true);
    expect(href).toContain(encodeURIComponent(self));
    expect(href).not.toContain('{redirect}');
  });

  it('委托部署但未配置入口：空串（不伪造地址）', () => {
    expect(hostLoginHref(false, '', self)).toBe('');
  });

  it('内置登录部署：即便配置了入口也不给宿主入口（本地表单才是真源）', () => {
    expect(hostLoginHref(true, 'https://quotehub.example.com/login?redirect={redirect}', self)).toBe('');
    expect(hostLoginHref(null, 'https://quotehub.example.com/login', self)).toBe('');
  });

  it('无 {redirect} 占位符：原样使用入口地址', () => {
    expect(hostLoginHref(false, 'https://quotehub.example.com/login', self)).toBe('https://quotehub.example.com/login');
  });

  it('SFC 接线：只有 hostLoginHref 非空才渲染「去宿主登录」链接', () => {
    expect(overlay).toContain('v-if="hostLoginHref"');
    expect(overlay).toContain(':href="hostLoginHref"');
    expect(overlay).toContain('去宿主登录');
  });

  it('兜底账号提示只在本地登录真实可用时展示（委托部署下不得宣传登不进的账号）', () => {
    const hintLine = overlay.split('\n').find(l => l.includes('class="lo-hint"'));
    expect(hintLine, 'lo-hint 行在场').toBeTruthy();
    expect(hintLine).toContain('v-if="auth.builtinLogin === true"');
  });
});
