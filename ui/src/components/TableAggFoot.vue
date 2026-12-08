<!-- 统一表格聚合 footer 行（单源 .dg-*）：
  · 修复 selectable 矩阵表勾选列错位 Bug：改由显式 hasSelCol / hasActCol 控制占位格，
    不再硬编码 prefix === 'rt'。 -->
<template>
  <tfoot>
    <tr class="dg-agg-row">
      <td v-if="hasSelCol" class="dg-chk" aria-hidden="true"></td>
      <td v-if="hasIdxCol" class="dg-idx" aria-hidden="true">Σ<span v-if="selHint" class="dg-agg-sel">{{ selHint }}</span></td>
      <td
        v-for="c in cols"
        :key="c"
        class="dg-agg-cell mono"
        :class="{ 'dg-col-frozen': frozenOf(c), 'num-col': !!foot?.[c] }"
        :style="styleOf ? styleOf(c) : undefined"
      >
        <template v-if="foot?.[c]">Σ {{ fmtNum(foot[c].sum) }} · avg {{ foot[c].avg.toFixed(2) }}<span class="dg-agg-mm"> · min {{ fmtNum(foot[c].min) }} · max {{ fmtNum(foot[c].max) }}</span><span class="dg-agg-cnt"> · count {{ fmtNum(foot[c].count) }}</span><span class="dg-agg-med"> · med {{ fmtNum(foot[c].median) }}</span><span class="dg-agg-empty"> · 空值率 {{ emptyPct[c] }}%</span><span class="dg-agg-spark"><SparkLine v-if="(spark?.[c]?.length ?? 0) >= 2" :data="spark?.[c] ?? []" :w="72" :h="14" /></span><span v-if="binsOf(c).length" class="dg-agg-dist" aria-hidden="true"><i v-for="(b, bi) in binsOf(c)" :key="bi" v-tip="`${b.from}~${b.to}: ${b.count}`" :style="{ height: distH(c, b.count) }"></i></span></template>
      </td>
      <td v-if="hasActCol" class="dg-act" aria-hidden="true"></td>
    </tr>
  </tfoot>
</template>

<script setup lang="ts">
import SparkLine from './SparkLine.vue';
import { fmtNum } from '../utils/format';
import type { AggNum } from '../composables/useAggRow';
import type { DistBin } from '../utils/distBins';

const props = withDefaults(defineProps<{
  cols: string[];
  foot: Record<string, AggNum> | null;
  spark: Record<string, number[]> | null;
  emptyPct: Record<string, number>;
  frozenOf: (c: string) => boolean;
  styleOf?: (c: string) => Record<string, string> | undefined;
  dist?: Record<string, { bins: DistBin[] } | null> | null;
  selHint?: string | null;
  hasSelCol?: boolean;
  hasIdxCol?: boolean;
  hasActCol?: boolean;
}>(), {
  styleOf: undefined,
  dist: null,
  selHint: null,
  hasSelCol: false,
  hasIdxCol: true,
  hasActCol: false,
});

const binsOf = (c: string) => props.dist?.[c]?.bins ?? [];
const distH = (c: string, n: number) => {
  const bins = binsOf(c);
  const max = Math.max(1, ...bins.map(b => b.count));
  return Math.round((n / max) * 100) + '%';
};
</script>

<style>
.dg-agg-row td {
  background: var(--bg2);
  border-top: 1px solid var(--line-strong);
  border-bottom: 1px solid var(--line);
  font-size: var(--fs-xs);
  padding: var(--sp-1) var(--sp-2);
  white-space: nowrap;
  text-align: left;
  font-variant-numeric: tabular-nums;
}
.dg-agg-row td.num-col {
  text-align: right;
}
.dg-tbl.dense .dg-agg-row td {
  padding-top: var(--sp-0);
  padding-bottom: var(--sp-0);
}
.dg-tbl.cozy .dg-agg-row td {
  padding-top: var(--sp-3);
  padding-bottom: var(--sp-3);
}
.dg-agg-mm, .dg-agg-cnt, .dg-agg-med, .dg-agg-empty {
  color: var(--tx2);
}
.dg-agg-sel {
  margin-left: var(--sp-1h);
  color: var(--ac-hi);
}
.dg-agg-spark {
  display: inline-block;
  vertical-align: middle;
  margin-left: var(--sp-2h);
  flex-shrink: 0;
}
.dg-agg-dist {
  display: inline-flex;
  align-items: flex-end;
  gap: 1px;
  width: 56px;
  height: 14px;
  vertical-align: middle;
  margin-left: var(--sp-2h);
  flex-shrink: 0;
}
.dg-agg-dist i {
  flex: 1 1 0;
  min-width: 0;
  background: var(--ac);
  opacity: .55;
  border-radius: 1px 1px 0 0;
}
.dg-agg-row td.dg-col-frozen {
  position: sticky;
  z-index: 3;
  box-shadow: inset -1px 0 0 var(--line-strong);
  background: var(--bg1);
}
.dg.is-hscrolled .dg-agg-row td.dg-col-frozen {
  box-shadow: inset -1px 0 0 var(--line-strong), 8px 0 10px -6px rgba(15, 23, 42, .18);
}
</style>
