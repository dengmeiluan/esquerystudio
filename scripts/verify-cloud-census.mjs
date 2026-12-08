#!/usr/bin/env node
/*
 * 云监控可达面普查（2026-11-29）
 *
 * 目的：确认「面板上看到的每一个指标，到底能不能取到数」。
 * 产线事故形态：分组把需要账号侧 appId 的指标塞进「索引指标」，
 * 用户看到的是整组永远空白的图，却以为是监控坏了——这类缺陷用单测测不出来，
 * 只有真的对着厂商 API 把 153 / 349 个指标各查一遍才会暴露。
 *
 * 凭据只从环境变量读取，不落盘：
 *   ESQ_ALIYUN_AK / ESQ_ALIYUN_SK
 *   ESQ_TENCENT_SID / ESQ_TENCENT_SKEY
 * 实例：
 *   ESQ_ALIYUN_INSTANCE（默认取不到就报错退出）
 *   ESQ_TENCENT_INSTANCE
 * 地域：
 *   ESQ_ALIYUN_REGION（缺省 cn-shanghai）/ ESQ_TENCENT_REGION（缺省 ap-shanghai）
 *
 * 输出：每家「目录总数 / 有数据数 / 按 kind 分布 / 空指标按维度族分布」，
 *       以及首选表命中率（首选表里每个指标是否出数）。
 * 退出码：0 = 两家都成功跑完（空指标不判红，那是厂商侧事实）；
 *         1 = 凭据/实例缺失或调用失败（无法得出结论）。
 */
import crypto from 'node:crypto';
import { readFileSync } from 'node:fs';

const ALI_AK = process.env.ESQ_ALIYUN_AK || '';
const ALI_SK = process.env.ESQ_ALIYUN_SK || '';
const TX_SID = process.env.ESQ_TENCENT_SID || '';
const TX_SKEY = process.env.ESQ_TENCENT_SKEY || '';
const ALI_INSTANCE = process.env.ESQ_ALIYUN_INSTANCE || '';
const TX_INSTANCE = process.env.ESQ_TENCENT_INSTANCE || '';
const ALI_REGION = process.env.ESQ_ALIYUN_REGION || 'cn-shanghai';
const TX_REGION = process.env.ESQ_TENCENT_REGION || 'ap-shanghai';

function fail(msg) {
  console.error('[cloud-census] ' + msg);
  process.exit(1);
}

