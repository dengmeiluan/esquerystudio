/* 页面滚动生命周期：前进导航归顶、浏览器前进/后退恢复现场、长页回顶钮显隐。
 背景缺陷：.page 是跨路由常驻的滚动容器，此前没有任何归位逻辑——从长页（如
 索引工作区滚到 3000px）切到短页会直接落在中段/底部，表现为「新页面打开就错位」。
 策略对齐平台惯例：push/replace 归顶；popstate（后退/前进）恢复离开时的位置。
 KeepAlive 现场（查询结果/筛选）不受影响——只动容器滚动，不动视图状态。 */
import { nextTick, onBeforeUnmount, ref, watch } from 'vue';

export interface PageScrollOptions {
  /** 当前页面身份键（route.fullPath + 数据面目标 + 身份），换键即换页 */
  key: () => string;
  /** .page 滚动容器（App 的 #main-content） */
  container: () => HTMLElement | null;
  /** 滚过该距离显示回顶钮（默认 600，与表格回顶同档） */
  showTopAfter?: number;
}

export function usePageScroll(opts: PageScrollOptions) {
  const showTop = ref(false);
  const memo = new Map<string, number>();
  const threshold = () => opts.showTopAfter ?? 600;
  let popped = false;
  let popTimer = 0;

  /* popstate 只置方向标记；路由消费后即清。1s 未消费作废，避免误伤下一次 push */
  const onPop = () => {
    popped = true;
    window.clearTimeout(popTimer);
    popTimer = window.setTimeout(() => { popped = false; }, 1000);
  };
  window.addEventListener('popstate', onPop);
  onBeforeUnmount(() => {
    window.removeEventListener('popstate', onPop);
    window.clearTimeout(popTimer);
  });

  function onPageScroll(e: Event) {
    const el = e.target as HTMLElement | null;
    if (!el || !el.classList?.contains('page')) return;
    memo.set(opts.key(), el.scrollTop);
    showTop.value = el.scrollTop > threshold();
  }

  watch(() => opts.key(), async () => {
    const wasPop = popped;
    popped = false;
    window.clearTimeout(popTimer);
    await nextTick();
    const el = opts.container();
    if (!el) return;
    el.scrollTop = wasPop ? (memo.get(opts.key()) ?? 0) : 0;
    showTop.value = el.scrollTop > threshold();
  });

  function backToTop() {
    const el = opts.container();
    if (!el) return;
    const reduce = typeof window.matchMedia === 'function'
      && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    if (typeof el.scrollTo === 'function') el.scrollTo({ top: 0, behavior: reduce ? 'auto' : 'smooth' });
    else el.scrollTop = 0;
    showTop.value = false;
  }

  return { showTop, onPageScroll, backToTop };
}
