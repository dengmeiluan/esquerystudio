/**
 * 登录遮罩真源确认（2026-12-01 用户实报）：
 * es.innodealing.com 登录态掉了以后，页面停在「admin / esquerystudio」本地登录框，
 * 而不是宿主（飞书 SSO）鉴权指引。根因：builtinLogin 只在 probe() 的 401/404 分支拉取；
 * 任意其它请求先触发 401、或 probe 撞上瞬时 5xx 时，遮罩会以三态未知渲染本地表单。
 * 修复：requireLogin() 一出现就拉 setup/status；遮罩只在 builtinLogin===true 时给本地表单。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const auth = readFileSync(join(__dirname, '../stores/auth.ts'), 'utf-8');
const overlay = readFileSync(join(__dirname, '../components/LoginOverlay.vue'), 'utf-8');

describe('登录遮罩：宿主委托部署不得展示本地账号表单', () => {
  it('requireLogin 在遮罩出现时补拉 setup/status（不只依赖 probe 的 401 分支）', () => {
    const at = auth.indexOf('function requireLogin()');
    expect(at).toBeGreaterThan(0);
    const body = auth.slice(at, at + 1400);
    expect(body).toContain('api.setup.status()');
    expect(body).toContain('builtinLogin.value = ');
  });

  it('遮罩只在 builtinLogin === true 时渲染本地表单（null 走「确认中」而非表单）', () => {
    expect(overlay).toContain('v-if="auth.builtinLogin !== true"');
    expect(overlay).toContain('由宿主鉴权接管');
    expect(overlay).toContain('正在确认登录方式');
    /* 明确出现飞书 SSO 指引，而不是抽象的「宿主」 */
    expect(overlay).toContain('飞书 SSO');
  });

  it('宿主登录入口：服务端下发 hostLoginUrl，遮罩给「去宿主登录」按钮（{redirect} 用当前页替换）', () => {
    /* 服务端 setup/status 只在委托部署且配置了入口时下发 */
    const setupCtrl = readFileSync(join(__dirname,
      '../../../modules/console/src/main/java/io/github/dengmeiluan/esquerystudio/console/control/ConsoleSetupController.java'), 'utf-8');
    expect(setupCtrl).toContain('r.put("hostLoginUrl", hostLoginUrl)');
    /* 前端保存并暴露 */
    expect(auth).toContain('hostLoginUrl.value = (s as any).hostLoginUrl');
    /* 遮罩按钮 + 占位符替换 */
    expect(overlay).toContain('去宿主登录');
    expect(overlay).toContain("tpl.replace('{redirect}', encodeURIComponent(self))");
    /* 未配置入口时不伪造按钮 */
    expect(overlay).toContain("if (!tpl) return '';");
  });

  it('跨域窗口交接：直接开页消费 window.name 的 quotehub-auth:<JWT> 并立即清空', () => {
    const api = readFileSync(join(__dirname, '../api.ts'), 'utf-8');
    expect(api).toContain('export function consumeHostHandoff()');
    expect(api).toContain('HOST_HANDOFF_RE');
    expect(api).toContain('window.name = \'\';');
    const app = readFileSync(join(__dirname, '../App.vue'), 'utf-8');
    /* 只有非 iframe 路径消费交接；iframe 内凭证走 postMessage，两条通道不得混用 */
    const at = app.indexOf('} else {');
    expect(app.slice(at, at + 400)).toContain('consumeHostHandoff()');
  });
});
