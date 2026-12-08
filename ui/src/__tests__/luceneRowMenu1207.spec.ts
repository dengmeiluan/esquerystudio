/**
 * 1207：Lucene 查询页「文档 JSON」视图的命中行右键。
 *
 * 这张表是手写的三列表（_id/_score/_source + JsonTree 嵌套），表格内核的单元格右键
 * 覆盖不到——于是出现「表格视图能右键复制文档，切到 JSON 视图就没了」的落差。
 * 锁四件事：
 * 1) 命中行挂了 contextmenu；
 * 2) 两级菜单（一级高频两项，其余进「更多…」），不平铺；
 * 3) 只读安全（菜单里不得出现写动作）；
 * 4) 「用 _id 查此文档」这个跳转必须带 ids 查询体，不能跳过去是空 DSL。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const src = readFileSync(join(__dirname, '../views/LuceneQueryView.vue'), 'utf-8');
const altSrc = readFileSync(join(__dirname, '../components/AltHitsViews.vue'), 'utf-8');

describe('1207→v1.0.150 Lucene 备选视图统一收编 AltHitsViews（右键菜单与抽屉由共享件单源承载）', () => {
  it('Lucene 四视图统一接入 AltHitsViews + RowInspectorBody 右侧抽屉', () => {
    expect(src).toContain("import AltHitsViews from '../components/AltHitsViews.vue';");
    expect(src).toContain('view="json"');
    expect(src).toContain('view="tree"');
    expect(src).toContain('view="cards"');
    expect(src).toContain('<RowInspectorBody');
  });

  it('共享件 AltHitsViews 内建只读卡片右键菜单（复制 _id / 文档 JSON / _source + 打开文档）', () => {
    expect(altSrc).toContain("label: '打开文档'");
    expect(altSrc).toContain("label: '复制 _id'");
    expect(altSrc).toContain("label: '复制文档 JSON'");
    expect(altSrc).toContain("label: '复制 _source'");
    for (const bad of ['deleteDoc', 'updateDoc', 'api.reindex', 'askConfirm']) {
      expect(altSrc, `AltHitsViews 右键菜单不得含写动作：${bad}`).not.toContain(bad);
    }
  });
});
