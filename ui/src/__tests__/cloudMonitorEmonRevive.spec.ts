/**
 * E-Mon 三张引擎指标卡的重试—降级回归锁。
 *
 * 真实链路：loadMetric → api.cloudMetric → CloudMonitorService.metric（20s 缓存，失败也缓存）
 * → AliyunEsCloudProvider.queryEmonMetric（HTTP 失败以 message 回传，不 throw）。
 * 代码里没有游标/采集会话对象——等价物是服务端指标缓存，重试走 fresh=true 跳过缓存重建取数。
 *
 * 锁四件事：
 * ① 仅 cursor does not exist / InstanceNotFound 类特征重试一次（原请求 + fresh 重取），
 *    重试成功则正常出数、不降级；
 * ② 连续两次都失败才降级：正文按数据源命名（E-Mon 数据源未就绪），原文只进 errorDetail；
 * ③ 鉴权/参数错误不重试，直接降级；
 * ④ 非 E-Mon 指标与「该时间窗无数据」的正常空窗不受影响（错误原样、单次请求）。
 */
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { createPinia, setActivePinia } from 'pinia';

const mocks = vi.hoisted(() => ({ metric: vi.fn() }));

vi.mock('../api', async (importOriginal) => {
  const orig = await importOriginal<any>();
  return { ...orig, api: { ...orig.api, cloudMetric: mocks.metric } };
});

import type { CloudInventory, CloudMetricResult } from '../api';
import { useCloudMonitorStore } from '../stores/cloudMonitor';

const INVENTORY: CloudInventory = {
  generatedAt: 1_700_000_000_000, cacheTtlMs: 60_000, totalInstances: 1, linkedInstances: 0,
  providers: [{
    id: 'aliyun', label: '阿里云', configured: true, enabled: true, ok: true,
    regions: ['cn-hangzhou'], warnings: [], stale: false,
    instances: [{
      provider: 'aliyun', instanceId: 'es-1', name: 'prod-a', status: 'active', statusText: '运行中',
      version: '7.10.0', region: 'cn-hangzhou', endpoint: 'es-1.hangzhou.aliyuncs.com',
      kibanaUrl: null, vip: null, nodeCount: 2, paymentType: '包年包月', link: null,
    }],
  }],
};

const STATUS = 'emon:aliyunes.elasticsearch.cluster.stats.status';

function okSeries(metric: string, q: any): CloudMetricResult {
  return {
    provider: q.provider, instanceId: q.instanceId, metric, label: metric,
    unit: '', stat: q.stat, fromMs: 0, toMs: 60_000, period: 60, message: null,
    series: [{ tags: {}, points: [{ ts: 0, value: 0 }], last: 0 }],
  };
}

function failResult(metric: string, q: any, raw: string): CloudMetricResult {
  return {
    provider: q.provider, instanceId: q.instanceId, metric, label: metric,
    unit: '', stat: q.stat, fromMs: 0, toMs: 60_000, period: 60, series: [],
    message: 'E-Mon 查询失败（HTTP 400）：' + raw,
  };
}

function freshStore() {
  setActivePinia(createPinia());
  const store = useCloudMonitorStore();
  store.inventory = JSON.parse(JSON.stringify(INVENTORY));
  store.selectedKey = 'aliyun/es-1';
  return store;
}

beforeEach(() => {
  localStorage.clear();
  vi.clearAllMocks();
});

afterEach(() => {
  vi.restoreAllMocks();
});

