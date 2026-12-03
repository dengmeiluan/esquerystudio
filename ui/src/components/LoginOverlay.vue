<template>
  <Teleport to="body">
    <!-- 不用 <transition>：类名推进依赖 rAF，Monaco 初始化等重任务阻塞主线程时
 过渡会卡死在 enter-from，留下 opacity:0 的透明遮罩永久拦截整页点击。
 改 CSS animation（样式系统驱动，不依赖 rAF 回调），离场直接卸载。 -->
    <div v-if="auth.showLogin" class="lo-mask">
        <div class="lo-card">
          <div class="lo-brand">
            <ShieldCheck :size="26" class="lo-ic" />
            <div>
              <div class="lo-title">{{ ui.product.name }}</div>
              <div class="lo-sub">请登录后继续操作</div>
            </div>
          </div>
          <!-- 三态：false=宿主委托（明确指引）；null=尚未确认真源（不得先展示本地表单，
               否则宿主部署会闪一次「admin/esquerystudio」登录框）；true=才给本地账号 -->
          <div v-if="auth.builtinLogin !== true" class="lo-host">
            <ShieldAlert :size="18" class="lo-host-ic" />
            <div>
              <div class="lo-host-t">{{ auth.builtinLogin === false ? '由宿主鉴权接管' : '正在确认登录方式…' }}</div>
              <div v-if="auth.builtinLogin === false" class="lo-host-d">当前部署由宿主统一鉴权（飞书 SSO），控制台不提供本地账号登录。请先在宿主完成登录，再点「重新检测」；从宿主门户进入时会自动带回登录态。</div>
              <div v-else class="lo-host-d">控制台未确认是否开放本地账号登录。宿主统一鉴权的部署请从宿主门户进入；若长时间停在此处，点「重新检测」。</div>
            </div>
            <div class="lo-host-acts">
              <a v-if="hostLoginHref" class="btn sm primary" :href="hostLoginHref">去宿主登录</a>
              <button class="btn sm" type="button" @click="retryHost">重新检测</button>
            </div>
          </div>
          <form v-else @submit.prevent="doLogin">
            <label class="lo-label">用户名</label>
            <!-- 用户名 autocomplete=username（与下方 current-password 配对，密码管理器可识别同一登录组）；
                 TextInput 的缺省 off 放行 attrs 覆盖（v-bind 后置） -->
            <TextInput v-model.trim="username" input-class="ipt lo-ipt" placeholder="admin" autocomplete="username" autofocus />
            <label class="lo-label">密码</label>
            <!-- 登录密码：NInput password 档（原生遮蔽+点击显形核对）；autocomplete 语义经
                 input-props 落真实 input（登录密码 current-password） -->
            <n-input v-model:value="password" type="password" show-password-on="click" size="small" class="lo-ipt"
              :input-props="{ autocomplete: 'current-password' }" placeholder="••••••••" />
            <div v-if="error" class="lo-err">{{ error }}</div>
            <button class="btn primary lo-btn" type="submit" :disabled="loading || !username || !password">
              <Loader2 v-if="loading" :size="13" class="spinning" />
              <LogIn v-else :size="13" />
              登录
            </button>
          </form>
          <!-- 仅内置登录真实可用时才宣传兜底账号：宿主委托部署（builtinLogin=false）下该入口已关闭，
               继续展示会把人引向一个登不进去的账号（实报遮罩引导误导）。 -->
          <div v-if="auth.builtinLogin === true" class="lo-hint">
            <Info :size="12" />
            <span>首次使用（尚未创建任何账号）可用默认账号 <code class="mono">admin / esquerystudio</code> 登录，登录后请尽快在「安全中心」修改密码。</span>
          </div>
        </div>
      </div>
  </Teleport>
</template>

<script setup lang="ts">
/* 全屏登录遮罩 —— 监听 api.ts 广播的 401 事件，任何请求未授权即弹出 */
import { ref, computed, onMounted, onBeforeUnmount, watch } from 'vue';
import { ShieldCheck, ShieldAlert, LogIn, Loader2, Info } from 'lucide-vue-next';
import { NInput } from 'naive-ui';
import TextInput from './TextInput.vue';
import { useAuthStore } from '../stores/auth';
import { useAppStore } from '../stores/app';
import { useUiConfigStore } from '../stores/uiConfig';
import { friendlyEsError } from '../utils/esError'; /* ：登录错误一行收口 */
import { writeStoredRaw, removeStoredRaw } from '../utils/safeJson'; /* 853：视图层存储写入单源 */
import { consumeHostHandoff } from '../api';

const auth = useAuthStore();
const store = useAppStore();
const ui = useUiConfigStore();
const username = ref('');
const password = ref('');
const error = ref('');
const loading = ref(false);

async function doLogin() {
  loading.value = true;
  error.value = '';
  try {
    const r = await auth.login(username.value, password.value);
    password.value = '';
    // 登录成功后补拉连接列表+索引列表，修复首次未登录 401 导致的「尚无集群连接」/空列表残留态
    await store.loadConns().catch(() => {});
    store.loadIndices();
    if (r.fallback) {
      // 兜底账号登录成功：提醒建号（store 里 notify 由各视图消费，这里轻提示即可）
    }
  } catch (e: any) {
    /* 裸 e.message → friendlyEsError 一行收口（与全站错误面板同口径；
 friendly 未命中时回落原文，再兜底「登录失败」） */
    error.value = friendlyEsError(String(e?.message ?? e)) || '登录失败';
  } finally {
    loading.value = false;
  }
}

