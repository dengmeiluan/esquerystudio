/* 1.0.144：索引工作区表格「滚动区 → 状态行」白缝修复。
 * 现象：`maxHeight` 默认 420px 把表体滚动区截住，而 `.rt-wrap-shell` 仍撑满面板，
 * 壳内余高（实测 ~95px）变成状态行上方的白缝（产线截图圈出）。
 * 修法：两处结果表显式 `max-height="100%"`——滚动区吃掉壳体余高，状态行紧贴滚动区，
 * 卡片与面板同高，白缝清零。内核伸展/240px 地板契约保持（rtAutoFit562/1355 锁）。 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const SRC = join(__dirname, '..');
const read = (p: string) => readFileSync(join(SRC, p), 'utf-8');

describe('1.0.144 索引工作区表格填满面板（白缝清零）', () => {
  it('文档/查询两处结果表都显式 max-height="100%"', () => {
    const ih = read('views/IndexHubView.vue');
    const docsTag = ih.match(/<DataGrid ref="docsTbl"[\s\S]*?>/)?.[0] ?? '';
    expect(docsTag).toContain('max-height="100%"');
    const qryTag = ih.match(/<DataGrid ref="qryTbl"[\s\S]*?>/)?.[0] ?? '';
    expect(qryTag).toContain('max-height="100%"');
  });

  it('负控：摘掉文档表的 max-height → 判据必须红', () => {
    const ih = read('views/IndexHubView.vue');
    const broken = ih.replace(/(<DataGrid ref="docsTbl"[\s\S]*?)max-height="100%"/, '$1');
    expect(broken, '负控必须真的改掉模板').not.toBe(ih);
    const tag = broken.match(/<DataGrid ref="docsTbl"[\s\S]*?>/)?.[0] ?? '';
    expect(tag).not.toContain('max-height="100%"');
  });
});
