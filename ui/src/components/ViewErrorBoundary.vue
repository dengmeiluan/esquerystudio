<template>
  <!-- 路由级渲染错误边界：页面组件 render/setup/生命周期抛错时，把「白屏 + 一条 toast」
 升级为可恢复面板——重试渲染 / 返回概览 / 复制错误详情，侧栏与顶栏保持可用。
  只接管会毁掉页面的错误档（见 FATAL_INFO）；事件处理器抛错仍交全局 errorHandler
  弹 toast，页面继续可用，避免一次点击异常把整页换掉。 -->
  <div v-if="!err" :key="attempt" class="veb-host"><slot /></div>
  <div v-else ref="panelEl" class="veb" role="alert" tabindex="-1">
    <div class="veb-card">
      <div class="veb-hd"><AlertTriangle :size="16" /> 页面渲染异常</div>
      <div class="veb-route mono" v-tip="routePath">{{ routePath }}</div>
      <pre class="veb-msg mono">{{ message }}</pre>
      <p class="veb-hint">
        数据没有丢：可以重试渲染、切换页面，或复制错误详情交给管理员。该错误已记入通知历史。
      </p>
      <div class="veb-acts">
        <button class="btn primary" @click="retry">重试渲染</button>
        <button class="btn" @click="goOverview">返回概览</button>
        <button class="btn ghost" @click="copyDetail">复制错误详情</button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onErrorCaptured, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { AlertTriangle } from 'lucide-vue-next';
import { useAppStore } from '../stores/app';
import { copyText } from '../utils/format';

/* 会毁掉页面渲染的错误档：组件渲染/初始化/生命周期（含激活）。事件处理器、watcher
   回调等局部错误不在此列——交给 main.ts 的全局 errorHandler 提示，页面保留可用。 */
const FATAL_INFO = /render function|setup function|(?:created|beforeMount|mounted|beforeUpdate|updated|activated|deactivated|beforeUnmount|unmounted) hook/i;

const route = useRoute();
const router = useRouter();
const store = useAppStore();
const err = ref<Error | null>(null);
const info = ref('');
/* 重试/换路由时递增：host 的 key 变化会真实重挂载子树（含 KeepAlive 缓存），
   而不是把已经渲染失败的旧实例再显示一遍 */
const attempt = ref(0);
const panelEl = ref<HTMLElement>();

const message = computed(() => err.value?.message || '未知渲染错误');
const routePath = computed(() => route?.path || '(未知路由)');

onErrorCaptured((e, _inst, errInfo) => {
  if (!FATAL_INFO.test(String(errInfo))) return;
  const error = e instanceof Error ? e : new Error(String(e));
  err.value = error;
  info.value = String(errInfo);
  console.error('[esquerystudio] 视图渲染异常（错误边界已接管）', error, '\n处理链:', errInfo);
  try {
    store.notify('error', `页面渲染异常（${routePath.value}）：${error.message}`);
  } catch { /* store 不可用时不二次炸 */ }
  void nextTick(() => panelEl.value?.focus());
  return false;
});

/* 换页即清错误：侧栏导航不能因为上一页崩溃而失联 */
watch(() => route?.fullPath, () => {
  if (err.value) { err.value = null; attempt.value++; }
});

function retry() {
  err.value = null;
  attempt.value++;
}

function goOverview() {
  void router.push('/overview');
}

async function copyDetail() {
  const e = err.value;
  const text = [
    `时间：${new Date().toISOString()}`,
    `路由：${routePath.value}`,
    `目标：${store.targetName || store.target || '-'}`,
    `处理链：${info.value || '-'}`,
    `错误：${e?.message || message.value}`,
    e?.stack || '',
  ].join('\n');
  const ok = await copyText(text);
  store.notify(ok ? 'success' : 'error', ok ? '错误详情已复制' : '复制失败：浏览器拦截了剪贴板');
}
</script>

<style scoped>
/* display:contents：正常态下不产生盒子，页面根元素仍按 .page 的直接布局子项参与
  （百分比高度/滚动链零漂移）；错误态整个子树卸载，换成恢复面板 */
.veb-host { display: contents; }
.veb { padding: var(--sp-6) var(--sp-4); display: flex; justify-content: center; }
.veb-card {
  width: min(560px, 100%);
  background: var(--bg1);
  border: 1px solid color-mix(in srgb, var(--err) 35%, var(--line));
  border-radius: var(--r-l);
  padding: var(--sp-4);
  box-shadow: var(--shadow-pop);
}
.veb-hd { display: flex; align-items: center; gap: var(--sp-1h); color: var(--err); font-weight: 650; font-size: var(--fs-md); }
.veb-route { margin-top: var(--sp-1h); font-size: var(--fs-xs); color: var(--tx2); word-break: break-all; }
.veb-msg {
  margin: var(--sp-2) 0 0; padding: var(--sp-2); max-height: 160px; overflow: auto;
  background: var(--bg2); border: 1px solid var(--line); border-radius: var(--r-s);
  color: var(--tx1); font-size: var(--fs-xs); white-space: pre-wrap; word-break: break-word;
}
.veb-hint { margin: var(--sp-2) 0 var(--sp-3); color: var(--tx2); font-size: var(--fs-sm); line-height: 1.6; }
.veb-acts { display: flex; gap: var(--sp-2); flex-wrap: wrap; }
.mono { font-family: var(--mono, ui-monospace, monospace); }
</style>
