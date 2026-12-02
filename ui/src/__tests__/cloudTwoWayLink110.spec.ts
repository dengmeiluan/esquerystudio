/**
 * 云实例 ↔ 集群连接 双向跳转（1.0.110）。
 *
 * 云侧 → 连接侧此前已有「切到此连接」；本轮补齐：
 * 1) 连接侧（集群切换器 / 连接管理列表）显示云标识，点它跳 `/cloud?conn=<connId>` 看该实例；
 * 2) 云侧在目标已是该连接时给「在实时大屏查看」，切好目标并落到 /live。
 * 反向索引只来自 `/cloud/instances` 的 link（服务端按可见连接算），失败静默留空。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const mocks = vi.hoisted(() => ({ instances: vi.fn() }));

vi.mock('../api', async (importOriginal) => {
  const orig = await importOriginal<any>();
  return {
    ...orig,
    api: { ...orig.api, cloudInstances: mocks.instances },
  };
});

const ROOT = join(__dirname, '..', '..');
const switcher = readFileSync(join(ROOT, 'src', 'components', 'ClusterSwitcher.vue'), 'utf8');
const view = readFileSync(join(ROOT, 'src', 'views', 'CloudMonitorView.vue'), 'utf8');

const INVENTORY = {
  generatedAt: 1_700_000_000_000, cacheTtlMs: 30000, totalInstances: 2, linkedInstances: 1,
  providers: [
    {
      id: 'tencent', label: '腾讯云', enabled: true, configured: true, ok: true, regions: ['ap-shanghai'],
      instances: [
        {
          provider: 'tencent', instanceId: 'es-t1', name: 'qa2-es-tx', status: '1', statusText: '运行中',
          version: '7.14.2', region: 'ap-shanghai', endpoint: 'es-t1.tencentelasticsearch.com', vip: null,
          kibanaUrl: null, nodeCount: 3, createdAt: null, paymentType: null, appId: '1250000000',
          link: { connId: 'conn-tx', connName: '腾讯 QA', connHost: 'es-t1.tencentelasticsearch.com', matchedBy: 'endpoint' },
        },
        {
          provider: 'tencent', instanceId: 'es-t2', name: 'orphan', status: '1', statusText: '运行中',
          version: '7.14.2', region: 'ap-shanghai', endpoint: 'es-t2.tencentelasticsearch.com', vip: null,
          kibanaUrl: null, nodeCount: 3, createdAt: null, paymentType: null, appId: null, link: null,
        },
      ],
    },
  ],
};

describe('云实例 → 连接 反向索引', () => {
  beforeEach(() => { vi.resetModules(); mocks.instances.mockReset(); });

  it('按 link.connId 建表：命中的连接能拿到云实例标识，未匹配返回 null', async () => {
    mocks.instances.mockResolvedValue(JSON.parse(JSON.stringify(INVENTORY)));
    const mod = await import('../composables/cloudLinks');
    await mod.ensureCloudLinks(true);
    const hit = mod.cloudLinkFor('conn-tx');
    expect(hit).toBeTruthy();
    expect(hit!.providerLabel).toBe('腾讯云');
    expect(hit!.name).toBe('qa2-es-tx');
    expect(hit!.instanceId).toBe('es-t1');
    expect(hit!.matchedBy).toBe('endpoint');
    expect(mod.cloudLinkFor('conn-missing')).toBeNull();
    expect(mod.cloudLinkFor(null)).toBeNull();
    expect(mod.cloudMonitorPath('conn-tx')).toEqual({ path: '/cloud', query: { conn: 'conn-tx' } });
  });

  it('选中实例 → 可复制参数：有连接用 conn，无连接用 instance；解析反之', async () => {
    const mod = await import('../composables/cloudLinks');
    expect(mod.cloudSelectionQuery({ provider: 'aliyun', instanceId: 'es-1', link: { connId: 'conn-1' } }))
      .toEqual({ conn: 'conn-1' });
    expect(mod.cloudSelectionQuery({ provider: 'tencent', instanceId: 'es-t2', link: null }))
      .toEqual({ instance: 'tencent:es-t2' });
    expect(mod.cloudSelectionQuery(null)).toEqual({});
    expect(mod.parseCloudSelectionQuery({ conn: 'conn-1', instance: 'tencent:es-t2' }))
      .toEqual({ connId: 'conn-1', provider: 'tencent', instanceId: 'es-t2' });
    expect(mod.parseCloudSelectionQuery({ instance: ['tencent:es-t2'] }))
      .toEqual({ connId: '', provider: 'tencent', instanceId: 'es-t2' });
    expect(mod.parseCloudSelectionQuery({ instance: 'bad' }))
      .toEqual({ connId: '', provider: '', instanceId: '' });
  });

  it('拿不到盘点（无权限/未配置）时静默留空，不抛给连接界面', async () => {
    mocks.instances.mockRejectedValue(new Error('403 forbidden'));
    const mod = await import('../composables/cloudLinks');
    await expect(mod.ensureCloudLinks(true)).resolves.toBeUndefined();
    expect(mod.cloudLinkFor('conn-tx')).toBeNull();
  });
});

describe('连接侧：云标识与跳转', () => {
  it('弹层与连接管理列表都渲染云标识，且点标识不触发「切换连接」', () => {
    expect(switcher.match(/class="cs-cloud"/g)?.length).toBe(2);
    expect(switcher).toContain('@click.stop="openCloud(c.id)"');
    expect(switcher).toMatch(/v-if="cloudOf\(c\.id\)"/);
  });

  it('跳转走 /cloud?conn=，并在挂载时盘点一次', () => {
    expect(switcher).toContain('void router.push(cloudMonitorPath(connId));');
    expect(switcher).toContain('onMounted(() => { void ensureCloudLinks(); });');
    expect(switcher).toContain("from '../composables/cloudLinks'");
  });

  it('连接管理弹窗的标识必须落在名称行内（不能在行 grid 顶层被挤成竖排）', () => {
    /* 行是 grid("grip main aux" / "grip sub ops")：直接挂在行上的第四个子项会被塞进下一格并裁切。 */
    const rowStart = switcher.indexOf('class="cm-row"');
    const nameAt = switcher.indexOf('class="cm-row-name"', rowStart);
    const mainEnd = switcher.indexOf('</div>', nameAt);
    const badgeAt = switcher.indexOf('class="cs-cloud"', rowStart);
    expect(rowStart).toBeGreaterThan(-1);
    expect(badgeAt).toBeGreaterThan(nameAt);
    expect(badgeAt).toBeLessThan(mainEnd);
  });

  it('标识文案按厂商短名，aria 可读全名', () => {
    expect(switcher).toContain("return hit.provider === 'aliyun' ? '阿里' : hit.provider === 'tencent' ? '腾讯' : '云';");
    expect(switcher).toContain("'打开云监控:' + c.name + ' 对应 ' + cloudOf(c.id)!.providerLabel + ' 实例 ' + cloudOf(c.id)!.name");
  });
});

describe('云侧：切到目标后给「在实时大屏查看」', () => {
  it('目标已是该连接时出出口按钮，点击 emit switch-conn + open-live（导航由页面负责）', () => {
    expect(view).toContain('@open-live="onOpenLive"');
    expect(view).toContain("void router.push('/live');");
  });

  it('面板不耦合路由：openLive 只发事件', () => {
    const panel = readFileSync(join(ROOT, 'src', 'components', 'CloudMonitorPanel.vue'), 'utf8');
    expect(panel).toContain("emit('switch-conn', connId, connName);\n  emit('open-live', connId);");
    expect(panel).not.toContain("from 'vue-router'");
  });
});