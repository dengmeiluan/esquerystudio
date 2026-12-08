/* 1.0.139 页面滚动生命周期：.page 跨路由常驻，此前无归位逻辑——长页滚到 3000px
 * 切到短页直接落在中段/底部。本批锁四条判据（全部落在行为/渲染结果）：
 * ① push 换键 → 容器归顶、回顶钮退场；
 * ② popstate 换键 → 恢复离开时位置（浏览器后退/前进现场）；
 * ③ 滚过 600px 回顶钮出现，点击 smooth 归顶后消失（与表格回顶同一阈值/语言）；
 * ④ App.vue 接线：.page 两分支挂 @scroll.passive、回顶复用 TableBacktop 单源组件。 */
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { createApp, defineComponent, h, nextTick, ref, type App as VueApp, type Ref } from 'vue';
import { usePageScroll } from '../composables/pageScroll';

const SRC = join(__dirname, '..');
const appSrc = readFileSync(join(SRC, 'App.vue'), 'utf-8');

let app: VueApp | null = null;
let host: HTMLDivElement | null = null;

async function flush() { for (let i = 0; i < 8; i++) { await nextTick(); await Promise.resolve(); } }

/* 最小宿主：真实 .page 滚动容器 + 组合式函数；页面身份键由外层 ref 驱动 */
function mountHarness(initial = 'A') {
  host = document.createElement('div');
  document.body.appendChild(host);
  const pageKey = ref(initial);
  const Harness = defineComponent({
    setup() {
      const el = ref<HTMLElement | null>(null);
      const { showTop, onPageScroll, backToTop } = usePageScroll({
        key: () => pageKey.value,
        container: () => el.value,
      });
      return () => h('div', {
        class: 'page scroll-y', ref: el as Ref<HTMLElement | null>, tabindex: -1,
        onScroll: onPageScroll,
      }, [showTop.value ? h('button', { class: 'pg-backtop', onClick: backToTop }, '回顶') : null]);
    },
  });
  app = createApp(Harness);
  app.mount(host);
  const page = () => host!.querySelector('.page') as HTMLElement;
  return { pageKey, page };
}

function scrollTo(page: HTMLElement, top: number) {
  page.scrollTop = top;
  page.dispatchEvent(new Event('scroll', { bubbles: true }));
}

beforeEach(() => {
  vi.stubGlobal('matchMedia', () => ({ matches: false, media: '', addEventListener() {}, removeEventListener() {} }));
});
afterEach(() => {
  app?.unmount();
  host?.remove();
  document.body.innerHTML = '';
  app = null;
  host = null;
  vi.unstubAllGlobals();
});

describe('1.0.139 页面滚动生命周期', () => {
  it('push 换键：容器归顶，回顶钮退场', async () => {
    const { pageKey, page } = mountHarness('A');
    scrollTo(page(), 900);
    await flush();
    expect(document.querySelector('.pg-backtop'), '滚过阈值应出现回顶钮').not.toBeNull();
    pageKey.value = 'B';
    await flush();
    expect(page().scrollTop, '新页面应从顶部开始').toBe(0);
    expect(document.querySelector('.pg-backtop'), '归顶后回顶钮应退场').toBeNull();
  });

  it('popstate 换键：恢复离开时的位置（后退/前进现场）', async () => {
    const { pageKey, page } = mountHarness('A');
    scrollTo(page(), 900);
    await flush();
    pageKey.value = 'B';
    await flush();
    expect(page().scrollTop).toBe(0);
    window.dispatchEvent(new Event('popstate'));
    pageKey.value = 'A';
    await flush();
    expect(page().scrollTop, '后退应回到 900').toBe(900);
    expect(document.querySelector('.pg-backtop'), '恢复长页现场后回顶钮在场').not.toBeNull();
  });

  it('点击回顶：smooth 归顶并消失（与表格回顶同语言）', async () => {
    const { page } = mountHarness('A');
    scrollTo(page(), 900);
    await flush();
    const spy = vi.spyOn(page() as any, 'scrollTo').mockImplementation(() => { (page() as any).scrollTop = 0; });
    (document.querySelector('.pg-backtop') as HTMLButtonElement).click();
    await flush();
    expect(spy).toHaveBeenCalledWith({ top: 0, behavior: 'smooth' });
    expect(document.querySelector('.pg-backtop')).toBeNull();
  });

  it('App 接线（源码锚）：.page 两分支滚动监听 + 回顶复用 TableBacktop 单源', () => {
    expect(appSrc.match(/@scroll\.passive="onPageScroll"/g)?.length, '.page 两分支都要挂滚动监听').toBe(2);
    expect(appSrc).toContain("import { TableBacktop } from './components/TableShell.vue';");
    expect(appSrc).toContain('usePageScroll({');
    expect(appSrc).toContain("container: () => document.getElementById('main-content')");
    expect(appSrc).toContain('class="pg-backtop"');
  });
});
