/* 演示站可访问性：ui/index.html 的宿主令牌门卫会把无 QuoteHub 令牌的访客
 * replace 到私有 SSO——公网演示站（GitHub Pages「点开即玩」）因此进不去。
 * 1.0.139 起演示构建期剥离该门卫块，服务端/宿主构建保持原样。四判据：
 * ① 真实 index.html 过剥离函数后 SSO 文案清零、主题首帧脚本与 #app 保留；
 * ② 演示构建接线剥离插件；③ 生产构建不引用剥离函数（宿主门卫不变）；
 * ④ 原始 index.html 仍含门卫（防误删源码里的宿主入口）。 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { stripHostGate } from '../utils/demoHostGate';

const UI = join(__dirname, '..', '..');
const indexHtml = readFileSync(join(UI, 'index.html'), 'utf-8');
const demoCfg = readFileSync(join(UI, 'vite.demo.config.ts'), 'utf-8');
const prodCfg = readFileSync(join(UI, 'vite.config.ts'), 'utf-8');

describe('1.0.139 演示构建剥离宿主门卫（公网演示可进入）', () => {
  it('真实 index.html 过剥离函数：SSO 门卫清零，主题首帧脚本与 #app 保留', () => {
    const out = stripHostGate(indexHtml);
    expect(out).not.toContain('quotehub-auth');
    expect(out).not.toContain('quotehub.innodealing.com/login');
    expect(out, '主题首帧脚本必须保留（防白闪）').toContain('hostTheme');
    expect(out).toContain('<div id="app"></div>');
  });

  it('演示构建接线剥离插件；生产构建不引用（宿主门卫行为不变）', () => {
    expect(demoCfg).toContain("import { stripHostGate } from './src/utils/demoHostGate';");
    expect(demoCfg).toContain('transformIndexHtml: stripHostGate');
    expect(demoCfg).toMatch(/plugins: \[vue\(\), demoStripHostGate\(\)\]/);
    expect(prodCfg).not.toContain('stripHostGate');
  });

  it('原始 index.html 仍含宿主门卫（宿主菜单 window.name 交接入口保留）', () => {
    expect(indexHtml).toContain('quotehub-auth');
    expect(indexHtml).toContain("location.replace('https://quotehub.innodealing.com/login?redirect='");
  });
});
