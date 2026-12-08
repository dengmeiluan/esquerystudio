/* ES 版本比较与全生态（6.7–9.x）能力矩阵计算 —— 与后端 EsVersionCaps.java 同源口径，
   让控制台多集群/多版本切换完全无感。 */

export function parseVer(cur: string): [number, number, number] {
  const parts = String(cur || '').trim().split(/[^0-9]+/).filter(Boolean).map(n => parseInt(n, 10) || 0);
  return [parts[0] || 0, parts[1] || 0, parts[2] || 0];
}

export function verLt(cur: string, min: string): boolean {
  const [a1, a2] = parseVer(cur);
  const [b1, b2] = parseVer(min);
  return a1 !== b1 ? a1 < b1 : a2 < b2;
}

export function verAtLeast(cur: string, min: string): boolean {
  const [a1] = parseVer(cur);
  if (!a1) return false;
  return !verLt(cur, min);
}

export interface EsClusterCaps {
  version: string;
  major: number;
  minor: number;
  known: boolean;
  /** ES < 7.0 需要显式 mapping type (_doc) */
  legacyTypes: boolean;
  /** ES 6.3+ 支持 _sql */
  sql: boolean;
  /** ES 6.6+ 支持 ILM */
  ilm: boolean;
  /** ES 7.3+ 支持 Transforms */
  transforms: boolean;
  /** ES 7.4+ 支持 SLM */
  slm: boolean;
  /** ES 7.7+ 支持 _async_search */
  asyncSearch: boolean;
  /** ES 7.8+ 支持 _index_template 组合模板 */
  composableTemplates: boolean;
  /** ES 7.9+ 支持 Data Streams */
  dataStreams: boolean;
  /** ES 7.10+ 支持 PIT (Point in Time) */
  pit: boolean;
  /** ES 7.10+ 支持 Searchable Snapshots */
  searchableSnapshots: boolean;
  /** ES 7.11+ 支持 Runtime Fields */
  runtimeFields: boolean;
  /** ES 8.0+ 支持顶层 kNN 向量检索 */
  knn: boolean;
  /** ES 8.8+ 支持 RRF 混合检索 */
  rrf: boolean;
  /** ES 8.11+ 支持 ES|QL 管道查询语言 */
  esql: boolean;
  /** ES 8.15+ 支持 semantic_text */
  semanticText: boolean;
}

/** 根据 ES 版本号与后端 capabilities 映射归一化完整能力矩阵（版本未知时默认乐观兼容常见 7/8 能力，不误锁）。 */
export function computeEsCaps(version: string, serverCaps?: Record<string, any> | null): EsClusterCaps {
  const ver = String(serverCaps?.version || version || '').trim();
  const [major, minor] = parseVer(ver);
  const known = major > 0;
  const pick = (key: string, minVer: string, fallback = true): boolean => {
    if (serverCaps && typeof serverCaps[key] === 'boolean') return serverCaps[key];
    return known ? verAtLeast(ver, minVer) : fallback;
  };
  return {
    version: ver,
    major,
    minor,
    known,
    legacyTypes: typeof serverCaps?.usesLegacyTypes === 'boolean' ? serverCaps.usesLegacyTypes : (known && major < 7),
    sql: pick('sql', '6.3', true),
    ilm: pick('ilm', '6.6', true),
    transforms: pick('transforms', '7.3', false),
    slm: pick('slm', '7.4', true),
    asyncSearch: pick('asyncSearch', '7.7', true),
    composableTemplates: pick('composableTemplates', '7.8', true),
    dataStreams: pick('dataStreams', '7.9', true),
    pit: pick('pit', '7.10', true),
    searchableSnapshots: pick('searchableSnapshots', '7.10', false),
    runtimeFields: pick('runtimeFields', '7.11', true),
    knn: pick('knn', '8.0', true),
    rrf: pick('rrf', '8.8', false),
    esql: pick('esql', '8.11', false),
    semanticText: pick('semanticText', '8.15', false),
  };
}
