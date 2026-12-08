/* 1.0.141 「未选索引」空态出口继续收口：优化向导与索引设置两页此前只有一句
 * 指引（且向导文案写「右上角」与真实入口不符），没有任何可点动作。
 * 判据：
 * ① 索引设置空态：「选择索引」→ 顶栏选择器事件；
 * ② 优化向导空态：未选索引→「选择索引」事件；已选索引→「扫描当前索引」
 *    一步回填 target 并显式触发 scan（不改变本页「不跟随」的写类口径）；
 * ③ 向导文案不再指向不存在的「右上角」选择器。 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const SRC = join(__dirname, '..');
const read = (p: string) => readFileSync(join(SRC, p), 'utf-8');

describe('1.0.141 索引设置 / 优化向导空态出口', () => {
  it('索引设置：请选择要热更的索引 → 选择索引 CTA', () => {
    const s = read('views/IndexSettingsView.vue');
    expect(s).toContain('action-text="选择索引"');
    expect(s).toContain("@action=\"store.emit('focus-index-picker')\"");
  });

  it('优化向导：未选→选择索引；已选→一步回填并扫描', () => {
    const s = read('views/IndexOptimizerView.vue');
    expect(s).toContain(':action-text="store.pickedIdx ? \'扫描当前索引\' : \'选择索引\'"');
    expect(s).toContain('@action="onEmptyCta"');
    expect(s).toMatch(/function onEmptyCta\(\) \{[\s\S]*?store\.emit\('focus-index-picker'\)[\s\S]*?\}/);
    expect(s).toMatch(/target\.value = store\.pickedIdx;[\s\S]*?scan\(\)/);
  });

  it('向导文案与真实入口一致（不再说「右上角」）', () => {
    const s = read('views/IndexOptimizerView.vue');
    expect(s).not.toContain('在右上角选择目标索引');
    expect(s).toContain('顶栏');
  });
});
