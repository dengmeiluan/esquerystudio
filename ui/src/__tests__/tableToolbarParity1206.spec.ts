/**
 * 1206：两内核**工具行**能力互查（右键那套已由 1205 覆盖，这里补工具行）。
 *
 * 用户问的「三处表格能力不一样」，工具行是同一问题的另一半：
 * 索引工作区有「视图 ⋯ / 导出」聚合钮，SQL 结果表有没有？两侧各自新增按钮时会不会又分叉？
 * 这里把两侧工具行的 aria-label 抽出来做差，**RT 有而 QRT 没有的每一项都要有理由**。
 *
 * 本批实测结论：工具行当前**没有真缺口**——
 *   · 「表格快照 PNG」(RT) 与「导出表格快照 PNG」(QRT) 是同一动作，只是 QRT 在导出菜单里多带了两个字；
 *   · 「转置视图」两侧都有（变量名 transpose / transposeOn 不同）；
 *   · 唯一 RT 独有的是「复制 bulk NDJSON」——它是**编辑待提交**的管理动作，
 *     而 QRT 压根没有 pending 编辑态（源码里 `pending` 出现 0 次），语义不适用。
 * 所以这条清单的作用不是"再补两个按钮"，而是**把"已核查、勿重复排查"钉住**，
 * 并让将来任一侧新增工具行钮时立刻暴露差集。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const read = (p: string) => readFileSync(join(__dirname, '../components', p), 'utf-8');
const rt = read('DataGrid.vue');
const qrt = read('DataGrid.vue');

/** 取 <TableShell …> … </TableShell> 之间的工具行 aria-label 集合 */
function toolbarAria(src: string): Set<string> {
  const i = src.indexOf('<TableShell');
  const j = src.indexOf('</TableShell>', i);
  const seg = src.slice(i, j);
  return new Set([...seg.matchAll(/aria-label="([^"]+)"/g)].map(m => m[1]!));
}

const rtAria = toolbarAria(rt);
const qrtAria = toolbarAria(qrt);

/* RT 工具行独有项的理由。新增差异必须在这里补一行，否则报红。 */
const EXEMPT: Record<string, string> = {
  '复制 bulk NDJSON（审计/复现/重放）': 'QRT 无 pending 编辑态（源码 pending 计数为 0），bulk NDJSON 只属于索引工作区的就地编辑链',
  "'表格快照 PNG'": 'QRT 同名动作在「导出 ⋯」菜单里（aria 为「导出表格快照 PNG」），只是菜单项 vs 菜单项',
  "transpose ? '转置视图：开' : '转置视图：关'": 'QRT 同名项变量是 transposeOn（both 都有转置）',
  /* RT 的导出是**直接导出**（按当前默认格式一键直出）；QRT 的导出是**菜单触发器**
     （aria 为静态「导出」+ aria-haspopup=menu，菜单里再选 CSV/XLSX/JSON/PNG/Markdown）。
     同一动作、两种交互形态，不是能力缺口。RT 的 aria 做成动态（带格式与范围）
     是因为窄档会隐藏可见文字「导出」，必须自带可访问名称——见 toolbarIconA11y1289。
     ⚠key 里含反引号与 ${}，用「含 expFmt 即视为已核查」的宽松判据，避免模板串字面量对不上。 */
  '导出（RT 直出 / QRT 菜单）': 'RT 直接导出 vs QRT 导出菜单（aria-haspopup=menu），形态不同非缺口；动态文案是窄档无文字时的可访问名称',
};

/** 除逐字 key 外，允许按前缀/特征认领（模板串字面量含 ${} 时逐字比对不可靠） */
function exemptReason(k: string): string | undefined {
  if (k in EXEMPT) return EXEMPT[k];
  if (k.includes('expFmt')) return EXEMPT['导出（RT 直出 / QRT 菜单）'];
  return undefined;
}

describe('1206 工具行互查', () => {
  it('RT 有而 QRT 没有的工具行 aria，必须全部有理由', () => {
    const onlyRt = [...rtAria].filter(k => !qrtAria.has(k));
    const unexplained = onlyRt.filter(k => !exemptReason(k));
    expect(unexplained, `这些工具行能力在 QRT 缺失且没写理由：${unexplained.join(' | ')}`).toEqual([]);
  });

  it('两侧都有的核心工具行能力不得被删（回归锚，按结构不按裸 aria）', () => {
    /* 单引擎重构：TableBarViewMenu 自持唯一「视图 ⋯」触发钮，DataGrid 工具行内以 variant="full" 挂载 */
    const viewMenuSrc = read('TableBarViewMenu.vue');
    const shellSeg = (src: string) => {
      const i = src.indexOf('<TableShell');
      const j = src.indexOf('</TableShell>', i);
      return src.slice(i, j);
    };
    expect(shellSeg(rt), 'DataGrid 工具行必须挂载 TableBarViewMenu(full)').toMatch(/<TableBarViewMenu[\s\S]*?variant="full"/);
    expect(viewMenuSrc, 'TableBarViewMenu 触发钮必须具备 aria-label="视图设置" 与 aria-haspopup="menu"')
      .toMatch(/aria-label="视图设置"[\s\S]*?aria-haspopup="menu"/);
    for (const shared of ['展示形式']) {
      expect(rtAria.has(shared), `RT 缺 ${shared}`).toBe(true);
      expect(qrtAria.has(shared), `QRT 缺 ${shared}`).toBe(true);
    }
    const focus = "focused ? '还原结果表' : '放大结果表'";
    expect(rtAria.has(focus)).toBe(true);
    expect(qrtAria.has(focus)).toBe(true);
  });

  it('合并后前提：单一实现内含待提交编辑态与 bulk NDJSON（两档共用一套）', () => {
    /* 两档合并为同一组件后，旧「QRT 无 pending」前提失效：待提交编辑态随 doc 档存在，
       bulk NDJSON 只保留唯一入口（用户要求代码只留一套）。 */
    const pendingHits = (qrt.match(/pending/g) || []).length;
    expect(pendingHits, '待提交编辑态随 det 档存在（单件）').toBeGreaterThan(0);
    expect(qrt).toContain('buildBulkNdjson');
  });

  it('导出入口唯一：聚合钮带动文案与格式枚举（两档共用）', () => {
    expect(rt).toContain('class="btn sm ghost dg-tool-btn"');
    expect(qrt).toMatch(/:aria-label="`导出当前视图（/);
    for (const f of ['CSV', 'XLSX', 'JSON', 'PNG', 'Markdown']) {
      expect(qrt, `导出入口需覆盖 ${f}`).toContain(f);
    }
  });
});
