import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { createApp, h, nextTick } from 'vue';
import { createPinia } from 'pinia';
import { createRouter, createMemoryHistory } from 'vue-router';
import MappingFieldTree from '../components/MappingFieldTree.vue';
import { QUICK_TASKS, resolveQuickTaskField, quickTaskDsl } from '../utils/queryHub';
import { ES_ENDPOINTS, filterEndpoints } from '../utils/esEndpoints';
import { bodyKindForPath } from '../utils/dslCompletionContext';

describe('Step 6：Mapping 字段类型分面 + ES 8/9 向量/RRF/Runtime 场景 + 现代端点目录', () => {
  it('MappingFieldTree 渲染字段类型分面芯片并支持按类型快筛', async () => {
    const host = document.createElement('div');
    document.body.appendChild(host);
    const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/:pathMatch(.*)*', component: { template: '<div />' } }] });
    const app = createApp({
      render: () => h(MappingFieldTree, {
        index: 'docs_vec',
        properties: {
          title: { type: 'text' },
          status: { type: 'keyword' },
          created_at: { type: 'date' },
          embedding: { type: 'dense_vector', dims: 768 },
        },
      }),
    });
    try {
      app.use(createPinia());
      app.use(router);
      app.mount(host);
      await nextTick();

      const chips = [...host.querySelectorAll('.mft-fchip')] as HTMLButtonElement[];
      expect(chips.length).toBeGreaterThanOrEqual(4);
      const vecChip = chips.find(c => c.textContent?.includes('dense_vector'));
      expect(vecChip).toBeTruthy();
      expect(vecChip!.classList.contains('vec')).toBe(true);

      vecChip!.click();
      await nextTick();
      const rows = host.querySelectorAll('tbody tr');
      expect(rows.length).toBe(1);
      expect(rows[0]!.textContent).toContain('embedding');
    } finally {
      app.unmount();
      host.remove();
    }
  });

  it('queryHub 支持 vector 角色解析与 kNN / RRF / Runtime Fields 快速任务', () => {
    const fields = [
      { path: 'title', type: 'text' },
      { path: 'embedding', type: 'dense_vector' },
    ];
    expect(resolveQuickTaskField(fields, 'vector')).toBe('embedding');
    const knnTask = QUICK_TASKS.find(t => t.k === 'knn-vector')!;
    const rrfTask = QUICK_TASKS.find(t => t.k === 'hybrid-rrf')!;
    const rtTask = QUICK_TASKS.find(t => t.k === 'runtime-field')!;
    expect(knnTask).toBeTruthy();
    expect(rrfTask).toBeTruthy();
    expect(rtTask).toBeTruthy();

    const knn = quickTaskDsl(knnTask, '', fields);
    expect(knn.dsl).toContain('"embedding"');
    expect(knn.dsl).toContain('"knn"');

    const rrf = quickTaskDsl(rrfTask, '固态电池', fields);
    expect(rrf.dsl).toContain('"rrf"');
    expect(rrf.dsl).toContain('"embedding"');
    expect(rrf.dsl).toContain('"title"');

    const rt = quickTaskDsl(rtTask, '', fields);
    expect(rt.dsl).toContain('"runtime_mappings"');
  });

  it('esEndpoints 与 bodyKindForPath 覆盖 ES|QL / Async Search / PIT / Data Streams / Inference', () => {
    expect(ES_ENDPOINTS.some(e => e.path === '/_query')).toBe(true);
    expect(ES_ENDPOINTS.some(e => e.path === '/_async_search/{id}')).toBe(true);
    expect(ES_ENDPOINTS.some(e => e.path === '/_data_stream')).toBe(true);
    expect(ES_ENDPOINTS.some(e => e.path === '/_inference')).toBe(true);
    expect(filterEndpoints('data_stream').length).toBeGreaterThanOrEqual(3);
    expect(bodyKindForPath('/_query', 'POST')).toBe('sql-body');
    expect(bodyKindForPath('/_pit', 'DELETE')).toBe('none');
  });

  it('Step 7：统一 .facet-bar 单源多维快筛条覆盖 Aliases/Snapshots/Tasks，Tasks 支持批量安全中止，ClusterSettings 支持仅看已配置/已改', () => {
    const read = (rel: string) => readFileSync(resolve(__dirname, '..', rel), 'utf8');
    const theme = read('theme.css');
    expect(theme).toContain('.facet-bar');
    expect(theme).toContain('.facet-chip');

    const aliases = read('views/AliasesView.vue');
    expect(aliases).toContain('class="facet-bar"');
    expect(aliases).toContain('aliasFacet');
    expect(aliases).not.toContain('.alv-facets');

    const snapshots = read('views/SnapshotsView.vue');
    expect(snapshots).toContain('facet-bar sv-facets');
    expect(snapshots).toContain('stateFilter');

    const tasks = read('views/TasksView.vue');
    expect(tasks).toContain('facet-bar tv-facets');
    expect(tasks).toContain('batchCancelVisible');
    expect(tasks).toContain("level: 'critical'");

    const cs = read('views/ClusterSettingsView.vue');
    expect(cs).toContain('onlyConfigured');
    expect(cs).toContain('configuredCount');
  });
});