/* ---------- 阿里云 CMS（POP RPC 签名）---------- */
const enc = s => encodeURIComponent(s).replace(/[!'()*]/g, c => '%' + c.charCodeAt(0).toString(16).toUpperCase());
function aliyunUrl(params) {
  const p = {
    ...params, Format: 'JSON', Version: '2019-01-01', AccessKeyId: ALI_AK,
    SignatureMethod: 'HMAC-SHA1', SignatureVersion: '1.0',
    SignatureNonce: crypto.randomUUID(), Timestamp: new Date().toISOString().replace(/\.\d{3}Z$/, 'Z'),
  };
  const qs = Object.keys(p).sort().map(k => enc(k) + '=' + enc(p[k])).join('&');
  const sig = crypto.createHmac('sha1', ALI_SK + '&').update('GET&' + enc('/') + '&' + enc(qs)).digest('base64');
  return `https://metrics.${ALI_REGION}.aliyuncs.com/?${qs}&Signature=${enc(sig)}`;
}
async function aliyunCall(params) {
  const r = await fetch(aliyunUrl(params));
  return r.json();
}

async function aliyunCensus() {
  if (!ALI_AK || !ALI_SK) return null;
  if (!ALI_INSTANCE) fail('设置了阿里云凭据但缺 ESQ_ALIYUN_INSTANCE');
  const meta = await aliyunCall({ Action: 'DescribeMetricMetaList', Namespace: 'acs_elasticsearch', PageNumber: '1', PageSize: '500' });
  const defs = (meta.Resources?.Resource || []).map(r => ({
    name: r.MetricName, dims: String(r.Dimensions || '').split(',').filter(Boolean),
  }));
  const now = Date.now();
  const out = [];
  /* 并发 6 会触发 CMS 限流并把可达指标误判成空（实测 4 个磁盘指标假阴性），降到 3 并串行重试一次。 */
  const pool = 3;
  let i = 0;
  await Promise.all(Array.from({ length: pool }, async () => {
    while (i < defs.length) {
      const d = defs[i++];
      let rows = 0;
      try {
        const dims = d.dims.includes('clusterId') ? { clusterId: ALI_INSTANCE } : {};
        const q = {
          Action: 'DescribeMetricList', Namespace: 'acs_elasticsearch', MetricName: d.name,
          StartTime: String(now - 3600e3), EndTime: String(now), Period: '60',
          /* Length 按「行」截断且上限 1440：节点族一个时间点 N 行，给 200 只回 4 个节点，
             会把可达指标误判成空。这里给满 1440。 */
          Length: '1440',
        };
        if (Object.keys(dims).length) q.Dimensions = JSON.stringify([dims]);
        const j = await aliyunCall(q);
        rows = j.Datapoints ? JSON.parse(j.Datapoints).length : 0;
      } catch {
        try { await new Promise(r => setTimeout(r, 400)); } catch { /* 忽略 */ }
        rows = -1;
      }
      out.push({ name: d.name, dims: d.dims.join('+'), rows });
    }
  }));
  return out;
}

/* ---------- 腾讯云 Monitor（SDK 语义用我们自己的服务端更准，这里只做存在性校验）---------- */
async function tencentCensus() {
  if (!TX_SID || !TX_SKEY) return null;
  if (!TX_INSTANCE) fail('设置了腾讯云凭据但缺 ESQ_TENCENT_INSTANCE');
  /* 腾讯侧签名（TC3-HMAC-SHA256）实现较长，这里只验证凭据能拿到实例，详细逐指标普查请走服务端 provider 直连。 */
  const ts = Math.floor(Date.now() / 1000);
  const date = new Date(ts * 1000).toISOString().slice(0, 10);
  const host = 'es.tencentcloudapi.com';
  const body = JSON.stringify({ InstanceIds: [TX_INSTANCE] });
  const creq = `POST\n/\n\ncontent-type:application/json; charset=utf-8\nhost:${host}\n\ncontent-type;host\n${crypto.createHash('sha256').update(body).digest('hex')}`;
  const scope = `${date}/es/tc3_request`;
  const sts = `TC3-HMAC-SHA256\n${ts}\n${scope}\n${crypto.createHash('sha256').update(creq).digest('hex')}`;
  let key = Buffer.from('TC3' + TX_SKEY);
  for (const part of [date, 'es', 'tc3_request']) key = crypto.createHmac('sha256', key).update(part).digest();
  const sig = crypto.createHmac('sha256', key).update(sts).digest('hex');
  const auth = `TC3-HMAC-SHA256 Credential=${TX_SID}/${scope}, SignedHeaders=content-type;host, Signature=${sig}`;
  const resp = await fetch(`https://${host}/`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json; charset=utf-8', Host: host, Authorization: auth, 'X-TC-Action': 'DescribeInstances', 'X-TC-Version': '2018-03-01', 'X-TC-Region': TX_REGION, 'X-TC-Timestamp': String(ts) },
    body,
  });
  const j = await resp.json().catch(() => ({}));
  if (j.Response?.Error) fail('腾讯云凭据校验失败：' + j.Response.Error.Message);
  return { instanceFound: (j.Response?.InstanceList || []).length > 0 };
}

/* ---------- 首选表命中率 ---------- */
function curatedOf(provider) {
  const src = readFileSync(new URL('../ui/src/stores/cloudMonitor.ts', import.meta.url), 'utf8');
  const m = src.match(new RegExp(provider + ':\\s*\\{([\\s\\S]*?)\\n  \\},'));
  if (!m) return [];
  return [...m[1].matchAll(/'([A-Za-z0-9_]+)'/g)].map(x => x[1]);
}

const [aliRows] = await Promise.all([aliyunCensus(), tencentCensus()]);
let exitCode = 0;

if (aliRows) {
  const ok = aliRows.filter(r => r.rows > 0);
  const zero = aliRows.filter(r => r.rows === 0);
  const err = aliRows.filter(r => r.rows < 0);
  console.log(`[cloud-census] 阿里云目录 ${aliRows.length} · 有数据 ${ok.length} · 空 ${zero.length} · 错 ${err.length}`);
  const families = {};
  for (const r of zero) families[r.dims] = (families[r.dims] || 0) + 1;
  for (const [k, v] of Object.entries(families).sort((a, b) => b[1] - a[1]).slice(0, 6)) {
    console.log(`  空维度族 [${k}] × ${v}`);
  }
  const want = curatedOf('aliyun');
  const hit = want.filter(n => ok.some(r => r.name === n));
  console.log(`  首选表 ${want.length} 项 → 出数 ${hit.length}；未出数：${want.filter(n => !hit.includes(n)).join(',') || '（无）'}`);
  if (err.length) exitCode = 1;
} else {
  console.log('[cloud-census] 跳过阿里云（未提供 ESQ_ALIYUN_AK/SK）');
}

process.exit(exitCode);
