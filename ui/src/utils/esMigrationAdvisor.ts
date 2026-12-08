/*
 * ES 6.7 – 9.x 多集群版本能力描述与跨版本迁移顾问（纯函数单源，复用 version.ts）。
 *
 * - describeEsVersionCaps(version): 为集群切换器 / 详情提示输出一目了然的生态能力摘要。
 * - analyzeCrossVersionMigration(sourceVersion, targetVersion): 识别 6.x→7.x / 7.x→8.x / 8.x→9.x
 *   以及跨大版本降级场景下的 Mapping / 模板 / 分片 / 向量字段兼容性风险。
 */
import { computeEsCaps, parseVer } from './version';

export interface MigrationAdvice {
  id: string;
  severity: 'err' | 'warn' | 'info';
  title: string;
  detail: string;
}

/** 面向多集群切换器的单行能力摘要（供 ClusterSwitcher v-tip 复用，杜绝猜测当前集群支持哪些现代特性）。 */
export function describeEsVersionCaps(version: string | null | undefined): string {
  const caps = computeEsCaps(version || '');
  if (!caps.known) return '集群版本待探测（GET / 自动识别并协商 ES 6.7–9.x 能力）';
  const enabled: string[] = [];
  if (caps.esql) enabled.push('ES|QL');
  if (caps.rrf) enabled.push('RRF');
  if (caps.knn) enabled.push('kNN');
  if (caps.asyncSearch) enabled.push('Async');
  if (caps.pit) enabled.push('PIT');
  if (caps.runtimeFields) enabled.push('Runtime');
  if (caps.dataStreams) enabled.push('DataStreams');
  if (caps.ilm) enabled.push('ILM');
  if (caps.legacyTypes) {
    return `ES ${caps.version}（6.x 兼容模式 · 含 _type 语义；支持 ${enabled.join(' / ') || '基础检索'}，不含 PIT/Async/ES|QL）`;
  }
  return `ES ${caps.version} · 已启用 ${enabled.join(' / ')}`;
}

/** 分析源集群 → 目标集群跨版本迁移时的破坏性变更与最佳实践提示。 */
export function analyzeCrossVersionMigration(
  sourceVersion: string | null | undefined,
  targetVersion: string | null | undefined,
): MigrationAdvice[] {
  const src = parseVer(sourceVersion || '');
  const dst = parseVer(targetVersion || '');
  if (!src || !dst) return [];

  const [sMaj, sMin] = src;
  const [dMaj, dMin] = dst;
  const out: MigrationAdvice[] = [];

  if (sMaj > dMaj || (sMaj === dMaj && sMin > dMin)) {
    out.push({
      id: 'downgrade-reindex',
      severity: 'err',
      title: `跨版本降级迁移（ES ${sMaj}.${sMin} → ${dMaj}.${dMin}）`,
      detail: 'Lucene 段格式不支持高版本快照直恢到低版本，跨集群文档级迁移（xmigrate）是唯一安全路径；需核对目标版本是否缺失 dense_vector / runtime_fields / composable template。',
    });
  }

  if (sMaj <= 6 && dMaj >= 7) {
    out.push({
      id: 'v6-to-v7-types',
      severity: 'warn',
      title: 'ES 6.x → 7.x+：移除 mapping _type 与默认分片变更',
      detail: '目标集群已移除自定义 _type（旧 _doc 外类型名会自动归一）；同时默认主分片数从 5 变为 1，建议开启「结构同步」显式保留分片与映射定义。',
    });
  }

  if (sMaj <= 7 && dMaj >= 8) {
    out.push({
      id: 'v7-to-v8-breaking',
      severity: 'warn',
      title: 'ES 7.x → 8.x+：legacy 模板、string 类型与字段上限校验收紧',
      detail: '8.x 移除 include_type_name、强化 index.mapping.total_fields.limit 校验并推荐使用 /_index_template；含 dense_vector 时需检查 dims 与 similarity 参数。',
    });
  }

  if (sMaj <= 8 && dMaj >= 9) {
    out.push({
      id: 'v8-to-v9-modern',
      severity: 'info',
      title: 'ES 8.x → 9.x：现代检索与废弃参数清理',
      detail: '9.x 全面收敛旧版废弃查询参数，迁移后可直接使用 ES|QL、top-level kNN 与 RRF 混合检索。',
    });
  }

  if (sMaj === dMaj && sMin !== dMin && out.length === 0) {
    out.push({
      id: 'minor-upgrade',
      severity: 'info',
      title: `同大版本跨次版本迁移（ES ${sMaj}.${sMin} → ${dMaj}.${dMin}）`,
      detail: 'Mapping 与分析器主干兼容，建议迁移完成后开启抽样/全量对账确认文档总数一致。',
    });
  }

  return out;
}