function onUnauthorized() {
  auth.requireLogin();
}

function retryHost() {
  /* 宿主可能已把 JWT 写回 window.name（从宿主页跳回本标签页时），先消费再重探：
     否则点「重新检测」只会拿空凭证再 401，用户被迫回宿主菜单重进（实报「无法自闭环」）。 */
  consumeHostHandoff();
  auth.requireLogin();
  void auth.probe();
}

/* 宿主登录入口：模板可含 {redirect} 占位符，用当前页 URL 填充，宿主登录后回到原位置。
   未配置入口时不给按钮（不伪造一个猜出来的地址）。 */
const hostLoginHref = computed(() => {
  if (auth.builtinLogin !== false) return '';
  const tpl = (auth.hostLoginUrl || '').trim();
  if (!tpl) return '';
  const self = window.location.href;
  return tpl.includes('{redirect}') ? tpl.replace('{redirect}', encodeURIComponent(self)) : tpl;
});

/* 自闭环：委托部署 + 配置了宿主登录入口时，直接开控制台域名的一次自动回跳——
 经宿主登录（SSO 会话仍在则免密）后由宿主 redirectAfterLogin 写 window.name 回跳本页。
 sessionStorage 护栏只放行一次，宿主回跳后仍 401 就停在遮罩给按钮，绝不死循环；
 成功认出身份后清护栏（下次会话过期还能再走）。iframe 嵌入不跳（交给 postMessage 握手）。 */
const HOST_BOUNCE_KEY = 'esquerystudio.hostLoginBounce';
watch(
  [() => auth.showLogin, () => auth.builtinLogin, hostLoginHref, () => auth.me],
  ([show, builtin, href, me]) => {
    if (me) {
      removeStoredRaw(sessionStorage, HOST_BOUNCE_KEY);
      return;
    }
    if (!show || builtin !== false || !href) return;
    if (window.parent !== window) return;
    try {
      if (sessionStorage.getItem(HOST_BOUNCE_KEY) === '1') return;
    } catch { return; }
    if (!writeStoredRaw(sessionStorage, HOST_BOUNCE_KEY, '1')) return;
    window.location.assign(href);
  },
  { immediate: true },
);

onMounted(() => window.addEventListener('esquerystudio:unauthorized', onUnauthorized));
onBeforeUnmount(() => window.removeEventListener('esquerystudio:unauthorized', onUnauthorized));
</script>

<style scoped>
.lo-mask {
  /* W8：z 收 --z-fullscreen 档（全屏门禁，等价旧裸值 10000） */
  position: fixed; inset: 0; z-index: var(--z-fullscreen); display: flex; align-items: center; justify-content: center;
  background: var(--mask-heavy); backdrop-filter: blur(6px);
  animation: lo-in .18s ease;
}
@keyframes lo-in { from { opacity: 0; } }
.lo-host { display: flex; align-items: flex-start; gap: var(--sp-2); padding: var(--sp-3); border: 1px solid var(--line); border-radius: var(--r-m); background: var(--bg-alt); color: var(--tx2); font-size: var(--fs-xs); }
.lo-host-ic { flex: none; color: var(--warn); margin-top: 1px; }
.lo-host-t { color: var(--tx1); font-weight: 650; margin-bottom: var(--sp-1); }
.lo-host-d { line-height: 1.5; }
.lo-host-acts { margin-left: auto; flex: none; display: flex; align-items: center; gap: var(--sp-1h); }
.lo-host .btn { flex: none; }
.lo-card {
  width: 360px; max-width: 90vw; padding: 28px 28px 22px; border-radius: var(--r-l);
  background: var(--bg1); border: 1px solid var(--line); box-shadow: var(--shadow-pop);
}
.lo-brand { display: flex; align-items: center; gap: var(--sp-3); margin-bottom: 20px; }
.lo-ic { color: var(--ac-hi); }
.lo-title { font-size: var(--fs-xl); font-weight: 650; color: var(--tx0); letter-spacing: .3px; }
.lo-sub { font-size: var(--fs-sm); color: var(--tx2); margin-top: var(--sp-0); }
.lo-label { display: block; font-size: var(--fs-xs); color: var(--tx2); margin: var(--sp-2h) 0 var(--sp-1); }
.lo-ipt { width: 100%; }
.lo-err { margin-top: var(--sp-2h); font-size: var(--fs-sm); color: var(--err); }
.lo-btn { width: 100%; margin-top: var(--sp-4); justify-content: center; }
.lo-hint {
  display: flex; gap: var(--sp-1h); align-items: flex-start; margin-top: var(--sp-4); padding-top: 14px;
  border-top: 1px dashed var(--line); font-size: var(--fs-xs); color: var(--tx2); line-height: 1.6;
}
.lo-hint svg { flex-shrink: 0; margin-top: var(--sp-0); }
.lo-hint code { color: var(--tx1); }
/* 本地 .spin 旋转档（自造 keyframes）退役，统一走 theme.css 全局 .spinning（svg 适用） */
</style>
