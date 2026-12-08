/* 1.0.140 无索引空态的可点击出口：空态不再只写「先在顶栏选择一个索引」而没有动作。
 * 链路：页面 EmptyState action → store.emit('focus-index-picker') → TopBar watch
 * （store.eventBus）→ NSelect.focus() 展开候选。索引工作区空态则直接「打开索引列表」。
 * 锁五段接线（源码锚，行为由 EmptyState 既有 action 测试 + 实机截图复核覆盖）。 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const SRC = join(__dirname, '..');
const read = (p: string) => readFileSync(join(SRC, p), 'utf-8');

describe('1.0.140 无索引空态 CTA（选择索引 / 打开索引列表）', () => {
  it('TopBar 监听 focus-index-picker：聚焦并受控展开顶栏选择器', () => {
    const top = read('components/TopBar.vue');
    expect(top).toMatch(/watch\(\(\) => store\.eventBus/);
    expect(top).toContain("if (ev?.name !== 'focus-index-picker') return;");
    expect(top).toContain('idxSelRef.value?.focus?.();');
    expect(top, '仅聚焦不展开会停在下拉关闭态').toContain('idxShow.value = true;');
    expect(top).toContain('v-model:show="idxShow"');
  });

  it('三处「先在顶栏选择一个索引」空态提供 action → store.emit', () => {
    for (const f of ['views/DslQueryView.vue', 'views/LuceneQueryView.vue', 'views/MappingView.vue']) {
      const s = read(f);
      expect(s, `${f} 缺 action-text`).toContain('action-text="选择索引"');
      expect(s, `${f} 缺事件接线`).toContain("@action=\"store.emit('focus-index-picker')\"");
    }
  });

  it('索引工作区空态一键打开索引列表（不改变持久化偏好，仅本次打开）', () => {
    const ih = read('views/IndexHubView.vue');
    expect(ih).toContain('action-text="打开索引列表" @action="listOpen = true"');
  });
});
