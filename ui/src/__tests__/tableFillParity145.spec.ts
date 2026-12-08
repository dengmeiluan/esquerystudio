/* 1.0.145：DataGrid 宿主契约门禁（防「fill 半套」回潮）。
 * 实报：查询工作台/数据浏览器等填满型表格只开 `fill`、没给 `max-height="100%"`，
 * 内核默认 420px 上限把滚动区截住 → 滚动区与状态行之间白缝（IndexHub/Browser 已实修）。
 * 本门禁把两条宿主契约变成 CI 事实：
 *  ① 任何 `fill` 表必须同时 `max-height="100%"`（填满 = 内核壳体拉伸 + 滚动区上限 100%）；
 *  ② 任何非 mini 结果表（doc/matrix）必须带快筛能力（searchable 或 host 驱动的 quick-filter），
 *     数据多必须能就地定位，不允许只做展示。 */
import { describe, it, expect } from 'vitest';
import { readFileSync, readdirSync } from 'node:fs';
import { join } from 'node:path';

const SRC = join(__dirname, '..');
const files = [
  ...readdirSync(join(SRC, 'views')).filter(f => f.endsWith('.vue')).map(f => join('views', f)),
  ...readdirSync(join(SRC, 'components')).filter(f => f.endsWith('.vue')).map(f => join('components', f)),
];

function tags(): { file: string; tag: string }[] {
  const out: { file: string; tag: string }[] = [];
  for (const rel of files) {
    const s = readFileSync(join(SRC, rel), 'utf-8');
    for (const m of s.matchAll(/<DataGrid\b[\s\S]*?>/g)) out.push({ file: rel, tag: m[0] });
  }
  return out;
}
const isMini = (t: string) => /mode="mini"/.test(t);
const has = (t: string, attr: string) => new RegExp('(^|\\s):?' + attr + '(\\s|=|$|>)').test(t);

describe('1.0.145 DataGrid 宿主契约门禁', () => {
  it('① fill 表必须同时给 max-height="100%"（缺一即白缝）', () => {
    const bad = tags().filter(({ tag }) => has(tag, 'fill') && !/max-height="100%"/.test(tag)).map(x => x.file);
    expect(bad, 'fill 档缺 max-height="100%"：' + bad.join(', ')).toEqual([]);
  });

  it('② 非 mini 结果表必须带快筛（searchable 或 quick-filter）', () => {
    const bad = tags()
      .filter(({ tag }) => !isMini(tag))
      .filter(({ tag }) => !has(tag, 'searchable') && !has(tag, 'quick-filter'))
      .map(x => x.file);
    expect(bad, '结果表缺快筛接线：' + bad.join(', ')).toEqual([]);
  });

  it('负控：摘掉查询工作台的 max-height 与数据浏览器的 fill → 两条判据分别红', () => {
    const dq = readFileSync(join(SRC, 'views/DslQueryView.vue'), 'utf-8');
    const brokenFill = dq.replace(/\n\s+max-height="100%"/, '');
    expect(brokenFill, '负控必须真的改掉模板').not.toBe(dq);
    const tag = brokenFill.match(/<DataGrid ref="resultTbl"[\s\S]*?>/)?.[0] ?? '';
    expect(has(tag, 'fill')).toBe(true);
    expect(/max-height="100%"/.test(tag), '摘掉后必须不满足①').toBe(false);

    const bw = readFileSync(join(SRC, 'views/BrowserView.vue'), 'utf-8');
    const brokenBw = bw.replace(/\n\s+fill\n/, '\n');
    expect(brokenBw).not.toBe(bw);
    expect(has(brokenBw.match(/<DataGrid[\s\S]*?>/)?.[0] ?? '', 'fill')).toBe(false);
  });
});
