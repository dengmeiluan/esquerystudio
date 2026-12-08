/**
 * 三百七十批：Xmigrate 排序表头键盘可达——五处 th.sortable 此前纯 @click，
 * RT/QRT 平台表头早已 tabindex+Enter/Space+aria-sort，自制表孤岛未跟上。
 * 五百二十九批 W-C：作业表换壳 QRT rows 型（DiagView/HealthReport 525 同款消费形态）——
 * 表头键盘可达整体由内核 sortable 表头承接，本守卫随壳迁为「消费方传 sortable +
 * 内核表头 tabindex/Enter/Space/aria-sort 机制在位」双断言（用例语义不变）。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const v = readFileSync(join(__dirname, '../views/XmigrateView.vue'), 'utf-8');
const qrt = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');

describe('Xmigrate 排序表头键盘可达（370 批，529 随壳迁 QRT）', () => {
  it('消费方传 sortable；内核表头 tabindex+Enter/Space+aria-sort 机制在位', () => {
    expect(v, '作业表必须以 sortable 启用内核排序表头').toMatch(
      /<DataGrid v-else-if="jobs\.length" ref="qrtRef" :cols="XM_COLS" :rows="jobRows" sortable/,
    );
    /* 单引擎重构：表头排序键盘可达由 isColSortable(c) 与 ariaSortOf(c)（内部读 dispChain）统一承接 */
    expect(qrt, '内核表头 aria-sort 绑定').toContain(':aria-sort="ariaSortOf(c)"');
    expect(qrt, 'ariaSortOf 读 dispChain').toMatch(/function ariaSortOf\(c: string\)[\s\S]*?dispChain\.value\[0\]\?\.f === c/);
    expect(qrt, '内核表头 Enter').toContain('@keydown.enter.prevent.stop="isColSortable(c) && onSort(i)"');
    expect(qrt, '内核表头 Space').toContain('@keydown.space.prevent.stop="isColSortable(c) && onSort(i)"');
    expect(qrt, '内核表头 tabindex').toContain(':tabindex="isColSortable(c) ? 0 : undefined"');
  });
});
