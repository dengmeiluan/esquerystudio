/*
 * Mapping 结构健康与 ES 6.7–9.x 迁移智能体检顾问（单源纯函数，供 MappingFieldTree 消费，
 * 一次接入同时覆盖 MappingView 与 IndexHubView Mapping 标签页，零重复实现）。
 */
import type { EsClusterCaps } from './version';

export interface MappingAdvice {
  id: string;
  severity: 'warn' | 'info';
  title: string;
  detail: string;
  fields: string[];
}

/** 递归体检 Mapping properties，识别聚合阻塞、高基数风险、nested 膨胀及 ES 6/7→8/9 升级隐患。 */
export function analyzeMappingHealth(
  properties: Record<string, any> | null | undefined,
  caps?: EsClusterCaps | null,
): MappingAdvice[] {
  if (!properties || typeof properties !== 'object') return [];

  const textNoKw: string[] = [];
  const kwNoIgnore: string[] = [];
  const nestedFields: string[] = [];
  const deepNested: string[] = [];
  const legacyTypes: string[] = [];
  const vectorIssues: string[] = [];

  const walk = (props: Record<string, any>, prefix: string, nestedDepth: number) => {
    for (const [name, def] of Object.entries(props)) {
      if (!def || typeof def !== 'object') continue;
      const path = prefix ? `${prefix}.${name}` : name;
      const type = String(def.type || '');

      if (type === 'string' || def.index === 'not_analyzed' || def.include_in_all !== undefined) {
        legacyTypes.push(path);
      }
      if (type === 'text') {
        const sub = def.fields && typeof def.fields === 'object' ? Object.values<any>(def.fields) : [];
        const hasKw = sub.some(s => s && (s.type === 'keyword' || s.type === 'constant_keyword'));
        if (!hasKw) textNoKw.push(path);
      }
      if (type === 'keyword' && def.ignore_above === undefined) {
        kwNoIgnore.push(path);
      }
      if (type === 'nested') {
        nestedFields.push(path);
        if (nestedDepth >= 1) deepNested.push(path);
      }
      if (type === 'dense_vector') {
        const dims = Number(def.dims || 0);
        if (caps?.known && !caps.knn) {
          vectorIssues.push(`${path}（当前 ES ${caps.version} 低于 8.0，顶层 kNN 不可用）`);
        } else if (dims > 2048) {
          vectorIssues.push(`${path}（dims=${dims} 较高，建议开启 int8_hnsw 量化降内存）`);
        }
      }
      if (def.properties && typeof def.properties === 'object') {
        walk(def.properties, path, nestedDepth + (type === 'nested' ? 1 : 0));
      }
    }
  };

  walk(properties, '', 0);

  const out: MappingAdvice[] = [];
  if (legacyTypes.length) {
    out.push({
      id: 'legacy-es6',
      severity: 'warn',
      title: `检测到 ${legacyTypes.length} 个 ES 6/7 废弃语法字段`,
      detail: '含 string / not_analyzed / include_in_all，升级 ES 8/9 前需改写为 text/keyword 并走零停机重建',
      fields: legacyTypes.slice(0, 6),
    });
  }
  if (deepNested.length) {
    out.push({
      id: 'deep-nested',
      severity: 'warn',
      title: `存在多层 nested 嵌套 (${deepNested.length} 个)`,
      detail: '多层 nested 会成倍放大隐藏 Lucene 文档数与更新成本，建议拍平或改用 flattened/join',
      fields: deepNested.slice(0, 6),
    });
  } else if (nestedFields.length >= 4) {
    out.push({
      id: 'many-nested',
      severity: 'info',
      title: `nested 字段较多 (${nestedFields.length} 个)`,
      detail: '注意控制单文档 nested 元素上限，防触发 index.mapping.nested_objects.limit',
      fields: nestedFields.slice(0, 6),
    });
  }
  if (vectorIssues.length) {
    out.push({
      id: 'vector-check',
      severity: 'warn',
      title: `向量字段兼容/容量提醒 (${vectorIssues.length} 项)`,
      detail: vectorIssues.slice(0, 3).join('；'),
      fields: vectorIssues.slice(0, 6),
    });
  }
  if (kwNoIgnore.length >= 2) {
    out.push({
      id: 'kw-no-ignore',
      severity: 'info',
      title: `${kwNoIgnore.length} 个 keyword 未设 ignore_above`,
      detail: '长文本误入未限长 keyword 易触发 UTF-8 32KB 写入报错，常规建议设 ignore_above: 256',
      fields: kwNoIgnore.slice(0, 6),
    });
  }
  if (textNoKw.length >= 3) {
    out.push({
      id: 'text-no-kw',
      severity: 'info',
      title: `${textNoKw.length} 个 text 字段无 .keyword 子域`,
      detail: '纯 text 字段不支持精确聚合/排序/SQL GROUP BY，若业务需统计建议补充 keyword 多字段',
      fields: textNoKw.slice(0, 6),
    });
  }
  return out;
}
