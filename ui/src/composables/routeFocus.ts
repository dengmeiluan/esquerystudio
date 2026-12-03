/* 路由切换焦点管理（a11y）：路径变化后，若焦点因旧视图卸载而悬空（activeElement
 掉到 body/html），且最后一次交互是键盘，则把焦点送回主内容容器——键盘/读屏用户
 切页后不至于无处可去。三条克制边界：
  · 鼠标/触摸导航不抢焦点（无可见收益，还会打断点击目标）；
  · 只认 route.path（query 内切换 tab/筛选不动焦点）；
  · 焦点仍挂在持久元素（侧栏链接/顶栏按钮）时不动，保留用户当前位置。 */
import { nextTick, onBeforeUnmount, watch } from 'vue';

export interface RouteFocusOptions {
  /** 当前路由路径（不含 query） */
  path: () => string;
  /** 主内容容器（.page，tabindex=-1） */
  container: () => HTMLElement | null;
}

const NAV_KEYS = new Set([
  'Tab', 'Enter', ' ', 'ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight',
  'Home', 'End', 'PageUp', 'PageDown',
]);

export function useRouteFocus(opts: RouteFocusOptions) {
  let lastPath = opts.path();
  let keyboard = false;

  const onKey = (e: KeyboardEvent) => { if (NAV_KEYS.has(e.key)) keyboard = true; };
  const onPointer = () => { keyboard = false; };
  window.addEventListener('keydown', onKey, true);
  window.addEventListener('mousedown', onPointer, true);
  window.addEventListener('touchstart', onPointer, true);
  onBeforeUnmount(() => {
    window.removeEventListener('keydown', onKey, true);
    window.removeEventListener('mousedown', onPointer, true);
    window.removeEventListener('touchstart', onPointer, true);
  });

  watch(() => opts.path(), async (p) => {
    if (p === lastPath) return;
    lastPath = p;
    if (!keyboard) return;
    await nextTick();
    const el = opts.container();
    if (!el) return;
    const ae = document.activeElement as HTMLElement | null;
    if (ae && ae !== document.body && ae !== document.documentElement && document.contains(ae)) return;
    el.focus({ preventScroll: true });
  });
}
