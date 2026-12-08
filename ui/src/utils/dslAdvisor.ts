/*
 * DSL 性能与 ES 6.7–9.x 多版本智能顾问（单源纯函数，零副作用）。
 * 专注识别高危/低效查询形态并提供一键自动优化建议，不替代或阻断正常查询执行。
 */
import { stripJsonComments, tryParse, diagnoseJsonVersionHints } from './jsonc';
import type { EsClusterCaps } from './version';

export interface DslAdvice {
  id: string;
  severity: 'warn' | 'info';
  title: string;
  suggestion: string;
  fixKind?: 'clamp-window' | 'clamp-size' | 'add-size-zero';
}

function hasLeadingWildcard(node: any): boolean {
  if (!node || typeof node !== 'object') return false;
  if (Array.isArray(node)) return node.some(hasLeadingWildcard);
  for (const [k, v] of Object.entries(node)) {
    if (k === 'wildcard' && v && typeof v === 'object') {
      for (const spec of Object.values(v as Record<string, any>)) {
        const val = typeof spec === 'string' ? spec : (spec?.value ?? spec?.wildcard);
        if (typeof val === 'string' && /^[*?]/.test(val.trim())) return true;
      }
    }
    if (k === 'query_string' && v && typeof v === 'object') {
      const q = String((v as any).query || '');
      if (/(^|[\s(:])[*?]\S+/.test(q)) return true;
    }
    if (hasLeadingWildcard(v)) return true;
  }
  return false;
}

function hasScriptWithoutFilter(root: any): boolean {
  const q = root?.query;
  if (!q || typeof q !== 'object') return false;
  if (q.script_score && q.script_score.query && Object.keys(q.script_score.query).length === 1 && q.script_score.query.match_all) {
    return true;
  }
  if (q.script && !q.bool) return true;
  return false;
}

/** 静态分析 DSL 性能隐患与 ES 多版本能力兼容建议。 */
export function analyzeDslPerformance(src: string, caps?: EsClusterCaps | null): DslAdvice[] {
  const out: DslAdvice[] = [];
  if (!src || !src.trim()) return out;

  const parsed = tryParse(stripJsonComments(src));
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
    return out;
  }
  const obj = parsed as Record<string, any>;
  const from = Number.isFinite(Number(obj.from)) ? Math.max(0, Number(obj.from)) : 0;
  const size = obj.size != null && Number.isFinite(Number(obj.size)) ? Math.max(0, Number(obj.size)) : 10;

  if (from + size > 10_000) {
    out.push({
      id: 'deep-window',
      severity: 'warn',
      title: `深分页超窗 (from=${from} + size=${size} > 10000)`,
      suggestion: caps?.pit
        ? '会触发 ES max_result_window 报错；建议切到 PIT + search_after 深翻页，或点一键回退首窗'
        : '会触发 ES max_result_window 报错；建议使用 Scroll / search_after，或点一键回退首窗',
      fixKind: 'clamp-window',
    });
  } else if (size > 1000) {
    out.push({
      id: 'large-size',
      severity: 'warn',
      title: `单页召回过大 (size=${size})`,
      suggestion: '单次拉取超过 1000 条会放大协调节点堆内存压力，建议降至 200 以内或改用 PIT/Scroll',
      fixKind: 'clamp-size',
    });
  }

  if (hasLeadingWildcard(obj.query)) {
    out.push({
      id: 'leading-wildcard',
      severity: 'warn',
      title: '检测到前导通配符 (* / ?)',
      suggestion: '前导通配会扫描倒排全词典，数据量大时易引发慢查/断路器；建议改用前缀匹配或 ngram/wildcard 字段',
    });
  }

  if (hasScriptWithoutFilter(obj)) {
    out.push({
      id: 'unfiltered-script',
      severity: 'warn',
      title: '全量文档执行脚本打分/过滤',
      suggestion: '先在 bool.filter 中用时间/状态等廉价条件收缩候选集，再执行 script_score',
    });
  }

  if ((obj.aggs || obj.aggregations) && obj.size === undefined) {
    out.push({
      id: 'aggs-without-size-zero',
      severity: 'info',
      title: '聚合查询未指定 size: 0',
      suggestion: '若仅分析聚合桶统计，补上 "size": 0 可免去拉取 _source 文档开销',
      fixKind: 'add-size-zero',
    });
  }

  const verHints = diagnoseJsonVersionHints(src, caps);
  verHints.forEach((msg, idx) => {
    out.push({
      id: 'ver-' + idx,
      severity: 'warn',
      title: 'ES 多版本能力兼容提示',
      suggestion: msg,
    });
  });

  return out;
}

/** 对支持的顾问建议执行确定性的一键 JSON 自动优化。 */
export function applyDslAdviceFix(src: string, fixKind: NonNullable<DslAdvice['fixKind']>): string | null {
  const parsed = tryParse(stripJsonComments(src));
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return null;
  const obj = { ...(parsed as Record<string, any>) };
  if (fixKind === 'clamp-window') {
    obj.from = 0;
    obj.size = Math.min(200, Math.max(10, Number(obj.size) || 20));
  } else if (fixKind === 'clamp-size') {
    obj.size = 200;
  } else if (fixKind === 'add-size-zero') {
    obj.size = 0;
  }
  return JSON.stringify(obj, null, 2);
}
