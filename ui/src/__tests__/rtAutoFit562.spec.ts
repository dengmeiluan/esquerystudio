/**
 * 五百六十二批补遗·用户产线实报④:分页 10/页 只渲染 10 行,RT 滚动视口(dg-wrap-shell
 * flex:1)强制吃满结果区,表格下方一大片空白(横滚条与「双击编辑」提示行飘在容器底沿)。
 *
 * 修法=滚动壳改「贴合内容+上限收缩」:flex:0 1 auto——数据少时壳高=内容高(状态栏/
 * 提示行/横滚条全部贴到最后一行下面),数据多时被 flex-shrink 压回可用空间、dg-wrap
 * 内部滚动不变。回顶钮(absolute 锚壳)与 thead 吸顶零触;QRT 根非 flex 布局不适用备案。
 *
 * 高度红线自证:flex:0 1 auto 的高度由内容决定,内容(行数×行高)不因壳高变化——
 * 无 rAF 正反馈回路;数据多时收缩上限=父级剩余空间(flex-shrink 语义),链路确定。
 *
 * 源码锁口径(focusSurface401 同理由):flex 形态契约落源文本最稳。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const SRC = join(__dirname, '..');
const rt = readFileSync(join(SRC, 'components/DataGrid.vue'), 'utf-8');

describe('562 实报④:RT 滚动壳贴合内容(数据少不再撑出大片空白)', () => {
  it('dg-wrap-shell 撑满结果区（1365 回合：底纹已有，空区不再是死白）', () => {
    /* 单引擎 DataGrid：.dg-wrap-shell 基座持 position: relative，
       doc / fill 档通过子选择器赋予 flex: 1 1 auto; min-height: 0; display: flex; flex-direction: column */
    expect(rt).toMatch(/\.dg-wrap-shell\s*\{\s*position:\s*relative;\s*\}/);
    expect(rt).toMatch(
      /\.dg\.dg-doc > \.dg-wrap-shell,\s*\.dg\.dg-fill > \.dg-wrap-shell\s*\{\s*flex:\s*1 1 auto;\s*min-height:\s*0;\s*display:\s*flex;\s*flex-direction:\s*column;\s*\}/,
    );
  });
  it('dg-wrap 滚动视口形态零触(overflow/flex:1 在壳内仍吃满壳)', () => {
    expect(rt).toMatch(
      /\.dg\.dg-doc > \.dg-wrap-shell > \.dg-wrap,\s*\.dg\.dg-fill > \.dg-wrap-shell > \.dg-wrap\s*\{\s*flex:\s*1 1 auto;\s*min-height:\s*0;\s*\}/,
    );
    expect(rt).toMatch(/(?:^|\n)\.dg-wrap\s*\{[^}]*overflow:\s*auto;/);
  });
});
