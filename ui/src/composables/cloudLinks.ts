/**
 * 云实例 ↔ 集群连接 的反向索引。
 *
 * 云监控页本来就按 `link` 把「云实例 → 本地连接」打通了(标识 + 切连接);
 * 这里补另一侧:任何列出连接的地方(集群切换器 / 连接管理)都能一眼看出
 * 「这条连接对应哪个云实例」,并一键跳到云监控看该实例。
 *
 * 数据只来自 `/cloud/instances` 的盘点的 link 字段(服务端已按调用者可见连接重算),
 * 不做任何本地猜测;无权限 / 未配置云凭据 / 浏览器演示模式下静默留空,不打断连接界面。
 */
import { ref } from 'vue';
import { api, type CloudInstance } from '../api';
import { isBrowserMode } from '../platform/browserApi';

export interface CloudLinkHit {
  provider: string;
  providerLabel: string;
  instanceId: string;
  name: string;
  region: string | null;
  connId: string;
  connName: string | null;
  matchedBy: string | null;
}

const TTL_MS = 60_000;

const index = ref<Map<string, CloudLinkHit>>(new Map());
const loadedAt = ref(0);
let inflight: Promise<void> | null = null;

export function providerLabelOf(id: string): string {
  if (id === 'aliyun') return '阿里云';
  if (id === 'tencent') return '腾讯云';
  return id || '云';
}

/** 反向索引本体(模板里用 map.get(connId) 读)。 */
export function cloudLinkIndex() {
  return index;
}

export function cloudLinkFor(connId?: string | null): CloudLinkHit | null {
  if (!connId) return null;
  return index.value.get(connId) ?? null;
}

/** 跳到云监控看这条连接对应的实例(云监控页用 ?conn= 落选中)。 */
export function cloudMonitorPath(connId: string): { path: string; query: { conn: string } } {
  return { path: '/cloud', query: { conn: connId } };
}

/** 当前选中实例 → 可复制的地址参数:已接入连接用 ?conn=,未接入用 ?instance=provider:instanceId。 */
export function cloudSelectionQuery(
  sel: { provider: string; instanceId: string; link?: { connId?: string | null } | null } | null | undefined,
): Record<string, string> {
  if (!sel) return {};
  const connId = String(sel.link?.connId || '').trim();
  if (connId) return { conn: connId };
  return { instance: `${sel.provider}:${sel.instanceId}` };
}

export interface CloudSelectionQuery {
  connId: string;
  provider: string;
  instanceId: string;
}

/** 解析云监控地址里的选中意图;conn 优先于 instance,解析不出厂商时两者为空。 */
export function parseCloudSelectionQuery(query: Record<string, unknown> | null | undefined): CloudSelectionQuery {
  const pick = (v: unknown) => (Array.isArray(v) ? String(v[0] ?? '') : String(v ?? '')).trim();
  const connId = pick(query?.conn);
  const raw = pick(query?.instance);
  const cut = raw.indexOf(':');
  if (cut <= 0 || cut === raw.length - 1) return { connId, provider: '', instanceId: '' };
  return { connId, provider: raw.slice(0, cut), instanceId: raw.slice(cut + 1) };
}

/** 盘点一次并建表;60s 内复用。失败按「拿不到」处理,不抛给界面。 */
export async function ensureCloudLinks(force = false): Promise<void> {
  if (isBrowserMode) return;
  const now = Date.now();
  if (!force && index.value.size && now - loadedAt.value < TTL_MS) return;
  /* 上次失败(空表)时不要因为 inflight 判重就永久放弃:允许下一次调用重新试探。 */
  if (inflight) return inflight;
  inflight = (async () => {
    try {
      const inv = await api.cloudInstances(force);
      const map = new Map<string, CloudLinkHit>();
      for (const p of inv.providers ?? []) {
        for (const i of (p.instances ?? []) as CloudInstance[]) {
          const connId = i.link?.connId;
          if (!connId) continue;
          map.set(connId, {
            provider: i.provider,
            providerLabel: providerLabelOf(i.provider),
            instanceId: i.instanceId,
            name: i.name,
            region: i.region ?? null,
            connId,
            connName: i.link?.connName ?? null,
            matchedBy: i.link?.matchedBy ?? null,
          });
        }
      }
      index.value = map;
      loadedAt.value = Date.now();
    } catch {
      /* 无权限/未配置云凭据:留空即可,连接界面照常工作。
         不写 loadedAt —— 宿主 iframe 的 token 可能比挂载晚到,首次 401 之后还要能重试。 */
    } finally {
      inflight = null;
    }
  })();
  return inflight;
}
