/* 1.0.142 路由切换焦点管理（a11y）：键盘触发导航且焦点随旧视图卸载悬空时，
 * 焦点送回主内容容器；鼠标导航不抢焦点；焦点仍在持久元素上时不打断。
 * 另锁 App 接线只用 route.path（query 内 tab/筛选变化不动焦点）。 */
import { describe, it, expect, beforeEach, afterEach } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { createApp, defineComponent, h, nextTick, ref, type App as VueApp } from 'vue';
import { useRouteFocus } from '../composables/routeFocus';

const appSrc = readFileSync(join(__dirname, '..', 'App.vue'), 'utf-8');

let app: VueApp | null = null;
let host: HTMLDivElement | null = null;
async function flush() { for (let i = 0; i < 8; i++) { await nextTick(); await Promise.resolve(); } }

function mountHarness() {
  host = document.createElement('div');
  document.body.appendChild(host);
  const path = ref('/a');
  const Harness = defineComponent({
    setup() {
      const page = ref<HTMLElement | null>(null);
      useRouteFocus({ path: () => path.value, container: () => page.value });
      return () => h('div', null, [
        h('button', { class: 'persistent' }, 'persistent'),
        h('div', { class: 'page', tabindex: -1, ref: page }, 'content'),
      ]);
    },
  });
  app = createApp(Harness);
  app.mount(host);
  return { path, page: () => host!.querySelector('.page') as HTMLElement, persistent: () => host!.querySelector('.persistent') as HTMLButtonElement };
}
const key = (k = 'Enter') => window.dispatchEvent(new KeyboardEvent('keydown', { key: k, bubbles: true }));
const mouse = () => window.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));

beforeEach(() => { document.body.innerHTML = ''; });
afterEach(() => {
  app?.unmount();
  host?.remove();
  document.body.innerHTML = '';
  app = null;
  host = null;
});

describe('1.0.142 路由切换焦点管理', () => {
  it('键盘导航 + 焦点随旧视图卸载 → 焦点回到主内容', async () => {
    const { path, page } = mountHarness();
    key('Enter');
    /* 模拟旧视图内的焦点元素被卸载（activeElement 掉回 body） */
    const tmp = document.createElement('button');
    document.body.appendChild(tmp);
    tmp.focus();
    tmp.remove();
    path.value = '/b';
    await flush();
    expect(document.activeElement).toBe(page());
  });

  it('鼠标导航不抢焦点', async () => {
    const { path, page } = mountHarness();
    mouse();
    const tmp = document.createElement('button');
    document.body.appendChild(tmp);
    tmp.focus();
    tmp.remove();
    path.value = '/b';
    await flush();
    expect(document.activeElement).not.toBe(page());
  });

  it('焦点仍在持久元素（侧栏/顶栏）→ 不打断用户当前位置', async () => {
    const { path, persistent } = mountHarness();
    key('Tab');
    persistent().focus();
    path.value = '/b';
    await flush();
    expect(document.activeElement).toBe(persistent());
  });

  it('App 接线（源码锚）：路径粒度 + 主内容容器', () => {
    expect(appSrc).toContain('useRouteFocus({');
    expect(appSrc).toContain('path: () => route.path');
    expect(appSrc, 'query 变化不应触发焦点接管').not.toContain('path: () => route.fullPath');
    expect(appSrc).toContain("container: () => document.getElementById('main-content')");
  });
});
