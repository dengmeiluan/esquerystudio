/* 外部数据的列表形态归一：渲染链只吃数组，形状判定收在这里一处。
   为什么需要：ES 响应里的命中既可能是数组，也可能是 { total, max_score, hits: [...] } 包装体；
   聚合桶既可能在顶层，也可能被包一层。逐点写 `|| []` 只能防住 null，防不住"对象被当数组展开"。 */

/** 列表键解包：数组原样返回；对象依次认 buckets / hits / hits.hits；其余形状归零。 */
export function asList<T = unknown>(v: unknown): T[] {
  if (Array.isArray(v)) return v as T[];
  if (!v || typeof v !== 'object') return [];
  const o = v as Record<string, unknown>;
  if (Array.isArray(o.buckets)) return o.buckets as T[];
  /* 顺序不能换：先认 hits 本身的数组形态，再探包装体的 hits.hits。
     反过来写会把整个包装体当成一个「命中」，表格渲染出一行空壳。 */
  if (Array.isArray(o.hits)) return o.hits as T[];
  const wrapped = o.hits;
  if (wrapped && typeof wrapped === 'object' && Array.isArray((wrapped as Record<string, unknown>).hits)) {
    return (wrapped as Record<string, unknown>).hits as T[];
  }
  return [];
}

/** 子句分区归一：数组原样返回；单个对象提升为一个子句；缺值返回空。 */
export function asClauses<T = unknown>(v: unknown): T[] {
  if (Array.isArray(v)) return v as T[];
  if (v && typeof v === 'object') return [v as T];
  return [];
}
