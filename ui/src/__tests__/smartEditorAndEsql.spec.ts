import { describe, it, expect } from 'vitest';
import { createApp, h, nextTick } from 'vue';
import { createPinia } from 'pinia';
import { repairJson, jsonErrorPosition, diagnoseJsonVersionHints } from '../utils/jsonc';
import { computeEsCaps } from '../utils/version';
import {
  ESQL_COMMANDS,
  ESQL_FUNCTIONS,
  esqlTemplatesFor,
  formatEsql,
  lintEsql,
} from '../utils/esqlAssist';
import DataGrid from '../components/DataGrid.vue';

describe('Step 5：JSON 智能纠错 + ES|QL 辅助引擎 + DataGrid 统一批量操作插槽', () => {
  it('repairJson 一键修复注释、中文弯引号、单引号、裸键名、尾逗号与缺失闭合括号', () => {
    const broken = `{
      // 注释行
      # Kibana 风格注释
      query: {
        'term': { “status”: 'ACTIVE', },
      },
    `;
    const res = repairJson(broken);
    expect(res.ok).toBe(true);
    expect(res.changes).toContain('移除注释');
    expect(res.changes).toContain('修正中文弯引号');
    expect(res.changes).toContain('单引号转双引号');
    expect(res.changes).toContain('补全键名双引号');
    expect(res.changes).toContain('去除尾逗号');
    expect(res.changes).toContain('补齐闭合括号');
    const parsed = JSON.parse(res.fixed);
    expect(parsed).toEqual({ query: { term: { status: 'ACTIVE' } } });

    /* 保护双引号内部单引号不被破坏 */
    const withInnerQuote = `{ title: "O'Reilly's Guide", }`;
    const res2 = repairJson(withInnerQuote);
    expect(res2.ok).toBe(true);
    expect(JSON.parse(res2.fixed)).toEqual({ title: "O'Reilly's Guide" });
  });

  it('jsonErrorPosition 与 diagnoseJsonVersionHints 精确报错定位并给出多版本提示', () => {
    const src = '{\n  "a": 1,\n  "b": ]';
    expect(jsonErrorPosition(src, 'Unexpected token ] in JSON at position 18')).toEqual({ line: 3, col: 7 });
    expect(jsonErrorPosition(src, 'JSON.parse: expected value at line 3 column 8')).toEqual({ line: 3, col: 8 });

    const caps710 = computeEsCaps('7.10.2');
    const hints = diagnoseJsonVersionHints('{"knn": {"field": "vec"}, "retriever": {"rrf": {}}, "runtime_mappings": {}}', caps710);
    expect(hints.length).toBe(3);
    expect(hints.join(' ')).toContain('knn');
    expect(hints.join(' ')).toContain('RRF');
    expect(hints.join(' ')).toContain('runtime_mappings');

    const caps815 = computeEsCaps('8.15.0');
    expect(diagnoseJsonVersionHints('{"knn": {}, "retriever": {}, "runtime_mappings": {}, "semantic": {}}', caps815)).toEqual([]);
  });

  it('esqlAssist 正确格式化管道、校验语法/版本并生成索引绑定模板', () => {
    expect(ESQL_COMMANDS.length).toBeGreaterThanOrEqual(15);
    expect(ESQL_FUNCTIONS.length).toBeGreaterThanOrEqual(18);

    const formatted = formatEsql('FROM "orders-2026" | WHERE status == "ok|done" | STATS cnt = COUNT(*) BY region | LIMIT 20');
    expect(formatted).toBe('FROM "orders-2026"\n| WHERE status == "ok|done"\n| STATS cnt = COUNT(*) BY region\n| LIMIT 20');

    const issuesOld = lintEsql('FROM "orders" | WHERE status == "open"', computeEsCaps('7.17.9'));
    expect(issuesOld.some(i => i.message.includes('8.11+'))).toBe(true);
    expect(issuesOld.some(i => i.message.includes('LIMIT'))).toBe(true);

    const issuesSyntax = lintEsql('SELECT * FROM orders |', computeEsCaps('8.13.0'));
    expect(issuesSyntax.filter(i => i.severity === 'error').length).toBeGreaterThanOrEqual(2);

    const tpls = esqlTemplatesFor('research_report', [
      { path: 'publish_time', type: 'date' },
      { path: 'region', type: 'keyword' },
      { path: 'amount', type: 'double' },
    ]);
    expect(tpls.length).toBeGreaterThanOrEqual(4);
    expect(tpls[1]!.query).toContain('"research_report"');
    expect(tpls[1]!.query).toContain('AVG(amount)');
    expect(tpls[1]!.query).toContain('BY region');
  });

  it('DataGrid 统一批量操作条暴露 #batch-actions 作用域槽并可响应勾选与清除', async () => {
    const host = document.createElement('div');
    document.body.appendChild(host);
    let batchCount = 0;
    const app = createApp({
      render: () => h(
        DataGrid,
        {
          cols: ['名称', '状态'],
          rows: [['idx-a', 'green'], ['idx-b', 'yellow']],
          selectable: true,
        },
        {
          'batch-actions': ({ count, clear }: { count: number; clear: () => void }) =>
            h('button', {
              type: 'button',
              class: 'test-batch-btn',
              onClick: () => { batchCount = count; clear(); },
            }, `批量处理(${count})`),
        },
      ),
    });
    try {
      app.use(createPinia());
      app.mount(host);
      await nextTick();
      expect(host.querySelector('.test-batch-btn')).toBeNull();
      const firstRowChk = host.querySelector('tbody [role="checkbox"]') as HTMLElement;
      expect(firstRowChk).toBeTruthy();
      firstRowChk.click();
      await nextTick();
      const btn = host.querySelector('.test-batch-btn') as HTMLButtonElement;
      expect(btn).toBeTruthy();
      expect(btn.textContent).toContain('批量处理(1)');
      btn.click();
      await nextTick();
      expect(batchCount).toBe(1);
      expect(host.querySelector('.test-batch-btn')).toBeNull();
    } finally {
      app.unmount();
      host.remove();
    }
  });
});