describe('E-Mon 三张卡的重试—降级', () => {
  it('InstanceNotFound：丢旧会话（fresh=true）重试一次，成功则正常出数', async () => {
    mocks.metric
      .mockImplementationOnce(async (q: any) => failResult(q.metric, q, '{"Code":"InstanceNotFound"}'))
      .mockImplementationOnce(async (q: any) => okSeries(q.metric, q));
    const store = freshStore();
    await store.loadMetric(STATUS);

    expect(mocks.metric).toHaveBeenCalledTimes(2);
    expect(mocks.metric.mock.calls[0][0].fresh).toBe(false);
    expect(mocks.metric.mock.calls[1][0].fresh, '重试必须跳服务端指标缓存重建取数').toBe(true);
    expect(store.charts[STATUS].error).toBe('');
    expect(store.charts[STATUS].result?.series.length).toBe(1);
    expect(store.charts[STATUS].errorDetail).toBeUndefined();
  });

  it('连续两次都失败（原始+重试）才降级：正文按数据源命名，原文只进 errorDetail', async () => {
    mocks.metric
      .mockImplementationOnce(async (q: any) => failResult(q.metric, q, 'cursor does not exist'))
      .mockImplementationOnce(async (q: any) => failResult(q.metric, q, 'cursor does not exist'));
    const store = freshStore();
    await store.loadMetric(STATUS);

    expect(mocks.metric).toHaveBeenCalledTimes(2);
    const state = store.charts[STATUS];
    expect(state.result).toBeNull();
    expect(state.error, '正文按数据源命名').toContain('E-Mon 数据源未就绪');
    expect(state.error, '正文带卡片名与原因').toContain('集群状态');
    expect(state.error, '原文不得进正文').not.toContain('cursor');
    expect(state.errorDetail, '原文只进 title/详情').toContain('cursor does not exist');
  });

  it('鉴权失败不重试，直接降级且原文只进 errorDetail', async () => {
    mocks.metric.mockImplementationOnce(async (q: any) =>
      failResult(q.metric, q, '{"Code":"InvalidAccessKeyId","Message":"invalid ak"}'));
    const store = freshStore();
    await store.loadMetric(STATUS);

    expect(mocks.metric, '鉴权错误不得重试').toHaveBeenCalledTimes(1);
    const state = store.charts[STATUS];
    expect(state.error).toContain('E-Mon 数据源未就绪');
    expect(state.error).not.toContain('InvalidAccessKeyId');
    expect(state.errorDetail).toContain('InvalidAccessKeyId');
  });

  it('抛出的 InstanceNotFound 异常同样重试一次，重试成功不降级', async () => {
    mocks.metric
      .mockImplementationOnce(async () => { throw new Error('E-Mon 指标查询失败：InstanceNotFound es-1'); })
      .mockImplementationOnce(async (q: any) => okSeries(q.metric, q));
    const store = freshStore();
    await store.loadMetric(STATUS);

    expect(mocks.metric).toHaveBeenCalledTimes(2);
    expect(store.charts[STATUS].error).toBe('');
    expect(store.charts[STATUS].result?.series.length).toBe(1);
  });

  it('「该时间窗无数据」是正常空窗，不触发重试与降级', async () => {
    mocks.metric.mockImplementationOnce(async (q: any) => ({
      provider: q.provider, instanceId: q.instanceId, metric: q.metric, label: q.metric,
      unit: '', stat: q.stat, fromMs: 0, toMs: 60_000, period: 60, series: [],
      message: '该时间窗无数据：实例可能未开通高级监控（官方文档：仅引擎增强版支持 index 写入/查询 QPS 类指标）',
    }));
    const store = freshStore();
    await store.loadMetric(STATUS);

    expect(mocks.metric).toHaveBeenCalledTimes(1);
    expect(store.charts[STATUS].error).toBe('');
    expect(store.charts[STATUS].errorDetail).toBeUndefined();
    expect(store.charts[STATUS].result?.message).toContain('该时间窗无数据');
  });

  it('非 E-Mon 指标失败保持原样错误（不套降级文案），且不重试', async () => {
    mocks.metric.mockImplementationOnce(async () => { throw new Error('未知云厂商：aliyun'); });
    const store = freshStore();
    await store.loadMetric('ClusterStatus');

    expect(mocks.metric).toHaveBeenCalledTimes(1);
    expect(store.charts['ClusterStatus'].error).toBe('未知云厂商：aliyun');
    expect(store.charts['ClusterStatus'].errorDetail).toBeUndefined();
  });
});
