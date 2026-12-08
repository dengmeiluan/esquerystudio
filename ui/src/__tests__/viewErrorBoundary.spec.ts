/* 路由级渲染错误边界：页面组件 render/setup 抛错时不再整页空白。
 * 锁四条判据（全部落在渲染结果/交互行为）：
 * ① 渲染抛错 → 恢复面板（role=alert）出场、原页面子树卸载、错误文案在场、错误进通知历史；
 * ② 「重试渲染」→ 子树真实重挂载（key 递增），瞬时错误恢复后页面内容回归；
 * ③ 换路由 → 错误态自动清除，新页面正常挂载（侧栏导航不失联）；
 * ④ 事件处理器抛错 → 不进恢复面板（页面保留可用），仍交全局 errorHandler。 */
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import { createApp, defineComponent, h, nextTick, type App as VueApp } from 'vue';
import { createPinia, type Pinia } from 'pinia';
import { createRouter, createMemoryHistory, RouterView, type Router } from 'vue-router';
import ViewErrorBoundary from '../components/ViewErrorBoundary.vue';
import { useAppStore } from '../stores/app';

let boom = true;
const BoomView = defineComponent({
  name: 'BoomView',
  setup() {
    return () => {
      if (boom) throw new Error('boom-渲染炸了');
      return h('div', { class: 'boom-recovered' }, '恢复成功');
    };
  },
});
const OkView = defineComponent({ name: 'OkView', setup: () => () => h('div', { class: 'ok-view' }, '正常页面') });
const EventThrowView = defineComponent({
  name: 'EventThrowView',
  setup: () => () => h('button', {
    class: 'event-boom',
    onClick: () => { throw new Error('handler-炸了'); },
  }, '点我'),
});

let app: VueApp | null = null;
let host: HTMLDivElement | null = null;
let router: Router;
let pinia: Pinia;

async function flush() { for (let i = 0; i < 8; i++) { await nextTick(); await Promise.resolve(); } }

async function mountAt(path: string, opts: { captureGlobal?: (err: unknown, info: string) => void } = {}) {
  host = document.createElement('div');
  document.body.appendChild(host);
  pinia = createPinia();
  router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/boom', component: BoomView },
      { path: '/ok', component: OkView },
      { path: '/event', component: EventThrowView },
    ],
  });
  await router.push(path);
  await router.isReady();

  /* 与 App.vue 同构：router-view 内 ViewErrorBoundary 包 keep-alive 包页面组件 */
  const Root = defineComponent({
    setup: () => () => h(RouterView, null, {
      default: ({ Component }: any) => h(ViewErrorBoundary, null, {
        default: () => h('div', { class: 'ka-wrap' }, [Component ? h(Component) : null]),
      }),
    }),
  });
  app = createApp(Root);
  app.use(pinia);
  app.use(router);
  app.config.warnHandler = () => {};
  app.config.errorHandler = (err, _inst, info) => opts.captureGlobal?.(err, String(info));
  app.mount(host);
  await flush();
}

beforeEach(() => { boom = true; });
afterEach(() => {
  app?.unmount();
  host?.remove();
  document.body.innerHTML = '';
  app = null;
  host = null;
  vi.restoreAllMocks();
});

describe('路由级渲染错误边界', () => {
  it('渲染抛错：恢复面板出场、原页面卸载、错误进通知历史', async () => {
    await mountAt('/boom');
    const panel = document.querySelector('.veb[role="alert"]');
    expect(panel, '恢复面板应渲染').not.toBeNull();
    expect(panel!.textContent).toContain('页面渲染异常');
    expect(panel!.textContent).toContain('boom-渲染炸了');
    expect(document.querySelector('.ka-wrap'), '出错页面子树应卸载').toBeNull();
    /* 三个恢复动作齐全 */
    const btns = [...panel!.querySelectorAll('.veb-acts button')].map(b => b.textContent?.trim());
    expect(btns).toEqual(['重试渲染', '返回概览', '复制错误详情']);
    /* 错误进入通知历史（全局 handler 被边界接管，不再重复弹 toast） */
    const log = useAppStore(pinia).notifyLog.map(n => n.msg);
    expect(log.some(m => m.includes('页面渲染异常') && m.includes('boom-渲染炸了'))).toBe(true);
    expect(document.activeElement, '面板应接管焦点（读屏可达）').toBe(panel);
  });

  it('重试渲染：子树真实重挂载，瞬时错误恢复后页面内容回归', async () => {
    await mountAt('/boom');
    expect(document.querySelector('.veb')).not.toBeNull();
    boom = false;
    (document.querySelector('.veb-acts button') as HTMLButtonElement).click();
    await flush();
    expect(document.querySelector('.veb'), '重试后恢复面板退场').toBeNull();
    expect(document.querySelector('.boom-recovered')?.textContent).toBe('恢复成功');
  });

  it('换路由：错误态自动清除，新页面正常挂载（侧栏导航不失联）', async () => {
    await mountAt('/boom');
    expect(document.querySelector('.veb')).not.toBeNull();
    await router.push('/ok');
    await flush();
    expect(document.querySelector('.veb'), '换页后恢复面板应清除').toBeNull();
    expect(document.querySelector('.ok-view')?.textContent).toBe('正常页面');
  });

  it('事件处理器抛错：不换整页（页面保留可用），仍交全局 errorHandler', async () => {
    const globals: string[] = [];
    await mountAt('/event', { captureGlobal: (err, info) => globals.push(String((err as Error)?.message || err) + '|' + info) });
    (document.querySelector('.event-boom') as HTMLButtonElement).click();
    await flush();
    expect(document.querySelector('.veb'), '事件错误不应触发恢复面板').toBeNull();
    expect(document.querySelector('.event-boom'), '原页面按钮应仍在').not.toBeNull();
    expect(globals.some(s => s.includes('handler-炸了')), '仍应上报全局 errorHandler').toBe(true);
  });
});
