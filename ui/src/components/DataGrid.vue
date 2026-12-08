<template>
  <!-- 全站唯一统一数据表格引擎（DataGrid）：doc / matrix / mini 共享单一渲染管线、单一 <table> 与单一 .dg-* 视觉体系 -->
  <FocusableSurface
    v-bind="$attrs"
    :pane-id="docMode ? 'rt.table' : 'qrt.table'"
    title="结果表"
    headless
    :class="{
      'dg-fs-fill': fill,
      'dg-fs-body-hidden': fill && bodyHidden && !hasBuiltInAlt && !hasDefaultSlot,
      'dg-fs-compact': compactMode && !fill,
    }"
    :enabled="focused"
    @update:enabled="focused = $event"
  >
    <div
      ref="rootEl"
      class="dg"
      :class="{
        'dg-doc': docMode,
        'dg-compact': compactMode,
        'dg-fill': fill,
        'dg-body-hidden': bodyHidden,
        'dg-has-alt': hasBuiltInAlt || (bodyHidden && hasDefaultSlot),
        'is-hscrolled': hScrolled,
      }"
      data-flex-fill
      :tabindex="compactMode && !miniDbxOn ? undefined : -1"
      role="region"
      :aria-label="regionAriaLabel"
      @keydown="onGridKeydown"
      @keydown.esc="onEscBlur"
      @keydown.ctrl.f.prevent="openSearch"
      @focus="tblFocus = true"
      @blur="tblFocus = false"
    >
      <!-- 结果内查找（非 searchable 档按 Ctrl+F 唤出；searchable 档直接聚焦常驻 SearchFilterBar） -->
      <template v-if="searchOpen && !searchable">
        <HitNav
          v-model="searchKw"
          :count="searchMatches.length"
          :current="searchCur"
          class="dg-hn"
          placeholder="结果内查找…"
          @next="searchNext"
          @prev="searchPrev"
          @keydown.esc.stop="closeSearch"
        />
        <span
          v-if="renderTruncated"
          class="dg-search-note mono"
          v-tip="`结果已截断渲染——查找仅覆盖已渲染的前 ${renderRows.length} 行`"
        >≈ 前 {{ renderRows.length }} 行</span>
      </template>

      <!-- 获焦快捷键轻提示（仅完整表格获焦且有数据时浮现） -->
      <Tip
        v-if="!compactMode && tblFocus && renderRows.length"
        long
        text="表格已获焦：↑↓ 切换行、Home/End 跳首末行、Ctrl+C 复制行 JSON、Ctrl+F 结果内查找、Esc 退出；滚动到底自动加载后续行"
      >
        <span class="dg-kbd-float mono">↑↓ Home/End · Ctrl+F</span>
      </Tip>

      <!-- 统一工具行（完整工具行 barOn 或轻量工具行 lightBarOn，同一 TableShell 单源） -->
      <TableShell
        v-if="barOn || lightBarOn"
        :bare="compactMode && !barOn"
        :filter-mode="filterModeLive"
        @bar-contextmenu="barOn ? openBarMenu($event) : undefined"
      >
        <template #bar-left>
          <!-- 视图档分段（表格 / JSON / Tree / 卡片） -->
          <div v-if="viewSegOn" class="seg dg-view-seg" role="group" aria-label="展示形式">
            <button type="button" :class="{ on: effView === 'table' }" :aria-pressed="effView === 'table'" @click="altView = 'table'">表格</button>
            <button v-if="altJsonAvailable" type="button" :class="{ on: effView === 'json' }" :aria-pressed="effView === 'json'" @click="altView = 'json'">JSON</button>
            <button v-if="altTreeAvailable" type="button" :class="{ on: effView === 'tree' }" :aria-pressed="effView === 'tree'" @click="altView = 'tree'">Tree</button>
            <button v-if="altCardAvailable" type="button" :class="{ on: effView === 'cards' }" :aria-pressed="effView === 'cards'" @click="altView = 'cards'">卡片</button>
          </div>

          <slot name="bar-prepend" />

          <!-- 顶部分页器（doc 档或 pagerInHead=true） -->
          <Pagination
            v-if="pagerHeadOn"
            :page="activePage"
            :total-pages="activeTotalPages"
            :page-size="activePageSize"
            :disabled="pagerDisabled"
            @update:page="onPageChange"
            @update:page-size="onPageSizeChange"
          />

          <!-- 计数与耗时条 -->
          <span v-if="barOn && props.total != null" class="dg-coln mono">
            {{ sortedRows.length }}/{{ fmtNum(Number(props.total)) }}{{ props.totalGte ? '+' : '' }}<template v-if="props.took != null && props.took >= 0"> · <TookBadge :ms="props.took" /></template><template v-if="docMode && renderTruncated"> · 已渲染前 {{ renderRows.length }} 行（导出不受影响）</template><template v-if="docMode && props.totalGte">（命中数为下界）</template>
          </span>
          <span v-if="barOn && showColCount && !bodyHidden" class="dg-coln mono">{{ shownCols.length }}/{{ columns.length }} 列</span>

          <!-- 筛选态可见徽标（支持 AND/OR 切换与一键清除，含表头列筛行计数） -->
          <span
            v-if="activeFilterCount || activeInlineFilterCount"
            class="dg-filtered mono"
            v-tip="'仅筛选当前结果集（前端内存），不修改查询；要改查询条件请用单元格菜单「加入查询条件并重查」'"
          >
            已筛选 {{ activeFilterCount + activeInlineFilterCount }} 列 · {{ quickRows.length }}/{{ rawRows.length }} 行
            <button
              v-if="activeFilterCount"
              type="button"
              class="dg-fmode mono"
              :aria-label="'筛选组合档：' + filterModeLive + '（点击切换）'"
              v-tip="'多列筛选组合：' + filterModeLive + '（点击切换为 ' + (filterModeLive === 'AND' ? 'OR 任一列命中' : 'AND 全部命中') + '）'"
              @click="toggleFilterMode"
            >{{ filterModeLive }}</button>
            <button
              type="button"
              class="dg-filtered-clear"
              aria-label="清除全部筛选"
              v-tip="'清除全部筛选（含列筛行）'"
              @click="clearAllFiltersAndInline"
            >✕</button>
          </span>

          <!-- 全站统一快筛框（SearchFilterBar 单源：表态及 view-seg 备选视图均实时生效，宿主 hide-body 非表态不留死框） -->
          <SearchFilterBar
            v-if="searchable"
            v-show="!bodyHidden || viewSegOn"
            ref="qsearchRef"
            v-model="searchableKw"
            size="sm"
            clearable
            class="dg-qsearch"
            input-class="dg-qsearch-inp"
            :placeholder="effSearchPlaceholder"
            aria-label="快速过滤：跨可见列包含匹配"
            :matched="sortedRows.length"
            :total="rawRows.length"
            @enter="bridgeNext"
          />

          <!-- 内建刷新钮 -->
          <button
            v-if="refreshable"
            type="button"
            class="btn sm ghost dg-tool-btn"
            aria-label="刷新结果"
            v-tip="'刷新结果（重跑当前查询）'"
            @click="emit('refresh')"
          >
            <RotateCcw :size="13" /><span class="dg-tool-t">刷新</span>
          </button>
        </template>

        <template v-if="barOn || miniDbxOn || hasBarExtra || (compactMode && focusableOn)" #bar-right>
          <!-- doc 档：待提交更改气泡 + 一键提交 -->
          <n-popover v-if="docMode && pending.size" trigger="click" placement="top-end" :show="pendOpen" @update:show="pendOpen = $event">
            <template #trigger>
              <button type="button" class="dg-pend-chip" :class="{ committing }" v-tip="'待提交更改——点开预览/提交/撤销'">
                <Pencil :size="11" />
                <span class="dg-pend-chip-n mono">{{ pendingCount }}</span>
                <ChevronDown :size="11" />
              </button>
            </template>
            <div class="dg-pend-pop">
              <div class="dg-pend-pop-hd">
                <Pencil :size="12" /> 待提交更改
                <b class="dg-pend-pop-n mono">{{ pendingCount }}</b>
                <span class="dg-pend-pop-id mono" v-tip="pendItems[0]?.id || ''">{{ pendItems[0]?.id || '' }}</span>
              </div>
              <div v-if="committing" class="dg-pend-pop-prog mono">{{ commitProgress }}</div>
              <template v-else>
                <div class="dg-pend-pop-list">
                  <div v-for="it in pendItems" :key="it.id + ':' + it.field" class="dg-pend-pop-item">
                    <span class="dg-pend-pop-fld mono" v-tip="it.id + ' × ' + it.field">{{ it.field }}</span>
                    <span class="dg-pend-pop-vals mono"><s>{{ jstr(it.oldVal) }}</s><span class="dg-pend-pop-arr">→</span>{{ jstr(it.newVal) }}</span>
                    <button type="button" class="dg-pend-pop-undo" v-tip="'撤销此格更改'" @click="revertOne(it.id, it.field)">撤销</button>
                  </div>
                  <div v-if="pendingCount > pendItems.length" class="dg-pend-pop-more">… 共 {{ pendingCount }} 处，双击下一单元格继续追加</div>
                </div>
                <div class="dg-pend-pop-foot">
                  <button type="button" class="btn sm ghost" @click="previewOpen = true; pendOpen = false"><Search :size="12" /> 预览</button>
                  <button type="button" class="btn sm ghost" aria-label="复制 bulk NDJSON（审计/复现/重放）" v-tip="'复制 bulk NDJSON（审计/复现/重放）'" @click="copyBulkNdjson"><ClipboardList :size="12" /></button>
                  <span class="dg-pend-pop-sp"></span>
                  <button type="button" class="btn sm ghost" @click="revertAll()"><RotateCcw :size="12" /> 全部撤销</button>
                  <button type="button" class="btn sm primary" :disabled="committing" @click="pendOpen = false; commitPending()"><Send :size="11" /> 提交全部</button>
                </div>
              </template>
            </div>
          </n-popover>
          <button
            v-if="docMode && pending.size"
            type="button"
            class="dg-pend-mini-commit"
            :disabled="committing"
            v-tip="'提交全部待提交更改（表格聚焦时 Ctrl+S / Ctrl+Enter 同效）'"
            @click="commitPending()"
          >
            <Send :size="11" /> 提交
          </button>

          <!-- DBX 一键快捷入口（表头列筛行 / 实时值检视器：全路径 doc/matrix/miniDbx 统一直达，零二级菜单埋藏） -->
          <button
            v-if="dbxInlineOn && !bodyHidden"
            type="button"
            class="btn sm ghost dg-tool-btn dg-dbx-btn"
            :class="{ on: inlineFilterOn || activeInlineFilterCount > 0 }"
            data-test="dg-btn-inline-filter"
            :aria-pressed="inlineFilterOn"
            aria-label="切换表头列筛行"
            v-tip="'表头内联列筛行（支持 >100 / a..b / != / ~正则 / null；快捷键 /）'"
            @click="toggleInlineFilter(!inlineFilterOn)"
          >
            <ListFilter :size="13" /><span class="dg-tool-t">列筛</span>
            <span v-if="activeInlineFilterCount" class="dg-dbx-badge mono">{{ activeInlineFilterCount }}</span>
          </button>
          <button
            v-if="dbxInlineOn && !bodyHidden"
            type="button"
            class="btn sm ghost dg-tool-btn dg-dbx-btn"
            :class="{ on: inspectorOn }"
            data-test="dg-btn-inspector"
            :aria-pressed="inspectorOn"
            aria-label="切换单元格值检视器"
            v-tip="'底部单元格值检视器（解码 JSON / 时间戳 / 数值；快捷键 I）'"
            @click="inspectorOn = !inspectorOn"
          >
            <Eye :size="13" /><span class="dg-tool-t">检视</span>
          </button>

          <!-- 导出聚合浮层（NPopover raw 传送到 body，绝不裁切，与视图菜单互斥） -->
          <n-popover
            v-if="exportMenuOn"
            trigger="click"
            placement="bottom-end"
            :show-arrow="false"
            raw
            :show="expMenuOpen"
            @update:show="onExpMenuShow"
          >
            <template #trigger>
              <button
                ref="expBtnEl"
                type="button"
                :aria-label="`导出当前视图（${sortedRows.length} 行，CSV/XLSX/JSON/Markdown/PNG${selCount ? '，已勾选 ' + selCount + ' 行' : ''}）`"
                class="btn sm ghost dg-tool-btn"
                :class="{ on: expMenuOpen }"
                aria-haspopup="menu"
                :aria-expanded="expMenuOpen"
                v-tip="`导出当前视图（筛选/排序所见即所得，共 ${sortedRows.length} 行）—— CSV / XLSX / JSON / PNG / Markdown`"
                @click.stop="toggleExpMenu"
              >
                <FileDown :size="13" /><span class="dg-tool-t">导出 ▾</span>
              </button>
            </template>
            <div v-if="expMenuOpen" class="dg-menu" role="menu" aria-label="导出当前视图" style="background:var(--bg1)" @click.stop>
              <div class="dg-m-t">导出当前视图{{ selCount ? `（仅选中 ${selCount} 行）` : `（${sortedRows.length} 行）` }}</div>
              <button type="button" aria-label="导出当前视图 CSV" class="dg-mi" role="menuitem"
                v-tip="'导出当前视图 CSV（筛选/排序所见即所得）'" :disabled="!rawRows.length" @click="exportCsv(); closeMenus()">
                <span class="dg-mi-f">CSV</span> 通用表格
              </button>
              <button type="button" aria-label="导出当前视图 XLSX" class="dg-mi" role="menuitem"
                v-tip="'导出当前视图 XLSX（含 meta 页）'" :disabled="!rawRows.length" @click="exportXlsx(); closeMenus()">
                <span class="dg-mi-f">XLSX</span> Excel · 含 meta 页
              </button>
              <button type="button" aria-label="导出当前视图 JSON" class="dg-mi" role="menuitem"
                v-tip="'导出当前视图 JSON（与复制整表 JSON 同口径）'" :disabled="isEmpty" @click="exportJson(); closeMenus()">
                <span class="dg-mi-f">JSON</span> JSON · 矩阵
              </button>
              <button type="button" aria-label="导出表格快照 PNG" class="dg-mi" role="menuitem"
                v-tip="'导出表格快照 PNG（所见即所得截图）'" :disabled="isEmpty" @click="exportPng(); closeMenus()">
                <span class="dg-mi-f">PNG</span> PNG · 表格快照
              </button>
              <button type="button" aria-label="导出当前视图 Markdown" class="dg-mi" role="menuitem"
                v-tip="'导出当前视图 Markdown 表格'" :disabled="!rawRows.length" @click="exportMd(); closeMenus()">
                <span class="dg-mi-f">MD</span> Markdown · 表格
              </button>
              <button v-if="exportNdjsonOn" type="button" aria-label="导出当前视图 NDJSON" class="dg-mi" role="menuitem"
                v-tip="docMode ? '导出当前视图 NDJSON（每行一个文档：_id + _source）' : '导出当前视图 NDJSON（每行一个对象，键=可见列）'" :disabled="!rawRows.length" @click="exportNdjsonFile(); closeMenus()">
                <span class="dg-mi-f">NDJSON</span> 每行一对象
              </button>
            </div>
          </n-popover>

          <!-- 视图设置单触发钮（TableBarViewMenu 自持单一触发器与 NPopover，仅表态呈现防死控件） -->
          <TableBarViewMenu
            v-if="barOn && !bodyHidden"
            :open="viewMenuOpen"
            variant="full"
            :row-h="rowH"
            :row-h-label="rowHLabel"
            :set-row-h="setRowH"
            :widths-count="Object.keys(colWidths).length"
            :agg="aggOn"
            :transpose="transposeOn"
            :sem="semPref"
            :transpose-enabled="docMode || !isHits"
            transpose-tip="转置视图（列名做行、前 N 行做列）"
            :inline-filter="inlineFilterOn"
            :inline-filter-enabled="dbxInlineOn"
            :inspector="inspectorOn"
            :inspector-enabled="dbxInlineOn"
            @open-change="onViewMenuShow"
            @pick="closeMenus()"
            @reset-widths="resetColWidths()"
            @update:agg="toggleAggRow()"
            @update:transpose="toggleTranspose()"
            @update:sem="v => (semPref = v)"
            @update:inline-filter="v => toggleInlineFilter(v)"
            @update:inspector="v => (inspectorOn = v)"
          />

          <ColPicker
            v-if="barOn && !bodyHidden"
            :cols="columns"
            :selected="visibleCols"
            label="列选"
            :types="cpTypes"
            @update:selected="visibleCols = $event"
            @locate="locateCol"
          />

          <TablePresetMenu
            v-if="barOn && prefsOn && !bodyHidden"
            :presets="presets"
            :save="savePreset"
            :apply="applyPreset"
            :del="deletePreset"
            btn-cls="dg-tool-btn"
          />

          <slot name="bar-extra" />

          <template v-if="focusableOn">
            <span v-if="barOn || hasBarExtra" class="dg-bar-div" role="separator" />
            <button
              type="button"
              class="btn sm ghost dg-tool-btn"
              :aria-label="focused ? '还原结果表' : '放大结果表'"
              v-tip="focused ? '还原（Esc 也可退出）' : '放大结果表（整表铺满全屏）'"
              @click="focused = !focused"
            >
              <Minimize2 v-if="focused" :size="13" />
              <Maximize2 v-else :size="13" />
            </button>
          </template>
        </template>
      </TableShell>

      <!-- 非工具行通道（矩阵态且无工具行）：右上悬浮放大钮与视图开关 -->
      <div v-if="!compactMode && !barOn && (focusableOn || !isHits)" class="dg-fs-corner" :class="{ shifted: searchOpen }">
        <TableBarViewMenu
          :open="fsViewOpen"
          variant="viewOnly"
          :agg="aggOn"
          :transpose="transposeOn"
          :sem="semPref"
          :transpose-enabled="docMode || !isHits"
          transpose-tip="转置视图（列名做行、前 N 行做列）"
          :inline-filter="inlineFilterOn"
          :inline-filter-enabled="!compactMode && !hasRowsSlot"
          :inspector="inspectorOn"
          :inspector-enabled="!compactMode && !hasRowsSlot"
          @open-change="fsViewOpen = $event"
          @pick="fsViewOpen = false"
          @update:agg="toggleAggRow()"
          @update:transpose="toggleTranspose()"
          @update:sem="v => (semPref = v)"
          @update:inline-filter="v => toggleInlineFilter(v)"
          @update:inspector="v => (inspectorOn = v)"
        />
        <button
          v-if="focusableOn"
          type="button"
          class="btn sm ghost dg-fs-btn"
          :aria-label="focused ? '还原结果表' : '放大结果表'"
          v-tip="focused ? '还原（Esc 也可退出）' : '放大结果表（整表铺满全屏）'"
          @click="focused = !focused"
        >
          <Minimize2 v-if="focused" :size="13" />
          <Maximize2 v-else :size="13" />
        </button>
      </div>

      <!-- 转置态控制条 -->
      <div v-if="transposeOn && !bodyHidden" class="dg-tr-bar" :class="{ 'after-bar': barOn || lightBarOn }">
        <span class="dg-coln mono">转置视图 · 前 {{ transposeCount }} 行做列</span>
        <n-select
          class="dg-t-n mono"
          size="tiny"
          :value="transposeN"
          :options="transposeNOpts"
          aria-label="转置显示的行数"
          v-tip="'转置显示的行数'"
          @update:value="(v: number) => setTransposeN(v)"
        />
        <button type="button" class="dg-tr-off" aria-label="退出转置视图" v-tip="'退出转置视图'" @click="toggleTranspose">✕ 退出转置</button>
      </div>

      <!-- 内建 alt 视图体（JSON / Tree / 卡片：实时联动筛选与排序、统一单条/全部切换、统一边框画布） -->
      <div v-if="viewSegOn && effView !== 'table'" class="dg-alt-body scroll-y" :class="{ 'is-cards': effView === 'cards' && !altFilteredEmpty }" :style="{ maxHeight: effMaxHeight, minHeight }">
        <EmptyState
          v-if="altFilteredEmpty"
          compact
          :icon="effEmptyIcon"
          :text="`没有匹配「${(quickFilterEff ?? '').trim() || '当前筛选'}」的记录`"
          hint="清除检索词或筛选条件即可恢复全部数据"
        >
          <button type="button" class="btn sm ghost" @click="clearAllFiltersAndSearch">清除全部筛选</button>
        </EmptyState>
        <AltHitsViews
          v-else-if="effView === 'json'"
          view="json"
          :json-html="altDocsDerived ? undefined : effJsonHtml"
          :per-doc="altDocsDerived"
          :doc-html="altDocJsonHtml"
          :doc-count="effDocs?.length || 0"
          :doc-ids="effDocIds"
          :doc-index="altDocsDerived ? altDocIdx : undefined"
          :item-label="altItemLabel"
          :open-label="altOpenLabel"
          :scope="altCanToggleScope ? altScope : undefined"
          @update:doc-index="altDocIdx = $event"
          @update:scope="altScope = $event"
          @open-doc-at="openAltDocAt"
          ref="altJsonBox"
        />
        <AltHitsViews
          v-else-if="effView === 'tree'"
          view="tree"
          :tree-data="altDocsDerived ? undefined : effTreeData"
          :per-doc="altDocsDerived"
          :doc-data="altDocTreeData"
          :doc-count="effDocs?.length || 0"
          :doc-ids="effDocIds"
          :doc-index="altDocsDerived ? altDocIdx : undefined"
          :item-label="altItemLabel"
          :open-label="altOpenLabel"
          :scope="altCanToggleScope ? altScope : undefined"
          @update:doc-index="altDocIdx = $event"
          @update:scope="altScope = $event"
          @open-doc-at="openAltDocAt"
          ref="altTreeBox"
        />
        <AltHitsViews v-else view="cards" :hits="cardHitsAdapted" @open-doc="openAltCardDoc" />
      </div>

      <!-- 宿主自定义备选视图体插槽（hideBody 时常驻全屏容器内） -->
      <slot />

      <!-- 无工具行通道的隐藏列/筛选可见条 -->
      <div v-if="!barOn && hiddenColCount > 0 && !bodyHidden" class="dg-col-hint" role="status" data-test="dg-col-hint">
        <span class="mono">已隐藏 {{ hiddenColCount }} 列</span>
        <button type="button" class="btn xs ghost" @click="resetVisibleCols">恢复全部列</button>
      </div>
      <div v-if="!barOn && !lightBarOn && activeFilterCount && !bodyHidden" class="dg-filter-bar" role="status">
        <span class="dg-filtered mono" v-tip="'仅筛选当前结果集（前端内存），不修改查询；清空或刷新恢复'">
          已筛选 {{ activeFilterCount }} 列 · {{ filteredRows.length }}/{{ rawRows.length }} 行
          <button type="button" class="dg-fmode mono" :aria-label="'筛选组合档：' + filterModeLive + '（点击切换）'"
            v-tip="'筛选组合档：AND 全部满足 / OR 任一满足（点击切换）'" @click="toggleFilterMode">{{ filterModeLive }}</button>
          <button type="button" class="dg-filtered-clear" aria-label="清除全部筛选" @click="clearAllFilters">✕</button>
        </span>
      </div>

      <!-- 主表格滚动画布壳（承接回顶按钮定位，不盖壳外分页栏） -->
      <div class="dg-wrap-shell">
        <template v-if="loading && !bodyHidden">
          <div class="dg-loading" :class="{ 'has-bar': barOn || lightBarOn }" :style="{ maxHeight: effMaxHeight, minHeight }">
            <SkeletonBox v-for="i in skeletonRowsOn" :key="i" :height="skeletonHOn" round />
          </div>
        </template>

        <!-- 无数据空态（无 #rows 槽时由统一内核接管） -->
        <div v-else-if="!hasRowsSlot && rawRows.length === 0 && !bodyHidden" class="dg-empty-box" :class="{ 'has-bar': barOn || lightBarOn, 'dg-empty-compact': compactMode }">
          <EmptyState :icon="effEmptyIcon" :text="effEmptyText" :hint="emptyHintOn" :compact="compactMode" />
        </div>

        <!-- 快捷搜索把全部行筛空（保留表头工具行，提供一键清除检索词） -->
        <div v-else-if="!hasRowsSlot && isQuickFilteredEmpty && !bodyHidden" class="dg-empty-box" :class="{ 'has-bar': barOn || lightBarOn, 'dg-empty-compact': compactMode }">
          <EmptyState
            :icon="effEmptyIcon"
            :text="`没有匹配「${(quickFilterEff ?? '').trim()}」的行`"
            hint="清除检索词或筛选条件即可恢复全部数据"
            :compact="compactMode"
          >
            <button type="button" class="btn sm ghost" @click="clearAllFiltersAndSearch">清除全部筛选</button>
          </EmptyState>
        </div>

        <!-- 统一主表格容器 -->
        <div
          v-else
          v-show="!bodyHidden"
          ref="wrapRef"
          class="dg-wrap"
          :class="{
            'dg-wrap-bare': compactMode && !barOn,
            'has-bar': (barOn || (lightBarOn && !compactMode)) && !transposeOn,
            'has-foot': showStatusBar || pagerBottomOn,
            'has-cap': !!effMaxHeight && effMaxHeight !== 'none',
          }"
          :style="wrapStyle"
          @scroll.passive="onWrapScroll"
        >
          <!-- 转置镜像表 -->
          <table v-if="transposeOn" class="dg-tbl tbl dg-transposed">
            <thead>
              <tr>
                <th class="dg-t-field">字段</th>
                <th v-for="(_r, ti) in transposeRows" :key="ti" class="mono dg-t-hid" v-tip="'第 ' + (ti + 1) + ' 行'">r{{ ti + 1 }}</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="(c, ci) in shownCols" :key="c">
                <td class="dg-t-key mono" v-tip="c">{{ colLabel(c) }}</td>
                <td v-for="(r, ti) in transposeRows" :key="ci + ':' + ti" class="dg-t-val mono">{{ r[ci] == null ? '∅' : cellText(r[ci]) }}</td>
              </tr>
            </tbody>
          </table>

          <!-- 唯一主表格 -->
          <table
            v-else
            class="dg-tbl tbl"
            :class="[
              tableClass,
              {
                dense: isDense,
                cozy: !compactMode && rowH === 'cozy',
                readable: props.readable,
                zebra: props.zebra || !compactMode,
                'dg-fixed': props.fixed,
                'has-sel': selOn,
              },
            ]"
            :style="tableWidthStyle"
          >
            <caption v-if="caption" class="dg-cap">{{ caption }}</caption>
            <colgroup v-if="props.fixed">
              <col v-if="selOn" style="width:46px" />
              <col v-if="showIdx" style="width:52px" />
              <col v-for="c in shownCols" :key="c" :style="colDefOf(c)?.width ? { width: colDefOf(c)!.width } : undefined" />
              <col v-if="docMode" style="width:96px" />
            </colgroup>
            <thead>
              <tr>
                <th v-if="selOn" class="dg-chk">
                  <n-checkbox size="small" :checked="allSel" :aria-label="allSelHint" v-tip="allSelHint" @click.stop @update:checked="toggleAllSel" />
                </th>
                <th v-if="showIdx" class="dg-idx">#</th>
                <th
                  v-for="(c, i) in shownCols"
                  :key="c"
                  :data-col="c"
                  class="dg-th"
                  :class="{
                    sortable: isColSortable(c),
                    on: chainHas(c),
                    'dg-th-r': colDefOf(c)?.align === 'right',
                    'dg-th-c': colDefOf(c)?.align === 'center',
                    'dg-col-frozen': isFrozenCol(c),
                    'dg-col-flash': flashCol === c,
                    'dg-drop-before': barOn && qDragOver === c && qDragPlace === 'before' && qDragCol !== c,
                    'dg-drop-after': barOn && qDragOver === c && qDragPlace === 'after' && qDragCol !== c,
                    'has-tools': colToolsOn,
                  }"
                  :style="thStyleOf(c)"
                  v-tip="colToolsOn ? thTitle(c) : undefined"
                  :aria-sort="ariaSortOf(c)"
                  :tabindex="isColSortable(c) ? 0 : undefined"
                  @keydown.enter.prevent.stop="isColSortable(c) && onSort(i)"
                  @keydown.space.prevent.stop="isColSortable(c) && onSort(i)"
                  @keydown="colToolsOn && onColMenuKey($event, c)"
                  @dragover="barOn && qOnDragOver($event, c)"
                  @drop="barOn && qOnDrop($event, c)"
                  @click="isColSortable(c) && onSort(i, $event.shiftKey)"
                  @contextmenu="colToolsOn ? onThCtx($event, c) : undefined"
                >
                  <span
                    class="dg-th-name"
                    :class="{ 'dg-drag-src': qDragCol === c, 'dg-th-name-plain': !colToolsOn && !isColSortable(c) }"
                    :draggable="barOn"
                    v-tip="barOn ? (isFrozenCol(c) ? '冻结列不可拖动（先取消冻结再移动）' : '拖动重排此列') : undefined"
                    @dragstart="barOn && qOnDragStart($event, c)"
                    @dragend="barOn && qOnDragEnd()"
                  >
                    <slot :name="`head-cell-${c}`" :column="colDefOf(c)" :key="c">{{ colLabel(c) }}</slot>
                  </span>
                  <span v-if="colToolsOn && hasTypes" class="dg-th-sub">
                    <span v-if="effType(c)" class="dg-th-type" :class="typeCls(effType(c))">{{ effType(c) }}</span>
                  </span>
                  <span v-if="isColSortable(c)" class="dg-sort-i" :class="{ 'dg-sort-plain': !colToolsOn }" aria-hidden="true">{{ sortInd(i) }}</span>
                  <sup v-if="isColSortable(c) && chainHas(c) && chainCount > 1" class="dg-sort-ord">{{ chainOrd(c) + 1 }}</sup>
                  <button
                    v-if="colToolsOn"
                    type="button"
                    class="dg-funnel"
                    :class="{ on: funnelOn(c) }"
                    :aria-label="'筛选 ' + colLabel(c) + ' 列'"
                    v-tip="'筛选此列'"
                    @click.stop="openFilter($event, c)"
                    @keydown.stop
                  >
                    <Filter :size="10" />
                  </button>
                  <span
                    v-if="colToolsOn"
                    class="dg-rs"
                    role="slider"
                    tabindex="0"
                    :aria-label="'调整 ' + colLabel(c) + ' 列宽（←/→ 微调，Enter 自适应）'"
                    v-tip="'拖拽调整列宽；双击自适应内容（重置走「视图 ⋯」）'"
                    @click.stop
                    @dblclick="fitCol(c)"
                    @mousedown="beginColResize($event, c)"
                    @keydown.left.prevent.stop="nudgeColWidth(c, -32)"
                    @keydown.right.prevent.stop="nudgeColWidth(c, 32)"
                    @keydown.enter.prevent.stop="fitCol(c)"
                  ></span>
                </th>
                <th v-if="docMode" class="dg-act">操作</th>
              </tr>
              <!-- DBX 表头内联列筛行（工具栏「列筛」或快捷键 / 开启；全统一 TextInput 零裸 input） -->
              <tr v-if="inlineFilterOn && dbxInlineOn" class="dg-filter-row" data-test="dg-filter-row">
                <th v-if="selOn" class="dg-frow-blank" />
                <th v-if="showIdx" class="dg-frow-blank">
                  <button v-if="activeInlineFilterCount" type="button" class="dg-frow-clr" aria-label="清空全部列筛" v-tip="'清空全部列筛'" @click="clearInlineFilters">✕</button>
                </th>
                <th v-for="c in shownCols" :key="'flt-' + c" class="dg-frow-cell" :class="{ 'dg-col-frozen': isFrozenCol(c), active: !!(inlineFilters[c] || '').trim() }" :style="tdStyleOf(c)">
                  <TextInput
                    :model-value="inlineFilters[c] || ''"
                    input-class="dg-frow-inp mono"
                    :placeholder="isRangeCol(c) ? '>100 / a..b' : '筛选… (= / != / ~)'"
                    :aria-label="'按 ' + colLabel(c) + ' 列快速筛选'"
                    @update:model-value="v => setInlineFilter(c, String(v ?? ''))"
                    @keydown.esc.stop="setInlineFilter(c, '')"
                  />
                </th>
                <th v-if="docMode" class="dg-frow-blank" />
              </tr>
            </thead>

            <!-- 行自治槽（供树形/差异对比/展开行等定制行模板复用同一壳与搜索/排序/分页管线） -->
            <tbody v-if="hasRowsSlot">
              <slot name="rows" :rows="pagedSourceRows" :total="sortedRows.length" :offset="pagedOffset" />
            </tbody>

            <!-- 标准声明式行渲染（doc / matrix / compact 全部统一） -->
            <tbody v-else>
              <tr v-if="!sortedRows.length" class="dg-nomatch">
                <td :colspan="colSpan">
                  筛选条件无匹配行
                  <button type="button" class="btn sm ghost" style="margin-left:var(--sp-2h)" @click="clearAllFiltersAndSearch">清除全部筛选</button>
                </td>
              </tr>
              <template v-for="(row, ri) in renderRows" :key="rowKeys[ri]">
                <tr
                  :class="[
                    { 'dg-row-focus': !compactMode && tblFocus && ri === focusIdx, sel: selOn && isSelRow(ri) },
                    rowCls(row, ri),
                  ]"
                  :tabindex="props.rowMenu ? 0 : undefined"
                  :data-row-nav="props.rowMenu ? '' : undefined"
                  @contextmenu="props.rowMenu ? onCustomRowCtx($event, ri) : undefined"
                  @keydown="props.rowMenu ? onCustomRowKey($event, ri) : undefined"
                >
                  <td v-if="selOn" class="dg-chk">
                    <n-checkbox
                      size="small"
                      :checked="isSelRow(ri)"
                      :aria-label="docMode ? ('选中第 ' + (ri + 1) + ' 行（' + (docRowId(ri) ?? '') + '）') : ('选中第 ' + (ri + 1) + ' 行')"
                      @click.stop
                      @update:checked="toggleSelRow(ri)"
                    />
                  </td>
                  <td v-if="showIdx" class="dg-idx mono">{{ pagedOffset + ri + 1 }}</td>
                  <td
                    v-for="(cell, ci) in row.slice(0, shownCols.length)"
                    :key="ci"
                    :data-ri="ri"
                    :data-col="shownCols[ci]"
                    class="dg-cell"
                    :class="tdClasses(ri, ci)"
                    :style="tdStyleOf(shownCols[ci])"
                    v-tip="cellTip(cell, ri, ci)"
                    @dblclick="onCellDbl(ri, ci)"
                    @mousedown="onCellMouseDown($event, ri, ci)"
                    @pointerdown="!compactMode && onCellPointerDown($event, ri, ci)"
                    @pointerup="!compactMode && onCellPointerUp()"
                    @pointercancel="!compactMode && onCellPointerUp()"
                    @click="(!compactMode || miniDbxOn) && onCellClick($event, cell, ri, ci)"
                    @keydown.enter.exact.prevent="(!compactMode || miniDbxOn) && onCellClick($event, cell, ri, ci)"
                    @contextmenu="(!compactMode || miniDbxOn) && !props.rowMenu ? onTdCtx($event, ri, ci) : undefined"
                  >
                    <!-- doc 档行内编辑（全组件唯一原生 input，符合 check-native-controls 豁免规则） -->
                    <template v-if="docMode && editing && editing.id === docRowId(ri) && editing.field === shownCols[ci]">
                      <input
                        ref="editInp"
                        class="dg-edit mono"
                        :value="editing.value"
                        @input="editing.value = ($event.target as HTMLInputElement).value"
                        @compositionstart="imeComposing = true"
                        @compositionend="imeComposing = false"
                        @keydown.enter="onEditEnter"
                        @keydown.esc="editing = null"
                        @keydown.tab.prevent.stop="tabEdit($event.shiftKey)"
                        @blur="applyEdit"
                      />
                    </template>
                    <template v-else>
                      <template v-if="hasCellSlot(shownCols[ci])">
                        <slot
                          :name="cellSlotName(shownCols[ci])"
                          :row="slotRowAt(ri)"
                          :value="cell"
                          :col="shownCols[ci]"
                          :index="ri"
                        ></slot>
                      </template>
                      <span v-else-if="cell === null || cell === undefined" class="dg-null">{{ compactMode ? '—' : '∅' }}</span>
                      <span v-else-if="qHlHtml(ri, ci)" class="dg-hl" v-html="qHlHtml(ri, ci)"></span>
                      <template v-else-if="isSearchHit(ri, ci)">
                        <template v-for="(seg, si) in splitMark(cellMeta[ri]?.[ci]?.text ?? '', searchDeferred)" :key="si">
                          <mark v-if="seg.m" class="dg-mark">{{ seg.t }}</mark>
                          <template v-else>{{ seg.t }}</template>
                        </template>
                      </template>
                      <button
                        v-else-if="!compactMode && cellMeta[ri]?.[ci]?.chip"
                        type="button"
                        class="dg-json-chip"
                        v-tip="cellMeta[ri]?.[ci]?.full"
                        :aria-label="'查看完整值（对象 ' + (cellMeta[ri]?.[ci]?.chip?.n ?? 0) + ' 键）'"
                        @click.stop="cellDetail = { ri, ci }"
                      >
                        <span class="dg-json-chip-p">{{ cellMeta[ri]?.[ci]?.chip?.label }}</span>
                        <span class="dg-json-chip-n">{…}{{ cellMeta[ri]?.[ci]?.chip?.n }} 键</span>
                      </button>
                      <template v-else>{{ cellMeta[ri]?.[ci]?.text }}</template>

                      <!-- matrix 档末列悬浮快捷动作（复制行 JSON / 展开详情） -->
                      <button
                        v-if="!compactMode && !docMode && ci === row.length - 1 && !lastColHasCellSlot"
                        type="button"
                        class="dg-row-copy"
                        :aria-label="'复制行 JSON（第 ' + (pagedOffset + ri + 1) + ' 行）'"
                        v-tip="'复制行 JSON'"
                        @click.stop="copyRowJson(ri)"
                      ><Copy :size="11" /></button>
                      <button
                        v-if="!compactMode && !docMode && ci === row.length - 1 && !lastColHasCellSlot"
                        type="button"
                        class="dg-row-expand-float"
                        :aria-label="expandedRows.has(qRowKey(ri)) ? '收起此行详情' : '展开此行详情'"
                        v-tip="expandedRows.has(qRowKey(ri)) ? '收起此行详情（Esc 全部收起）' : '展开此行详情（焦点行按 E）'"
                        @click.stop="toggleRowExpand(qRowKey(ri))"
                      >
                        <ChevronDown v-if="expandedRows.has(qRowKey(ri))" :size="11" />
                        <ChevronRight v-else :size="11" />
                      </button>

                      <!-- _index 格跳转索引工作区芯片 -->
                      <button
                        v-if="!compactMode && shownCols[ci] === '_index' && typeof cell === 'string' && cell"
                        type="button"
                        class="dg-idx-go"
                        :aria-label="'打开索引工作区：' + cell"
                        v-tip="'打开索引工作区'"
                        @click.stop="gotoIndex(cell)"
                      ><ExternalLink :size="11" /></button>

                      <slot v-if="!docMode && ci === row.length - 1" name="row-actions" :row="slotRowAt(ri)" :ri="ri" />
                      <span v-if="docMode && cellMeta[ri]?.[ci]?.pended" class="dg-old mono">{{ cellText(cell) }}</span>
                    </template>
                  </td>
                  <!-- doc 档行操作列（内联正常布局，修复旧 twin CSS 隐藏按钮的 Bug） -->
                  <td v-if="docMode" class="dg-act">
                    <slot name="row-actions" :row="row" :ri="ri" :hit="docHitAt(ri)" />
                    <button v-if="docHitAt(ri)" type="button" aria-label="查看文档" class="btn sm ghost" v-tip="'查看文档'" @click="emit('open-doc', docHitAt(ri)!)"><Eye :size="12" /></button>
                    <button
                      type="button"
                      class="btn sm ghost dg-row-expand"
                      :aria-label="expandedRows.has(qRowKey(ri)) ? '收起此行详情' : '展开此行详情'"
                      v-tip="expandedRows.has(qRowKey(ri)) ? '收起此行详情（Esc 全部收起）' : '展开此行详情（焦点行按 E）'"
                      @click="toggleRowExpand(qRowKey(ri))"
                    >
                      <ChevronDown v-if="expandedRows.has(qRowKey(ri))" :size="12" />
                      <ChevronRight v-else :size="12" />
                    </button>
                    <button
                      type="button"
                      class="btn sm ghost dg-row-more"
                      aria-label="此行更多操作"
                      v-tip="'此行更多操作（编辑 / 复制 JSON / 解释得分 / 词频取证 / 删除）'"
                      aria-haspopup="menu"
                      @click.stop="openActMenu($event, ri)"
                    ><MoreHorizontal :size="12" /></button>
                  </td>
                </tr>
                <TableExpandRow
                  v-if="!compactMode"
                  :open="expandedRows.has(qRowKey(ri))"
                  :colspan="colSpan"
                  :label="qRowKey(ri)"
                  :data="qRowObj(ri)"
                  @close="toggleRowExpand(qRowKey(ri))"
                />
              </template>

              <!-- 渐进渲染截断提示行（非客户端分页模式） -->
              <tr v-if="renderTruncated && !isClientPaged" ref="truncSentinel" class="dg-trunc-row">
                <td :colspan="colSpan">
                  已渲染前 {{ renderRows.length }} 行（共 {{ sortedRows.length }} 行命中排序与筛选）
                  <button type="button" class="btn sm ghost" style="margin-left:var(--sp-2h)" @click="renderMore">继续渲染下 {{ MAX_RENDER }} 行</button>
                  ——完整数据请用「导出」
                </td>
              </tr>
            </tbody>

            <tfoot v-if="$slots.tfoot"><slot name="tfoot" /></tfoot>
            <TableAggFoot
              v-else-if="aggOn && !compactMode"
              :cols="shownCols"
              :foot="aggFoot"
              :spark="aggSpark"
              :dist="aggDist"
              :empty-pct="aggEmptyPct"
              :frozen-of="(c) => isFrozenCol(c)"
              :style-of="(c) => (barOn ? frozenStyle(c) : undefined)"
              :sel-hint="aggSelHint"
              :has-sel-col="selOn"
              :has-idx-col="showIdx"
              :has-act-col="docMode"
            />
          </table>
        </div>

        <!-- 长列表悬浮回顶 -->
        <TableBacktop v-if="showTop && !bodyHidden" class="dg-backtop" aria-label="回到顶部" v-tip="'回到顶部'" @top="backToTop" />
      </div>

      <!-- DBX 实时值检视器（随 activeCell 同步解码 JSON / 时间戳 / 数值，工具栏「检视」或快捷键 I 开关） -->
      <div v-if="inspectorOn && dbxInlineOn && !bodyHidden" class="dg-inspector" data-test="dg-inspector" role="region" aria-label="单元格值检视器">
        <div class="dg-ins-hd">
          <span class="dg-ins-coord mono">{{ inspectedEntry ? `R${inspectedEntry.ri + 1}·C${inspectedEntry.ci + 1}` : '未选中单元格' }}</span>
          <b v-if="inspectedEntry" class="dg-ins-col mono">{{ colLabel(inspectedEntry.col) }}</b>
          <span v-if="inspectedEntry && effType(inspectedEntry.col)" class="dg-th-type" :class="typeCls(effType(inspectedEntry.col))">{{ effType(inspectedEntry.col) }}</span>
          <span v-if="inspectedEntry" class="dg-ins-meta mono">{{ inspectedEntry.info.meta }}</span>
          <span v-else class="dg-ins-meta">点击表格任意单元格或使用 ←↑↓→ 移动光标实时查看完整解码值</span>
          <span class="dg-ins-sp" />
          <template v-if="inspectedEntry">
            <button type="button" class="dg-stat-x" data-test="dg-ins-copy" v-tip="'复制当前单元格原始值 (Ctrl+Shift+C)'" @click="copyActiveCellValue">复制值</button>
            <button v-if="docMode && inspectedEntry.raw !== null && inspectedEntry.raw !== undefined" type="button" class="dg-stat-x" data-test="dg-ins-filter"
              v-tip="'以此值作为过滤条件并重新查询'" @click="filterByInspectedCell">以此值重查</button>
            <button type="button" class="dg-stat-x" data-test="dg-ins-modal" v-tip="'打开完整 JSON 树弹窗'" @click="cellDetail = { ri: inspectedEntry.ri, ci: inspectedEntry.ci }">弹窗查看</button>
          </template>
          <button type="button" class="dg-stat-x" aria-label="关闭值检视器" v-tip="'关闭值检视器（快捷键 I）'" @click="inspectorOn = false">✕</button>
        </div>
        <div v-if="inspectedEntry" class="dg-ins-body scroll-y">
          <pre v-if="inspectedEntry.info.isJson" class="dg-ins-pre json-view mono" v-html="inspectedJsonHtml" />
          <pre v-else class="dg-ins-pre mono">{{ inspectedEntry.info.formatted }}</pre>
        </div>
      </div>

      <!-- 统一页脚状态栏（框选聚合 / 行多选批处理 / DBX 2 行 Diff / 活动单元格坐标 / 单元格聚合） -->
      <div v-if="showStatusBar" v-show="!bodyHidden" class="dg-status" :class="{ 'has-pgr': pagerBottomOn }">
        <template v-if="region">
          <span class="dg-stat-seg">
            <span class="dg-stat-hint dg-sel-badge">已框选 <b>{{ regionCellCount }}</b> 格<span v-if="regionSummary">（数值 {{ regionSummary.numCount }}/{{ regionSummary.count }}）</span></span>
            <span v-if="regionSummary && regionSummary.numCount" class="dg-stat mono">Σ {{ fmtNum(regionSummary.sum) }} · avg {{ regionSummary.avg != null ? regionSummary.avg.toFixed(2) : '—' }}</span>
            <button type="button" class="dg-stat-x" data-test="dg-copy-region-tsv" v-tip="'复制框选区域为 TSV（含表头）'" @click="copyRegionMatrix('tsv')">复制 TSV</button>
            <button type="button" class="dg-stat-x" data-test="dg-copy-region-json" v-tip="'复制框选区域为 JSON 二维数组'" @click="copyRegionMatrix('json')">复制 JSON</button>
            <button type="button" class="dg-stat-x" data-test="dg-clear-region" aria-label="清除框选" v-tip="'清除框选（Esc 亦可）'" @click="clearRegion">清除</button>
          </span>
        </template>

        <template v-if="selOn && selCount">
          <span class="dg-stat-seg">
            <span class="dg-stat-hint dg-sel-badge">已选 <b>{{ selCount }}</b> 行</span>
            <button type="button" class="dg-stat-x" data-test="dg-copy-sel-tsv" v-tip="'复制选中行为 TSV（首行列名，可直接贴进表格软件）'" @click="copySelMatrix('tsv')">复制 TSV</button>
            <button type="button" class="dg-stat-x" data-test="dg-copy-sel-json" v-tip="'复制选中行为 JSON 数组（键=可见列）'" @click="copySelMatrix('json')">复制 JSON</button>
            <button v-if="selCount === 2" type="button" class="dg-stat-x dg-stat-ac" data-test="dg-diff-rows" v-tip="'DBX 双行并排差异对比（支持仅看差异与 Markdown 导出）'" @click="openRowDiffModal">
              <ArrowLeftRight :size="11" /> 对比 2 行
            </button>
            <button type="button" class="dg-stat-x" data-test="dg-invert-sel" v-tip="'反选当前视图行'" @click="invertSelRows">反选</button>
            <button v-if="docMode" type="button" class="dg-stat-x" data-test="dg-copy-ids" v-tip="'复制选中文档 _id（每行一个）'" @click="copyIds">复制 _id</button>
            <button v-if="docMode" type="button" class="dg-stat-x" data-test="dg-copy-bulk" v-tip="'复制选中文档为 ES _bulk NDJSON（可直接贴入 Bulk 编辑器或重放）'" @click="copySelectedDocsBulk">Bulk NDJSON</button>
            <button v-if="docMode && canOps" type="button" class="dg-stat-x danger" aria-label="删除选中文档" v-tip="'删除选中文档（ops 权限；确认后执行）'" @click="emit('batch-delete', selIds())">删除</button>
            <slot name="batch-actions" :selected="selectedRowsList" :count="selCount" :clear="clearSelRows" />
            <button type="button" class="dg-stat-x" data-test="dg-clear-sel" aria-label="清除已选行" v-tip="'清除已选行'" @click="clearSelRows">清除</button>
          </span>
        </template>

        <template v-if="aggCellStats && aggCellStats.numCount">
          <span class="dg-stat-seg" v-tip="`已选 ${aggCellStats.picked} 格 · Σ ${fmtNum(aggCellStats.sum)} · avg ${aggCellStats.avg != null ? aggCellStats.avg.toFixed(2) : '—'} · min ${fmtNum(aggCellStats.min)} · max ${fmtNum(aggCellStats.max)} · count ${fmtNum(aggCellStats.count)}（再点一次取消）`">
            <span class="dg-stat mono">Σ {{ fmtNum(aggCellStats.sum) }}</span>
            <span class="dg-stat mono">avg {{ aggCellStats.avg != null ? aggCellStats.avg.toFixed(2) : '—' }}</span>
            <span class="dg-stat mono">min {{ fmtNum(aggCellStats.min) }}</span>
            <span class="dg-stat mono">max {{ fmtNum(aggCellStats.max) }}</span>
            <span class="dg-stat mono">count {{ fmtNum(aggCellStats.count) }}</span>
            <span class="dg-stat-hint">已选 {{ aggCellStats.picked }} 格</span>
            <button type="button" class="dg-stat-x" aria-label="清除单元格聚合选择" v-tip="'清除选择（Esc 亦可）'" @click="clearAggCells">清除</button>
          </span>
        </template>
        <span v-else-if="aggCellStats" class="dg-stat-hint">已选 {{ aggCellStats.picked }} 格（都不是数值，无数可算）· 再点一次取消</span>
        <span v-else-if="activeCellSummary && !(selOn && selCount) && !region" class="dg-stat-seg" data-test="dg-active-cell-bar">
          <span class="dg-stat mono dg-cell-coord">R{{ activeCellSummary.ri + 1 }}·C{{ activeCellSummary.ci + 1 }}</span>
          <span class="dg-stat-hint mono dg-cell-preview" v-tip="activeCellSummary.full">{{ colLabel(activeCellSummary.col) }} = {{ activeCellSummary.preview }}</span>
          <button type="button" class="dg-stat-x" data-test="dg-toggle-inspector" v-tip="'打开/关闭底部值检视器（快捷键 I）'" @click="inspectorOn = !inspectorOn">{{ inspectorOn ? '收起检视' : '值检视器' }}</button>
          <button v-if="props.rowDrawer" type="button" class="dg-stat-x" data-test="dg-open-row-drawer" v-tip="'打开当前行详情抽屉（字段表 / Tree / JSON）'" @click="rdwRow = { ri: activeCellSummary.ri }">行详情</button>
          <button type="button" class="dg-stat-x" v-tip="'复制当前单元格值 (Ctrl+Shift+C)'" @click="copyActiveCellValue">复制值</button>
        </span>
        <span v-else-if="docMode" class="dg-stat-hint">{{ canWrite ? '双击编辑 · Shift+点击范围选 · Ctrl+点击数值聚合' : 'Shift+点击范围选 · Ctrl+点击数值聚合' }}</span>
        <span v-else-if="!(selOn && selCount)" class="dg-stat-hint">{{ touchAnchor ? '已设框选起点 · 点另一个单元格完成框选（再点起点取消）' : region ? '拖动已框选矩阵 · 点「复制 TSV」贴进表格软件 · Esc 清除选区' : '←↑↓→ 移格 · I 值检视 · / 列筛行 · Ctrl+点击数值聚合 · 拖选矩阵' }}</span>

        <div v-if="!tblFocus" class="dg-status-fill" aria-hidden="true"></div>
        <span v-if="tblFocus" class="dg-kbd-hint mono">↑↓ 行 · Ctrl+F 查找 · Esc 退出</span>
      </div>

      <!-- 统一底部分页栏（同时承接远端分页与客户端分页，页大小切换真实生效） -->
      <div v-if="pagerBottomOn" class="dg-pgr" :class="{ 'dg-pgr-bare': compactMode && !barOn }">
        <span v-if="isClientPaged" class="dg-pgr-meta mono">共 {{ fmtNum(sortedRows.length) }} 条</span>
        <Pagination
          :page="activePage"
          :total-pages="activeTotalPages"
          :page-size="activePageSize"
          :disabled="pagerDisabled"
          @update:page="onPageChange"
          @update:page-size="onPageSizeChange"
        />
      </div>

      <!-- doc 档行操作菜单 -->
      <CellContextMenu
        v-if="actMenu"
        :x="actMenu.x"
        :y="actMenu.y"
        :title="'第 ' + (actMenu.ri + 1) + ' 行 · 更多操作'"
        :items="actMenuItems"
        @close="actMenu = null"
      />

      <!-- doc 档待提交预览（显式实底防浅色主题透底） -->
      <n-modal v-model:show="previewOpen" preset="card" title="待提交更改预览" style="width:640px;max-width:92vw;background:var(--bg1);--n-color:var(--bg1);--n-color-modal:var(--bg1);border:1px solid var(--line-strong);box-shadow:var(--shadow-pop)" :bordered="false">
        <div class="dg-pv-list">
          <div v-for="[id, fields] in pending" :key="id" class="dg-pv-item">
            <div class="dg-pv-id mono">{{ id }}</div>
            <div v-for="[field, ch] in fields" :key="field" class="dg-pv-row" :class="{ 'pv-failed': lastFailed.has(docKey(id, field)) }">
              <span class="dg-pv-field mono">{{ field }}<span v-if="lastFailed.has(docKey(id, field))" class="dg-pv-fail-tag">上次失败</span></span>
              <span class="dg-pv-old mono">{{ cellText(ch.oldVal) }}</span>
              <ArrowRight :size="12" style="color:var(--tx2);flex-shrink:0" />
              <span class="dg-pv-new mono">{{ cellText(ch.newVal) }}</span>
              <button type="button" aria-label="撤销此项" class="btn sm ghost" v-tip="'撤销此项'" @click="revertOne(id, field)"><X :size="11" /></button>
            </div>
          </div>
        </div>
        <template #footer>
          <div style="display:flex;justify-content:flex-end;gap:var(--sp-2)">
            <button type="button" class="btn" @click="previewOpen = false">关闭</button>
            <button type="button" class="btn primary" :disabled="committing" @click="previewOpen = false; commitPending()">提交 {{ pendingCount }} 项</button>
          </div>
        </template>
      </n-modal>

      <!-- 单元格 / 列头 / 工具行右键菜单 -->
      <CellContextMenu
        v-if="cellMenu"
        :x="cellMenu.x"
        :y="cellMenu.y"
        :title="cellMenu.ci != null && shownCols[cellMenu.ci] ? `按「${colLabel(shownCols[cellMenu.ci])}」` : ''"
        :items="cellMenuItems"
        @close="closeCellMenu"
      />
      <CellContextMenu
        v-if="colMenu"
        :x="colMenu.x"
        :y="colMenu.y"
        :title="colLabel(colMenu.col)"
        :items="colMenuItems"
        @close="colMenu = null"
      />
      <CellContextMenu
        v-if="barMenu"
        :x="barMenu.x"
        :y="barMenu.y"
        :title="'表格工具 · ' + shownCols.length + '/' + columns.length + ' 列'"
        :items="barMenuItems"
        @close="barMenu = null"
      />

      <!-- 单元格详情弹层（显式实底防浅色主题透底） -->
      <n-modal v-model:show="detailOpen" preset="card" title="单元格详情" style="width:680px;max-width:92vw;background:var(--bg1);--n-color:var(--bg1);--n-color-modal:var(--bg1);border:1px solid var(--line-strong);box-shadow:var(--shadow-pop)" :bordered="false">
        <div class="dg-d-meta mono">{{ detailMeta }}</div>
        <JsonTree :data="detailData" tools :max-children="200" :max-str-len="4000" />
      </n-modal>

      <!-- DBX 双行并排差异对比弹窗（复用全站单源 ModalShell 实底壳，零额外 <table>） -->
      <ModalShell :show="rowDiffOpen" label="DBX 双行差异对比" width="780px" @close="rowDiffOpen = false">
        <div class="dg-diff-shell" data-test="dg-diff-modal">
          <div class="dg-diff-hd">
            <span class="dg-diff-title"><ArrowLeftRight :size="14" /> DBX 双行差异对比</span>
            <span v-if="rowDiffData" class="dg-diff-counts mono">
              变更 {{ rowDiffData.changedCount }} · 仅 A {{ rowDiffData.onlyACount }} · 仅 B {{ rowDiffData.onlyBCount }} · 一致 {{ rowDiffData.sameCount }}
            </span>
            <div class="dg-diff-acts">
              <button type="button" class="btn ghost xs" :class="{ on: rowDiffOnlyDiff }" data-test="dg-diff-only-toggle" @click="rowDiffOnlyDiff = !rowDiffOnlyDiff">
                {{ rowDiffOnlyDiff ? '显示全部字段' : '仅看差异' }}
              </button>
              <button type="button" class="btn ghost xs" data-test="dg-diff-copy-md" @click="copyRowDiffMd"><Copy :size="11" /> 复制 MD</button>
              <button type="button" class="btn ghost xs" aria-label="关闭双行对比" @click="rowDiffOpen = false">×</button>
            </div>
          </div>
          <div v-if="rowDiffData" class="dg-diff-body scroll-y">
            <div class="dg-diff-grid dg-diff-head mono">
              <span>字段</span>
              <span v-tip="rowDiffLabels[0]">{{ rowDiffLabels[0] }}</span>
              <span v-tip="rowDiffLabels[1]">{{ rowDiffLabels[1] }}</span>
              <span>状态</span>
            </div>
            <div v-for="it in rowDiffShownItems" :key="it.col" class="dg-diff-grid dg-diff-row" :class="'st-' + it.status">
              <span class="dg-diff-k mono" v-tip="it.col">{{ colLabel(it.col) }}</span>
              <span class="dg-diff-v mono" v-tip="it.valA">{{ it.valA }}</span>
              <span class="dg-diff-v mono" v-tip="it.valB">{{ it.valB }}</span>
              <span>
                <StatusPill
                  :tone="it.status === 'changed' ? 'y' : it.status === 'onlyA' ? 'r' : it.status === 'onlyB' ? 'g' : 'n'"
                  :label="it.status === 'changed' ? '变更' : it.status === 'onlyA' ? '仅 A' : it.status === 'onlyB' ? '仅 B' : '一致'"
                />
              </span>
            </div>
            <EmptyState v-if="!rowDiffShownItems.length" compact :icon="Search" text="两行所有可见字段完全一致" />
          </div>
        </div>
      </ModalShell>

      <!-- 列统计详情弹层 -->
      <ColDetailModal v-model:show="colDetailOpen" :stats="colDetailStats" :label-of="filterLabel" />

      <!-- 行详情侧拉抽屉（宽度响应视口缩放；单源复用 RowInspectorBody：字段表 / Tree / JSON + 搜索 + 时间戳解码 + 上下条切换） -->
      <n-drawer v-model:show="rdwOpen" :width="rdwW" placement="right">
        <n-drawer-content :title="rdwTitle" closable>
          <RowInspectorBody
            v-if="rdwRow"
            ref="rdwInspectorRef"
            :record="rdwRecord"
            :columns="rdwInspectorCols"
            :meta-text="rdwMetaText"
            :can-prev="rdwCanPrev"
            :can-next="rdwCanNext"
            :can-filter="docMode || props.useAsCondition"
            @prev="stepRdw(-1)"
            @next="stepRdw(1)"
            @filter-field="onRdwFilterField"
          />
          <template #footer>
            <div v-if="rdwRow" class="dg-rdw-foot">
              <button type="button" class="btn sm" :aria-label="'复制行 JSON（第 ' + (rdwRow.ri + 1) + ' 行）'" @click="copyDrawerRowJson()"><Braces :size="12" /> 复制整行 JSON</button>
              <button type="button" class="btn sm ghost" @click="rdwInspectorRef?.copyAllMd()"><FileText :size="12" /> 复制 MD</button>
              <button type="button" class="btn sm ghost" @click="rdwInspectorRef?.copyAllTsv()"><Copy :size="12" /> 复制 TSV</button>
            </div>
          </template>
        </n-drawer-content>
      </n-drawer>

      <!-- 列筛选弹层 -->
      <ColFilterPopover
        v-if="filterPop"
        :col="colLabel(filterPop.col)"
        :x="filterPop.x"
        :y="filterPop.y"
        fit
        :vals="fvals.vals"
        :total="fvals.total"
        :has-more="fvals.hasMore"
        show-has-more
        bars
        :selected="colFilters[filterPop.col] ?? []"
        :norm-of="normVal"
        :label-of="filterLabel"
        search
        :kw="filterKw"
        @update:kw="filterKw = $event"
        :range="isRangeCol(filterPop.col)"
        :range-min="rangeFilters[filterPop.col]?.min ?? ''"
        :range-max="rangeFilters[filterPop.col]?.max ?? ''"
        :range-min-ph="rangePlaceholder(filterPop.col, 'min')"
        :range-max-ph="rangePlaceholder(filterPop.col, 'max')"
        :contains="isContainsCol(filterPop.col)"
        :contains-val="containsFilters[filterPop.col] ?? ''"
        :filter-mode="filterModeLive"
        @toggle-filter-mode="toggleFilterMode"
        @toggle="toggleFilterVal(filterPop.col, $event)"
        @clear="clearFilter(filterPop.col)"
        @set-range="(side, v) => filterPop && setRangeFilter(filterPop.col, side, v)"
        @set-contains="(v) => filterPop && setContainsFilter(filterPop.col, v)"
        @close="filterPop = null"
      />
    </div>
  </FocusableSurface>
</template>

<script setup lang="ts">
import { computed, ref, watch, nextTick, onBeforeUnmount, useSlots, getCurrentInstance, type Ref, type Component } from 'vue';
import { useRouter } from 'vue-router';
import { getActivePinia } from 'pinia';
import {
  RotateCcw, Inbox, Copy, Braces, ArrowDown, ArrowUp, EyeOff, Pin, MoveHorizontal,
  Filter, ExternalLink, Search, FileDown, Table, Table2, ClipboardList, Maximize2,
  Minimize2, ChevronDown, ChevronRight, FileText, RefreshCw, Pencil, Trash2,
  MoreHorizontal, Eye, SearchCheck, ScanSearch, Send, ArrowRight, ArrowLeftRight, X, ListFilter,
} from 'lucide-vue-next';
import { NModal, NDrawer, NDrawerContent, NPopover, NSelect, NCheckbox } from 'naive-ui';
import FocusableSurface from './FocusableSurface.vue';
import ModalShell from './ModalShell.vue';
import StatusPill from './StatusPill.vue';
import TextInput from './TextInput.vue';
import Tip from './Tip.vue';
import EmptyState from './EmptyState.vue';
import SearchFilterBar from './SearchFilterBar.vue';
import SkeletonBox from './SkeletonBox.vue';
import CellContextMenu, { type CcmItem } from './CellContextMenu.vue';
import JsonTree from './JsonTree.vue';
import AltHitsViews from './AltHitsViews.vue';
import RowInspectorBody, { type RowInspectorCol } from './RowInspectorBody.vue';
import ColDetailModal from './ColDetailModal.vue';
import ColPicker from './ColPicker.vue';
import TableBarViewMenu from './TableBarViewMenu.vue';
import TablePresetMenu from './TablePresetMenu.vue';
import Pagination from './Pagination.vue';
import TookBadge from './TookBadge.vue';
import TableShell, { TableExpandRow, TableBacktop } from './TableShell.vue';
import TableAggFoot from './TableAggFoot.vue';
import ColFilterPopover from './ColFilterPopover.vue';
import HitNav from './HitNav.vue';
import { normalizePrefEnum } from '../utils/prefEnum';
import { asList } from '../utils/collections';
import { createPressGuard } from '../utils/pressGuard';
import { highlightJson } from '../utils/jsonc';
import { buildDsl, buildExistsDsl } from '../utils/dslFromCell';
import { buildBulkNdjson } from '../utils/bulkNdjson';
import {
  matchInlineFilterExpr,
  diffGridRows,
  formatRowDiffMarkdown,
  formatSqlInList,
  formatDocsBulkNdjson,
  inspectGridCell,
} from '../utils/gridDbxOps';
import { buildXlsx } from '../utils/xlsxMini';
import { snapshotTableToPng } from '../utils/tableSnapshot';
import { buildExportSheets } from '../utils/exportSheets';
import { hlSegment } from '../utils/highlightSanitize';
import { cellText, fullText, objChip } from '../utils/tableCellText';
import { resolveSortField } from '../utils/sortField';
import { rowArrowNav } from '../utils/rowNav';
import { isMenuKey, menuKeyAnchor } from '../utils/menuKey';
import { registerTable, unregisterTable } from '../utils/tableRegistry';
import { exportStamp, copyText, epochMsText, fmtNum, csvCell, downloadText, downloadBlob } from '../utils/format';
import { summarize } from '../utils/summarize';
import { matrixText } from '../utils/copyMatrix';
import { typeCls, isNonSemanticType, RANGE_DATE_RE, isRangeType, rangePlaceholderTxt, isIpType } from '../utils/typeTiers';
import { useTablePrefs } from '../composables/useTablePrefs';
import { usePref } from '../composables/urlState';
import { useRowNav } from '../composables/useRowNav';
import { useRenderMore, MAX_RENDER } from '../composables/useRenderMore';
import { useAggRow } from '../composables/useAggRow';
import { useColFilters, useFilterMode, quickFilterRows } from '../composables/useColFilters';
import { useColStats } from '../composables/useColStats';
import { semFormat } from '../composables/useSemFormat';
import { useColFit, frozenStyleOf } from '../composables/useColFit';
import { useTableMenus, useTouchRegion, isSearchHitKey, isSearchCurMatch, handleDocFindKey } from '../composables/tableInteraction';
import { compareVals, sortableGuard, useSortChain } from '../composables/tableSort';
import { useColDrag } from '../composables/useColDrag';
import { useGridSearch, splitMark } from '../composables/useGridSearch';
import { useAppStore } from '../stores/app';
import { useAuthStore } from '../stores/auth';
import { api } from '../api';

defineOptions({ inheritAttrs: false });

export interface DataGridColumn {
  key: string;
  label: string;
  align?: 'left' | 'right' | 'center';
  width?: string;
  mono?: boolean;
  sortable?: boolean;
  clamp?: boolean;
}
/** 向后兼容类型别名（旧 MiniTableColumn 已统一并入 DataGridColumn） */
export type MiniTableColumn = DataGridColumn;

interface Hit {
  _id: string;
  _index: string;
  _score?: number | null;
  _source: Record<string, any>;
  highlight?: Record<string, string[]>;
}

export interface Props {
  /** 表格预设档位（同一单引擎，只控 chrome 缺省开关）：doc=文档可编辑网格；matrix=通用数据网格；mini=轻量紧凑内嵌表 */
  mode?: 'doc' | 'matrix' | 'mini';
  index?: string;
  showRelevance?: boolean;
  editable?: boolean;
  hits?: Hit[];
  total?: number;
  totalGte?: boolean;
  moreRows?: boolean;
  cols?: string[];
  rows?: any[];
  maxHeight?: string;
  minHeight?: string;
  emptyText?: string;
  emptyHint?: string;
  sortable?: boolean;
  useAsCondition?: boolean;
  condTarget?: string;
  condSort?: boolean;
  remoteSort?: boolean;
  storageKey?: string;
  defaultCols?: string[];
  skipColsMemory?: boolean;
  loading?: boolean;
  fieldTypes?: Record<string, string>;
  focusable?: boolean;
  page?: number;
  pageSize?: number;
  pagerDisabled?: boolean;
  took?: number | null;
  rowClass?: (row: any, index: number) => string | undefined;
  rowActionGroup?: (row: any, index: number) => CcmItem | null;
  colTips?: Record<string, string>;
  exportName?: string;
  exportCell?: (value: unknown, col: { key: string }, row: any) => unknown;
  exportNdjson?: boolean;
  exportNote?: string;
  showColCount?: boolean;
  quickFilter?: string;
  selectable?: boolean;
  semOn?: boolean;
  exportRowFilter?: (row: unknown) => boolean;
  rowDrawer?: boolean;
  semRawCols?: string[];
  filterMode?: 'AND' | 'OR';
  searchable?: boolean;
  refreshable?: boolean;
  tableBar?: boolean;
  hideBody?: boolean;
  fill?: boolean;
  syncSort?: { f: string; d: 1 | -1 } | null;
  skeletonRows?: number;
  skeletonH?: string;
  highlight?: boolean;
  pagerInHead?: boolean;
  viewSeg?: boolean;
  viewPrefKey?: string;
  jsonHtml?: string;
  treeData?: unknown;
  cardHits?: Hit[];
  textCols?: string[];
  readable?: boolean;
  columns?: DataGridColumn[];
  /** 稳定行主键（列名或对象属性名）：提供后勾选态在数据轮询刷新时自动保活 */
  rowKey?: string;
  caption?: string;
  zebra?: boolean;
  dense?: boolean;
  emptyIcon?: Component;
  tableClass?: string;
  searchPlaceholder?: string;
  fixed?: boolean;
  rowFilter?: (hit: Record<string, unknown>, kw: string) => boolean;
  rowMenu?: boolean;
  bodyMaxHeight?: string;
  barMenuExtra?: CcmItem[];
}

const props = withDefaults(defineProps<Props>(), {
  mode: 'matrix',
  index: undefined,
  showRelevance: false,
  editable: false,
  focusable: undefined,
  hits: undefined,
  cols: undefined,
  rows: undefined,
  maxHeight: undefined,
  minHeight: undefined,
  emptyText: '无数据',
  emptyHint: undefined,
  sortable: false,
  remoteSort: false,
  storageKey: undefined,
  loading: false,
  fieldTypes: undefined,
  page: undefined,
  pageSize: undefined,
  pagerDisabled: false,
  took: undefined,
  rowClass: undefined,
  colTips: undefined,
  exportName: undefined,
  exportCell: undefined,
  exportNdjson: false,
  exportNote: '',
  showColCount: true,
  quickFilter: undefined,
  selectable: false,
  semOn: undefined,
  exportRowFilter: undefined,
  rowDrawer: false,
  semRawCols: undefined,
  filterMode: 'AND',
  searchable: false,
  refreshable: false,
  tableBar: false,
  hideBody: false,
  fill: false,
  condTarget: 'SQL',
  condSort: true,
  syncSort: undefined,
  skeletonRows: undefined,
  skeletonH: undefined,
  highlight: false,
  pagerInHead: false,
  viewSeg: false,
  viewPrefKey: undefined,
  jsonHtml: undefined,
  treeData: undefined,
  cardHits: undefined,
  textCols: undefined,
  readable: false,
  columns: undefined,
  rowKey: undefined,
  caption: '',
  zebra: false,
  dense: false,
  emptyIcon: undefined,
  tableClass: '',
  searchPlaceholder: undefined,
  fixed: false,
  rowFilter: undefined,
  rowMenu: false,
  bodyMaxHeight: '',
  barMenuExtra: undefined,
});

const emit = defineEmits<{
  (e: 'update:page', p: number): void;
  (e: 'update:pageSize', s: number): void;
  (e: 'selection-change', rows: unknown[]): void;
  (e: 'sort-change', s: { f: string; d: 'asc' | 'desc' } | null): void;
  (e: 'refresh'): void;
  (e: 'open-doc', hit: Hit): void;
  (e: 'row-context-menu', p: { row: any; index: number; x: number; y: number }): void;
  (e: 'use-as-condition', p: { field: string; value: unknown; type?: string; not?: boolean }): void;
  (e: 'sort-by', p: { field: string; dir: 'asc' | 'desc' }): void;
  (e: 'edit-doc', hit: Hit): void;
  (e: 'delete-doc', hit: Hit): void;
  (e: 'batch-delete', ids: string[]): void;
  (e: 'explain-hit', hit: Hit): void;
  (e: 'xray-hit', hit: Hit): void;
  (e: 'filter-hit', p: { field: string; value: any; op: 'term' | 'match'; not?: boolean }): void;
}>();

const META = ['_id', '_index', '_score'];
const activePinia = getActivePinia();
const store = (activePinia ? useAppStore(activePinia) : { target: '', notify: () => {} }) as ReturnType<typeof useAppStore>;
const router = useRouter();
const slots = useSlots();
const selfInst = getCurrentInstance();
const hasOpenDocListener = computed(() => !!(selfInst?.vnode.props as Record<string, unknown> | null)?.onOpenDoc);

const docMode = computed(() => props.mode === 'doc');
const compactMode = computed(() => props.mode === 'mini');
const isHits = computed(() => props.hits != null);
const isObjectRows = computed(() => !isHits.value && !!props.columns?.length);
const hasRowsSlot = computed(() => !!slots.rows);
const hasDefaultSlot = computed(() => !!slots.default);
const hasPrepend = computed(() => !!slots['bar-prepend']);
const hasBarExtra = computed(() => !!slots['bar-extra']);

const focusableOn = computed(() => props.focusable ?? !compactMode.value);
const showIdx = computed(() => !compactMode.value);
const selOn = computed(() => props.selectable === true || docMode.value);
const barOn = computed(() => docMode.value || !!props.storageKey || props.tableBar);
const miniDbxOn = computed(() =>
  compactMode.value && !hasRowsSlot.value && (
    props.searchable || props.sortable || !!props.exportName || props.tableBar || props.rowDrawer
  ),
);
const dbxInlineOn = computed(() => (!compactMode.value || miniDbxOn.value) && !hasRowsSlot.value);
const exportMenuOn = computed(() => barOn.value || miniDbxOn.value);
const colToolsOn = computed(() => !compactMode.value || barOn.value);
const sortOn = computed(() => docMode.value || props.sortable);
const exportNdjsonOn = computed(() => docMode.value || props.exportNdjson);
const effMaxHeight = computed(() => props.bodyMaxHeight || props.maxHeight || (compactMode.value ? undefined : '420px'));
const effSearchPlaceholder = computed(() => props.searchPlaceholder ?? (compactMode.value ? '搜索…' : '搜索结果…'));
const effEmptyIcon = computed(() => props.emptyIcon ?? (compactMode.value ? Table2 : Inbox));
const effEmptyText = computed(() => (compactMode.value && props.emptyText === '无数据' ? '暂无数据' : props.emptyText));
const skeletonRowsOn = computed(() => props.skeletonRows ?? (docMode.value ? 5 : 3));
const skeletonHOn = computed(() => props.skeletonH ?? (docMode.value ? '26px' : '30px'));
const emptyHintOn = computed(() => props.emptyHint ?? (docMode.value ? '调整查询条件或切换索引后重查' : undefined));
const regionAriaLabel = computed(() =>
  compactMode.value
    ? (props.caption || '数据表格')
    : '查询结果表格（Tab 聚焦后：↑↓ 行导航、Ctrl+F 查找、Esc 退出）',
);

const hitsList = computed(() => asList<Hit>(props.hits as any));

/* ═══ 统一列模型（doc / matrix / object columns 一套归一化） ═══ */
const colDefs = computed<DataGridColumn[]>(() => {
  if (props.columns?.length) return props.columns;
  if (!isHits.value) return (props.cols ?? []).map(k => ({ key: k, label: k }));
  if (docMode.value) {
    const top: string[] = [], sub: string[] = [];
    for (const h of hitsList.value ?? []) {
      const src = h._source || {};
      for (const k of Object.keys(src)) {
        if (!top.includes(k)) top.push(k);
        const v = (src as any)[k];
        if (v && typeof v === 'object' && !Array.isArray(v)) {
          for (const sk of Object.keys(v)) {
            const path = k + '.' + sk;
            if (!sub.includes(path)) sub.push(path);
          }
        }
      }
    }
    return [...top, ...sub].map(k => ({ key: k, label: k }));
  }
  const src = hitsList.value ?? [];
  const keys: string[] = [];
  for (const h of src) {
    for (const k of Object.keys(h._source ?? {})) {
      if (!META.includes(k) && !keys.includes(k)) keys.push(k);
    }
  }
  const prefix: string[] = ['_id'];
  if (src.some(h => h._index != null && h._index !== '')) prefix.push('_index');
  if (src.some(h => h._score != null)) prefix.push('_score');
  return [...prefix, ...keys].map(k => ({ key: k, label: k }));
});

const colDefMap = computed(() => {
  const m = new Map<string, DataGridColumn>();
  for (const c of colDefs.value) m.set(c.key, c);
  return m;
});
const columns = computed<string[]>(() => colDefs.value.map(c => c.key));
function colDefOf(key: string | undefined): DataGridColumn | undefined {
  return key ? colDefMap.value.get(key) : undefined;
}
function colLabel(key: string): string {
  return colDefMap.value.get(key)?.label ?? key;
}
function isColSortable(key: string): boolean {
  if (!sortOn.value) return false;
  return colDefMap.value.get(key)?.sortable !== false;
}

/* ═══ 工具行与聚合菜单（导出 / 视图 互斥 + Esc 回焦） ═══ */
const focused = ref(false);
const expMenuOpen = ref(false);
const viewMenuOpen = ref(false);
const fsViewOpen = ref(false);
const expBtnEl = ref<HTMLButtonElement | null>(null);
const qsearchRef = ref<{ focus: () => void; select: () => void } | null>(null);

function closeMenus() {
  expMenuOpen.value = false;
  viewMenuOpen.value = false;
  fsViewOpen.value = false;
}
function toggleExpMenu() {
  const next = !expMenuOpen.value;
  if (next) { viewMenuOpen.value = false; fsViewOpen.value = false; }
  expMenuOpen.value = next;
}
function onExpMenuShow(v: boolean) {
  if (v) { viewMenuOpen.value = false; fsViewOpen.value = false; }
  expMenuOpen.value = v;
}
function onViewMenuShow(v: boolean) {
  if (v) { expMenuOpen.value = false; fsViewOpen.value = false; }
  viewMenuOpen.value = v;
}
function onExpEsc(e: KeyboardEvent) {
  if (e.key !== 'Escape') return;
  e.stopPropagation();
  expMenuOpen.value = false;
  nextTick(() => expBtnEl.value?.focus());
}
watch(expMenuOpen, (v) => {
  if (v) document.addEventListener('keydown', onExpEsc, true);
  else document.removeEventListener('keydown', onExpEsc, true);
});
onBeforeUnmount(() => document.removeEventListener('keydown', onExpEsc, true));

/* ═══ 偏好与列布局状态 ═══ */
const dimension = computed(() => props.storageKey || (docMode.value ? props.index || null : null));
const {
  on: prefsOn, rowH, setRowH, rowHLabel, cycleRowH,
  visibleCols, colWidths,
  colStyle, startResize, resetColWidths,
  transpose, toggleTranspose,
  transposeN, setTransposeN, transposeNs,
  freezeN, setFreezeN, freezeFirst,
  presets, savePreset, applyPreset, deletePreset,
} = useTablePrefs(dimension, columns, {
  defaultVisibleCols: () => (props.defaultCols?.length ? [...props.defaultCols] : undefined),
  skipColsMemory: !!props.skipColsMemory,
});
const isDense = computed(() => (compactMode.value ? props.dense : rowH.value === 'compact'));
const shownCols = computed<string[]>(() => {
  if (compactMode.value && !barOn.value) return columns.value;
  return visibleCols.value.length ? visibleCols.value : columns.value;
});
const hiddenColCount = computed(() => Math.max(0, columns.value.length - shownCols.value.length));
function resetVisibleCols() { visibleCols.value = [...columns.value]; }

const isFrozenCol = (c: string) => barOn.value && visibleCols.value.indexOf(c) > -1 && visibleCols.value.indexOf(c) < freezeN.value;
function frozenStyle(col: string): Record<string, string> | undefined {
  /* 精确计算前置固定列宽：勾选列 46px + 序号列 52px，修复 selectable 矩阵表冻结列重叠 Bug */
  const basePx = (selOn.value ? 46 : 0) + (showIdx.value ? 52 : 0);
  return frozenStyleOf(visibleCols.value, colWidths.value, col, freezeN.value, basePx, barOn.value) ?? colStyle(col);
}
function thStyleOf(col: string): Record<string, string> | undefined {
  const base = barOn.value ? frozenStyle(col) : colStyle(col);
  const w = colDefOf(col)?.width;
  if (!w) return base;
  return base ? { ...base, width: base.width ?? w } : { width: w };
}
function tdStyleOf(col: string): Record<string, string> | undefined {
  const st = barOn.value ? frozenStyle(col) : colStyle(col);
  if (!st) return undefined;
  return st.width ? { ...st, maxWidth: st.maxWidth ?? st.width } : st;
}

/* ═══ 原始行归一化（hits / 2D rows / object rows 统一成矩阵） ═══ */
function docVal(h: Hit, col: string): any {
  const src = h._source as any;
  if (!col.includes('.')) return src?.[col];
  let cur: any = src;
  for (const seg of col.split('.')) {
    if (cur == null || typeof cur !== 'object') return undefined;
    cur = cur[seg];
  }
  return cur;
}

const rawRows = computed<any[][]>(() => {
  if (isHits.value) {
    if (docMode.value) return (hitsList.value ?? []).map(h => columns.value.map(col => docVal(h, col) ?? null));
    return (hitsList.value ?? []).map(h =>
      columns.value.map(col => {
        switch (col) {
          case '_id': return h._id ?? null;
          case '_index': return h._index ?? null;
          case '_score': return h._score ?? null;
          default: return (h._source ?? {})[col] ?? null;
        }
      }),
    );
  }
  const rs = (props.rows ?? []) as any[];
  if (isObjectRows.value) {
    const keys = columns.value;
    return rs.map(obj => keys.map(k => (obj && typeof obj === 'object' ? obj[k] ?? null : null)));
  }
  return rs.map(r => (Array.isArray(r) ? r.slice() : []));
});

const rawIdxMap = computed(() => {
  const m = new Map<any, number>();
  rawRows.value.forEach((r, i) => m.set(r, i));
  return m;
});

function sourceRowAtRawIdx(rawIdx: number): any {
  if (isHits.value) return hitsList.value?.[rawIdx];
  return ((props.rows ?? []) as any[])[rawIdx];
}

/* ═══ 类型推断与语义格式化 ═══ */
const ISO_DATE_RE = /^\d{4}-\d{2}-\d{2}([T ]\d{2}:\d{2}(:\d{2}(\.\d+)?)?(Z|[+-]\d{2}:?\d{2})?)?$/;
const NUM_SHAPE_RE = /^[+-]?(\d{1,3}(,\d{3})+|\d+)(\.\d+)?%?$/;
const inferredTypes = computed<Record<string, string>>(() => {
  if (isHits.value || compactMode.value) return {};
  const cols = columns.value;
  const sample = rawRows.value.slice(0, 20);
  const out: Record<string, string> = {};
  cols.forEach((c, ci) => {
    let date = 0, num = 0, total = 0;
    for (const r of sample) {
      const v = r[ci];
      if (v === null || v === undefined || v === '') continue;
      total++;
      if (typeof v === 'number') num++;
      else if (typeof v === 'string') {
        if (ISO_DATE_RE.test(v)) date++;
        else if (NUM_SHAPE_RE.test(v)) num++;
      }
    }
    if (total > 0 && date / total >= 0.5) out[c] = 'date';
    else if (total > 0 && num / total >= 0.5) out[c] = 'double';
  });
  return out;
});

const docSampledTypes = computed<Record<string, string>>(() => {
  if (!docMode.value) return {};
  const out: Record<string, string> = {};
  const sample = (hitsList.value ?? []).slice(0, 20);
  for (const c of columns.value) {
    let date = 0, num = 0, total = 0;
    for (const h of sample) {
      const v = docVal(h as any, c);
      if (v === null || v === undefined || v === '') continue;
      total++;
      if (typeof v === 'number') num++;
      else if (typeof v === 'string') {
        if (ISO_DATE_RE.test(v)) date++;
        else if (NUM_SHAPE_RE.test(v)) num++;
      }
    }
    if (total > 0 && date / total >= 0.5) out[c] = 'date';
    else if (total > 0 && num / total >= 0.5) out[c] = 'double';
  }
  return out;
});

const hasTypes = computed(() =>
  (!!props.fieldTypes && Object.keys(props.fieldTypes).length > 0)
  || Object.keys(inferredTypes.value).length > 0,
);
function effType(col: string): string | undefined {
  return props.fieldTypes?.[col] ?? inferredTypes.value[col];
}
const cpTypes = computed<Record<string, string>>(() => ({ ...inferredTypes.value, ...props.fieldTypes }));

/* ═══ 排序管线（单源 useSortChain：三档全覆盖，支持多键排序与远端排序） ═══ */
const expandedCells = ref<Set<string>>(new Set());
const chain = useSortChain({
  lsBase: () => (dimension.value ? 'es_tbl_sort:' + dimension.value : null),
  isRemote: () => props.remoteSort,
  syncWired: () => props.syncSort !== undefined,
  emitIntent: (s) => emit('sort-change', s),
  onLocalChange: () => {
    expandedCells.value = new Set();
    queueMicrotask(() => { expandedRows.value = new Set(); });
  },
  notify: (m) => store.notify('warning', m),
});
const sortSpec = chain.sortSpec;
const dispChain = chain.dispChain;
const chainCount = chain.chainCount;
const chainHas = chain.chainHas;
const chainDir = chain.chainDir;
const chainOrd = chain.chainOrd;

watch(() => props.syncSort, (s) => {
  if (s === undefined || !props.remoteSort) return;
  chain.applySync(s);
}, { immediate: true });

const sortGuard = sortableGuard((c) => effType(c));
function remoteSortBlocked(c: string): boolean {
  if (!props.remoteSort) return false;
  const r = resolveSortField(c, props.fieldTypes);
  if (r.ok) return false;
  store.notify('warning', r.reason || '该列不支持排序');
  return true;
}
function onSort(i: number, shift = false) {
  if (!sortOn.value) return;
  if (qDragClickSuppressed()) return;
  const name = shownCols.value[i];
  if (!name || !isColSortable(name)) return;
  if (!sortGuard(name)) return;
  if (remoteSortBlocked(name)) return;
  chain.sortBy(name, undefined, shift);
}
function directSort(col: string, _ci: number, dir: 1 | -1) {
  if (!sortOn.value) return;
  if (remoteSortBlocked(col)) return;
  chain.sortBy(col, dir === 1 ? 'asc' : 'desc');
}
function ariaSortOf(c: string): 'ascending' | 'descending' | 'none' | undefined {
  if (!isColSortable(c)) return undefined;
  if (chainCount.value > 0 && dispChain.value[0]?.f === c) {
    return dispChain.value[0].d === 'asc' ? 'ascending' : 'descending';
  }
  return compactMode.value ? 'none' : undefined;
}
function sortInd(i: number): string {
  const c = shownCols.value[i];
  if (!chainHas(c)) return '⇅';
  return chainDir(c) === 'desc' ? '↓' : '↑';
}

/* ═══ 列拖拽重排 ═══ */
const {
  dragCol: qDragCol, overCol: qDragOver, overPlace: qDragPlace,
  onDragStart: qOnDragStart, onDragOver: qOnDragOver, onDrop: qOnDrop, onDragEnd: qOnDragEnd,
  isClickSuppressed: qDragClickSuppressed,
} = useColDrag({
  cols: visibleCols,
  frozenFirst: () => barOn.value && freezeFirst.value,
});

/* ═══ 列筛选 + 快捷过滤（单源） ═══ */
function qColVal(row: any[], col: string): any {
  const i = columns.value.indexOf(col);
  return i >= 0 ? row[i] : undefined;
}
const filters = useColFilters({
  rows: () => rawRows.value,
  getVal: (row, col) => qColVal(row, col),
  labelOf: (v) => (v === null || v === undefined ? '∅' : fullText(v)),
  cols: () => shownCols.value,
  onAutoClear: () => { expandedCells.value = new Set(); },
});
const {
  colFilters, rangeFilters, containsFilters, normVal, activeFilterCount,
  toggleFilterVal, setRangeFilter, rangeOn, containsOn, setContainsFilter,
  clearFilter, clearAllFilters,
} = filters;
const filterLabel = filters.labelOf;
function funnelOn(c: string): boolean {
  return !!(colFilters.value[c]?.length || rangeOn(rangeFilters.value[c]) || containsOn(c));
}
watch(colFilters, () => {
  expandedCells.value = new Set();
  expandedRows.value = new Set();
}, { deep: true });

const filterPop = ref<{ col: string; x: number; y: number } | null>(null);
const filterKw = ref('');
const fvals = computed(() => filters.filterVals(filterPop.value?.col ?? '', filterKw.value));
function openFilter(e: MouseEvent, col: string) {
  filterKw.value = '';
  filterPop.value = { col, x: e.clientX, y: e.clientY };
}

const { filterModeLive, toggleFilterMode } = useFilterMode(props);
const filteredRows = computed(() => filters.filterRows(rawRows.value, filterModeLive.value));

/* ═══ DBX 级增强态：表头内联列筛行 / 二维单元格光标 / 底部实时值检视器 / 双行差异对比 ═══ */
const inlineFilterOn = ref(false);
const inlineFilters = ref<Record<string, string>>({});
const inspectorOn = ref(false);
const activeCell = ref<{ ri: number; ci: number } | null>(null);
const rowDiffOpen = ref(false);
const rowDiffOnlyDiff = ref(false);
const rowDiffPair = ref<{ a: Record<string, unknown>; b: Record<string, unknown>; labels: [string, string] } | null>(null);

const activeInlineFilterCount = computed(() =>
  Object.values(inlineFilters.value).filter(v => String(v || '').trim().length > 0).length,
);
function setInlineFilter(col: string, val: string) {
  inlineFilters.value = { ...inlineFilters.value, [col]: val };
}
function clearInlineFilters() {
  inlineFilters.value = {};
}
function toggleInlineFilter(on: boolean) {
  inlineFilterOn.value = on;
  if (!on && activeInlineFilterCount.value) clearInlineFilters();
}
function clearAllFiltersAndInline() {
  clearAllFilters();
  clearInlineFilters();
}

const searchableKw = ref('');
const quickFilterEff = computed<string | undefined>(() => {
  if (!props.searchable) return props.quickFilter;
  const k = searchableKw.value.trim();
  return k || props.quickFilter;
});
const quickActive = computed(() => !!(quickFilterEff.value && quickFilterEff.value.trim().length > 0) || activeInlineFilterCount.value > 0);

const quickRows = computed(() => {
  let base = filteredRows.value;
  const activePairs = Object.entries(inlineFilters.value).filter(([, expr]) => String(expr || '').trim().length > 0);
  if (activePairs.length) {
    base = base.filter(row => activePairs.every(([col, expr]) => matchInlineFilterExpr(qColVal(row, col), expr)));
  }
  const q = quickFilterEff.value?.trim().toLowerCase();
  if (!q) return base;
  if (props.rowFilter) {
    return base.filter(r => {
      const rawIdx = rawIdxMap.value.get(r);
      const src = rawIdx != null ? sourceRowAtRawIdx(rawIdx) : r;
      return props.rowFilter!(src as Record<string, unknown>, q);
    });
  }
  return quickFilterRows(base, quickFilterEff.value, shownCols.value, (row, c) => qColVal(row, c), fullText);
});

const sortedRows = computed(() => {
  if (!sortOn.value || !sortSpec.value.length) return quickRows.value;
  const spec = sortSpec.value.map(k => ({ i: columns.value.indexOf(k.f), mul: k.d === 'asc' ? 1 : -1 }));
  if (spec.some(s => s.i < 0)) return quickRows.value;
  return quickRows.value.slice().sort((a, b) => {
    for (const { i, mul } of spec) {
      const av = a[i]; const bv = b[i];
      const blank = av == null || av === '' || bv == null || bv === '';
      const r = compareVals(av, bv);
      if (r !== 0) return blank ? r : r * mul;
    }
    return 0;
  });
});

function clearAllFiltersAndSearch() {
  clearAllFilters();
  clearInlineFilters();
  searchableKw.value = '';
}

const isQuickFilteredEmpty = computed(() => rawRows.value.length > 0 && quickActive.value && sortedRows.value.length === 0);
const isEmpty = computed(() => {
  if (!rawRows.value.length) return true;
  return isQuickFilteredEmpty.value;
});

/* ═══ 统一分页管线（远端受控分页 + 客户端分页，修复页大小切换无效 Bug） ═══ */
const isServerPaged = computed(() => props.page != null && props.pageSize != null && props.total != null);
const isClientPaged = computed(() => props.page == null && props.pageSize != null && props.pageSize > 0);
const localPage = ref(1);
const localPageSize = ref(props.pageSize && props.pageSize > 0 ? props.pageSize : 20);
watch(() => props.pageSize, (v) => {
  if (v != null && v > 0) {
    localPageSize.value = v;
    localPage.value = 1;
  }
});
watch([searchableKw, sortSpec, () => props.quickFilter], () => {
  if (isClientPaged.value) localPage.value = 1;
}, { deep: true });

const clientTotalPages = computed(() => Math.max(1, Math.ceil(sortedRows.value.length / Math.max(1, localPageSize.value))));
watch(clientTotalPages, (tp) => {
  if (localPage.value > tp) localPage.value = tp;
});

const activePage = computed(() => (isServerPaged.value ? (props.page ?? 1) : localPage.value));
const activePageSize = computed(() => (isServerPaged.value ? (props.pageSize ?? 20) : localPageSize.value));
const activeTotalPages = computed(() =>
  isServerPaged.value
    ? Math.max(1, Math.ceil((props.total ?? 0) / Math.max(1, activePageSize.value)))
    : clientTotalPages.value,
);
const pagedOffset = computed(() => (isClientPaged.value ? (localPage.value - 1) * localPageSize.value : 0));

function onPageChange(p: number) {
  if (isServerPaged.value) {
    emit('update:page', p);
  } else if (isClientPaged.value) {
    localPage.value = p;
    emit('update:page', p);
  }
}
function onPageSizeChange(s: number) {
  if (isServerPaged.value) {
    emit('update:pageSize', s);
  } else if (isClientPaged.value) {
    localPageSize.value = s;
    localPage.value = 1;
    emit('update:pageSize', s);
  }
}

const pagerHeadOn = computed(() => (props.pagerInHead === true || docMode.value) && isServerPaged.value);
const clientPagerVisible = computed(() =>
  isClientPaged.value
  && sortedRows.value.length > 0
  && (clientTotalPages.value > 1 || sortedRows.value.length > Math.min(10, localPageSize.value) || localPageSize.value !== (props.pageSize ?? 20)),
);
const pagerBottomOn = computed(() =>
  !props.hideBody
  && !loadingOrEmptyForPager.value
  && (
    (isServerPaged.value && !pagerHeadOn.value)
    || clientPagerVisible.value
  ),
);
const loadingOrEmptyForPager = computed(() => {
  if (bodyHidden.value) return false;
  if (props.loading) return true;
  if (!hasRowsSlot.value && isEmpty.value) return true;
  return false;
});

/* 轻量工具行门控（无完整 barOn 时，只要开了搜索/刷新/miniDbx/prepend/分页/视图切换即展示单行工具栏） */
const lightBarOn = computed(() =>
  !barOn.value && (props.searchable || props.refreshable || miniDbxOn.value || hasBarExtra.value || hasPrepend.value || pagerHeadOn.value || viewSegOn.value),
);

/* ═══ 渲染截断 / 客户端切片统一收口 ═══ */
const rootEl = ref<HTMLElement | null>(null);
const { rows: progressiveRows, truncated: renderTruncated, renderMore, truncSentinel } =
  useRenderMore(() => sortedRows.value, () => rootEl.value);

const renderRowsRaw = computed<any[][]>(() => {
  if (isClientPaged.value) {
    const start = pagedOffset.value;
    return sortedRows.value.slice(start, start + localPageSize.value);
  }
  return progressiveRows.value;
});

const renderRows = computed<any[][]>(() => {
  const cols = columns.value;
  const shown = shownCols.value;
  if (shown.length === cols.length && shown.every((c, i) => c === cols[i])) return renderRowsRaw.value;
  const idxs = shown.map(c => cols.indexOf(c));
  return renderRowsRaw.value.map(r => idxs.map(ix => (ix >= 0 ? r[ix] : undefined)));
});

const pagedSourceRows = computed<any[]>(() => {
  if (!props.rows?.length && !hitsList.value?.length) return [];
  return renderRowsRaw.value.map(r => {
    const rawIdx = rawIdxMap.value.get(r);
    return rawIdx != null ? sourceRowAtRawIdx(rawIdx) : r;
  });
});

function rawIdxOf(ri: number): number | undefined {
  const row = renderRowsRaw.value[ri];
  return row ? rawIdxMap.value.get(row) : undefined;
}
function slotRowAt(ri: number): any {
  if (isObjectRows.value || docMode.value) {
    const rawIdx = rawIdxOf(ri);
    if (rawIdx != null) return sourceRowAtRawIdx(rawIdx);
  }
  return renderRowsRaw.value[ri] ?? renderRows.value[ri];
}

/* ═══ 视图档状态机（表格 / JSON / Tree / 卡片：全视图同步筛选排序 + 去除空操作列 + 智能标识） ═══ */
const viewSegOn = computed(() => props.viewSeg === true);
const ROW_JSON_MAX = 500;
const ACTION_COL_RE = /^(操作|actions?|ops)$/i;
const ROW_ID_KEYS = ['_id', 'id', 'index', '索引', 'name', '名称', '集群', 'cluster', '节点', 'node', 'template', '模板', 'user', '用户名', 'role', '角色', 'jobId', 'key'] as const;

const actionColIdxSet = computed<Set<number>>(() => {
  const set = new Set<number>();
  const cols = columns.value;
  const rows = rawRows.value;
  cols.forEach((c, idx) => {
    const lbl = colLabel(c);
    if (!ACTION_COL_RE.test(c) && !ACTION_COL_RE.test(lbl)) return;
    const allEmpty = !rows.length || rows.every(r => r?.[idx] == null || String(r[idx]).trim() === '');
    if (allEmpty) set.add(idx);
  });
  return set;
});
function isActionOnlyCol(col: string): boolean {
  const idx = columns.value.indexOf(col);
  return idx >= 0 && actionColIdxSet.value.has(idx);
}
function pickRowLabel(d: Record<string, unknown> | null | undefined, i: number): string {
  if (d && typeof d === 'object') {
    for (const k of ROW_ID_KEYS) {
      const v = d[k];
      if (v != null && String(v).trim()) return String(v).trim();
    }
  }
  return `第 ${i + 1} 行`;
}
const altItemLabel = computed(() => (isHits.value || docMode.value ? '文档' : '记录'));
const altOpenLabel = '打开文档';

/* alt 备选视图与表格共享 sortedRows 筛选+排序结果，消除切换 JSON/Tree/卡片后搜索框失效的割裂感 */
const altSortedEntries = computed<Array<{ row: any[]; rawIdx: number }>>(() =>
  sortedRows.value.map((row, fallbackIdx) => ({
    row,
    rawIdx: rawIdxMap.value.get(row) ?? fallbackIdx,
  })),
);
const altSortedHits = computed<Hit[] | undefined>(() => {
  if (!hitsList.value?.length) return undefined;
  return altSortedEntries.value
    .map(e => hitsList.value?.[e.rawIdx])
    .filter((h): h is Hit => !!h);
});

const derivedRowDocs = computed<Record<string, unknown>[] | undefined>(() => {
  const cs = columns.value;
  const entries = altSortedEntries.value;
  if (!cs.length || !rawRows.value.length) return undefined;
  const dataIdxs = cs.map((_, j) => j).filter(j => !actionColIdxSet.value.has(j));
  const keys = dataIdxs.map(j => {
    const c = cs[j];
    return c && String(c).trim() ? String(c) : 'c' + j;
  });
  return entries.map(({ row }) => {
    const o: Record<string, unknown> = {};
    dataIdxs.forEach((j, kIdx) => { o[keys[kIdx]!] = row?.[j] ?? null; });
    return o;
  });
});
const derivedJsonHtml = computed<string | undefined>(() => {
  if (hitsList.value?.length) {
    const hs = altSortedHits.value ?? [];
    const docs = hs.slice(0, ROW_JSON_MAX).map(h => ({ _id: h._id, ...(h._source ?? {}) }));
    const payload = hs.length > ROW_JSON_MAX
      ? { note: `仅显示前 ${ROW_JSON_MAX} 条（共 ${hs.length} 条）`, hits: docs }
      : docs;
    return highlightJson(JSON.stringify(payload, null, 2));
  }
  const docs = derivedRowDocs.value;
  if (!docs) return undefined;
  const rows = docs.slice(0, ROW_JSON_MAX);
  const payload = docs.length > ROW_JSON_MAX
    ? { note: `仅显示前 ${ROW_JSON_MAX} 行（共 ${docs.length} 行）`, rows }
    : rows;
  return highlightJson(JSON.stringify(payload, null, 2));
});
const effJsonHtml = computed(() => props.jsonHtml ?? derivedJsonHtml.value);
const rowsDerivable = computed(() => !!(columns.value.length && rawRows.value.length));
const altJsonAvailable = computed(() => props.jsonHtml != null || rowsDerivable.value);
const altTreeAvailable = computed(() => props.treeData != null || rowsDerivable.value);
const altCardAvailable = computed(() => props.cardHits != null || (!props.treeData && rowsDerivable.value));

const effTreeData = computed(() => {
  if (props.treeData != null) return props.treeData;
  if (altSortedHits.value) return altSortedHits.value.map(h => ({ _id: h._id, ...(h._source ?? {}) }));
  return derivedRowDocs.value;
});
const derivedCardHits = computed<Hit[] | undefined>(() => {
  if (props.treeData) return undefined;
  if (altSortedHits.value) {
    return altSortedHits.value.map((h, i) => ({
      ...h,
      _rowIdx: altSortedEntries.value[i]?.rawIdx ?? i,
    }) as unknown as Hit);
  }
  const docs = derivedRowDocs.value;
  if (docs) return docs.map((d, i) => {
    const src: Record<string, unknown> = {};
    for (const [k, v] of Object.entries(d)) if (k !== '_id') src[k] = v;
    const label = pickRowLabel(d, i);
    const rawIdx = altSortedEntries.value[i]?.rawIdx ?? i;
    return { _id: label, _source: src, _rowIdx: rawIdx } as unknown as Hit;
  });
  return undefined;
});
const effCardHits = computed(() => props.cardHits ?? derivedCardHits.value);
const effDocs = computed<Array<Record<string, unknown>> | undefined>(() =>
  (altSortedHits.value ? (altSortedHits.value as unknown as Array<Record<string, unknown>>) : derivedRowDocs.value),
);
const effDocIds = computed<string[] | undefined>(() => effDocs.value?.map((d, i) => pickRowLabel(d, i)));

const isDerivedAlt = computed(() => props.treeData == null && props.cardHits == null && props.jsonHtml == null);
const altScope = ref<'single' | 'all'>('single');
const altCanToggleScope = computed(() => isDerivedAlt.value && (effDocs.value?.length ?? 0) > 1);
const altDocsDerived = computed(() => isDerivedAlt.value && altScope.value === 'single');
const altDocIdx = ref(0);
watch(() => effDocs.value, () => { altDocIdx.value = 0; });

function docPayloadAt(i: number): Record<string, unknown> | undefined {
  if (altSortedHits.value) {
    const h = altSortedHits.value[i];
    return h ? { _id: h._id, ...(h._source ?? {}) } : undefined;
  }
  return derivedRowDocs.value?.[i];
}
const altDocJsonHtml = computed(() => {
  if (!altDocsDerived.value) return undefined;
  const d = docPayloadAt(altDocIdx.value);
  return d ? highlightJson(JSON.stringify(d, null, 2)) : '';
});
const altDocTreeData = computed(() => {
  if (!altDocsDerived.value) return undefined;
  const d = docPayloadAt(altDocIdx.value);
  return d ? [d] : [];
});
function openAltDocAt(i: number) {
  const hostOwnsOpen = hasOpenDocListener.value && (!!hitsList.value?.length || !isDerivedAlt.value);
  if (props.rowDrawer && !docMode.value && !hostOwnsOpen) {
    const rawIdx = altSortedEntries.value[i]?.rawIdx ?? i;
    rdwRow.value = { ri: rawIdx, raw: true };
    return;
  }
  const d = effDocs.value?.[i];
  if (d) emit('open-doc', d as unknown as Hit);
}
function openAltCardDoc(hit: Hit) {
  const hostOwnsOpen = hasOpenDocListener.value && (!!hitsList.value?.length || !isDerivedAlt.value);
  if (props.rowDrawer && !docMode.value && !hostOwnsOpen) {
    const idx = (hit as unknown as { _rowIdx?: number })?._rowIdx;
    if (typeof idx === 'number' && idx >= 0 && idx < rawRows.value.length) {
      rdwRow.value = { ri: idx, raw: true };
      return;
    }
    const i = Number(hit?._id);
    if (Number.isFinite(i) && i > 0) { rdwRow.value = { ri: i - 1, raw: true }; return; }
  }
  emit('open-doc', hit);
}

const ALT_VIEW_KEYS = ['table', 'json', 'tree', 'cards'] as const;
const altViewPref = props.viewPrefKey ? usePref<string>(props.viewPrefKey, 'table') : ref<string>('table');
const altView = computed<'table' | 'json' | 'tree' | 'cards'>({
  get: () => normalizePrefEnum(altViewPref.value, ALT_VIEW_KEYS, 'table'),
  set: v => { altViewPref.value = v; },
});
const effView = computed<'table' | 'json' | 'tree' | 'cards'>(() => {
  const v = altView.value;
  if (v === 'json' && !altJsonAvailable.value) return 'table';
  if (v === 'tree' && !altTreeAvailable.value) return 'table';
  if (v === 'cards' && !altCardAvailable.value) return 'table';
  return v;
});
const hasBuiltInAlt = computed(() => viewSegOn.value && effView.value !== 'table');
const altFilteredEmpty = computed(() =>
  isDerivedAlt.value && rawRows.value.length > 0 && sortedRows.value.length === 0,
);
const bodyHidden = computed(() => props.hideBody === true || (viewSegOn.value && effView.value !== 'table'));
const altJsonBox = ref<{ preEl: HTMLElement | null } | null>(null);
const altTreeBox = ref<{ treeEl: HTMLElement | null } | null>(null);
watch([effView, () => hitsList.value, altDocIdx], () => {
  nextTick(() => {
    const el = (effView.value === 'json' ? altJsonBox.value?.preEl : effView.value === 'tree' ? altTreeBox.value?.treeEl : null)?.parentElement;
    if (el) el.scrollTop = 0;
  });
});
const cardHitsAdapted = computed(() => effCardHits.value?.map(h => ({ ...h, _score: h._score ?? null })));
watch(bodyHidden, h => { if (h && focused.value) focused.value = false; });

const transposeOn = computed(() => (docMode.value ? transpose.value : (!isHits.value && !compactMode.value && transpose.value)));
const transposeRows = computed<any[][]>(() => sortedRows.value.slice(0, transposeN.value));
const transposeNOpts = computed(() => transposeNs.map(n => ({ label: n + ' 行', value: n })));
const transposeCount = computed(() => Math.min(transposeN.value, sortedRows.value.length));

/* ═══ 行多选（支持 rowKey 稳定保活，轮询刷新不丢勾选） ═══ */
const selSet = ref<Set<number>>(new Set());
const selKeys = ref<Set<string>>(new Set());

function stableKeyOfRawIdx(rawIdx: number): string | null {
  if (props.rowKey) {
    if (isHits.value) {
      const h = hitsList.value?.[rawIdx];
      const v = props.rowKey === '_id' ? h?._id : h?._source?.[props.rowKey];
      return v != null ? String(v) : null;
    }
    if (isObjectRows.value) {
      const obj = ((props.rows ?? []) as any[])[rawIdx];
      const v = obj?.[props.rowKey];
      return v != null ? String(v) : null;
    }
    const colIdx = columns.value.indexOf(props.rowKey);
    if (colIdx >= 0) {
      const v = rawRows.value[rawIdx]?.[colIdx];
      return v != null ? String(v) : null;
    }
  }
  return null;
}

const useKeyedSel = computed(() => !!props.rowKey);
const selCount = computed(() => selSet.value.size);
const selectedRowsList = computed<unknown[]>(() => {
  if (!selSet.value.size) return [];
  const out: unknown[] = [];
  for (const i of [...selSet.value].sort((a, b) => a - b)) {
    const v = sourceRowAtRawIdx(i);
    if (v !== undefined) out.push(v);
  }
  return out;
});

function isSelRow(ri: number): boolean {
  const i = rawIdxOf(ri);
  return i != null && selSet.value.has(i);
}
function syncKeysFromSet() {
  if (!useKeyedSel.value) return;
  const ks = new Set<string>();
  for (const i of selSet.value) {
    const k = stableKeyOfRawIdx(i);
    if (k != null) ks.add(k);
  }
  selKeys.value = ks;
}
function emitSelection() {
  if (!props.selectable) return;
  const out: unknown[] = [];
  for (const i of [...selSet.value].sort((a, b) => a - b)) {
    const v = sourceRowAtRawIdx(i);
    if (v !== undefined) out.push(v);
  }
  emit('selection-change', out);
}
function toggleSelRow(ri: number) {
  const i = rawIdxOf(ri);
  if (i == null) return;
  const n = new Set(selSet.value);
  if (n.has(i)) n.delete(i); else n.add(i);
  selSet.value = n;
  syncKeysFromSet();
  emitSelection();
}
const allSel = computed(() => {
  if (!selOn.value || !sortedRows.value.length) return false;
  return sortedRows.value.every(row => {
    const i = rawIdxMap.value.get(row);
    return i != null && selSet.value.has(i);
  });
});
const partialScope = computed(() =>
  props.moreRows === true || Number(props.total ?? 0) > (props.rows?.length ?? hitsList.value?.length ?? 0),
);
const allSelHint = computed(() => {
  if (!partialScope.value) return '全选/取消全选（当前视图全部行）';
  const n = sortedRows.value.length;
  const total = Number(props.total ?? 0);
  return total > n
    ? `全选/取消全选（仅当前已加载的 ${n} 行；共 ${total} 条，未加载的不在其中）`
    : `全选/取消全选（仅当前已加载的 ${n} 行；结果未取完，未加载的不在其中）`;
});
function toggleAllSel() {
  if (allSel.value) {
    selSet.value = new Set();
  } else {
    const n = new Set<number>();
    for (const row of sortedRows.value) {
      const i = rawIdxMap.value.get(row);
      if (i != null) n.add(i);
    }
    selSet.value = n;
  }
  syncKeysFromSet();
  emitSelection();
}
function clearSelRows() {
  selSet.value = new Set();
  selKeys.value = new Set();
  emitSelection();
}
function invertSelRows() {
  const view = new Set<number>();
  for (const row of sortedRows.value) {
    const i = rawIdxMap.value.get(row);
    if (i != null) view.add(i);
  }
  const n = new Set<number>();
  for (const i of view) if (!selSet.value.has(i)) n.add(i);
  for (const i of selSet.value) if (!view.has(i)) n.add(i);
  selSet.value = n;
  syncKeysFromSet();
  emitSelection();
}

watch(rawRows, () => {
  if (!selOn.value) return;
  if (useKeyedSel.value && selKeys.value.size) {
    /* 有 rowKey 时按主键自动回映新行集，轮询刷新不丢勾 */
    const next = new Set<number>();
    const keptKeys = new Set<string>();
    for (let i = 0; i < rawRows.value.length; i++) {
      const k = stableKeyOfRawIdx(i);
      if (k != null && selKeys.value.has(k)) {
        next.add(i);
        keptKeys.add(k);
      }
    }
    const changed = next.size !== selSet.value.size || [...next].some(i => !selSet.value.has(i));
    selSet.value = next;
    selKeys.value = keptKeys;
    if (changed) emitSelection();
    return;
  }
  if (!selSet.value.size) return;
  selSet.value = new Set();
  emitSelection();
});

const colSpan = computed(() =>
  shownCols.value.length + (selOn.value ? 1 : 0) + (showIdx.value ? 1 : 0) + (docMode.value ? 1 : 0),
);

/* ═══ 单元格聚合 & 矩阵框选 ═══ */
const aggCells = ref<Set<string>>(new Set());
const aggCellKey = (ri: number, ci: number) => ri + ':' + ci;
const isAggCell = (ri: number, ci: number) => aggCells.value.has(aggCellKey(ri, ci));
function toggleAggCell(ri: number, ci: number) {
  const k = aggCellKey(ri, ci);
  if (aggCells.value.has(k)) aggCells.value.delete(k);
  else aggCells.value.add(k);
  aggCells.value = new Set(aggCells.value);
}
const aggCellStats = computed(() => {
  if (!aggCells.value.size) return null;
  const vals: number[] = [];
  for (const k of aggCells.value) {
    const [ri, ci] = k.split(':').map(Number);
    const v = renderRows.value[ri!]?.[ci!];
    if (typeof v === 'number' && Number.isFinite(v)) vals.push(v);
  }
  return { picked: aggCells.value.size, ...summarize(vals) };
});
function clearAggCells() { aggCells.value = new Set(); }
watch([() => renderRows.value.length, () => shownCols.value.length], () => clearAggCells());

const regionAnchor = ref<{ ri: number; ci: number } | null>(null);
const region = ref<{ ri1: number; ri2: number; ci1: number; ci2: number } | null>(null);
let regionSuppressClick = false;
const regionKeys = computed(() => {
  const s = new Set<string>();
  const r = region.value;
  if (r) for (let ri = r.ri1; ri <= r.ri2; ri++) for (let ci = r.ci1; ci <= r.ci2; ci++) s.add(cellKey(ri, ci));
  return s;
});
const regionCellCount = computed(() => {
  const r = region.value;
  return r ? (r.ri2 - r.ri1 + 1) * (r.ci2 - r.ci1 + 1) : 0;
});
function isRegionCell(ri: number, ci: number): boolean { return regionKeys.value.has(cellKey(ri, ci)); }
const {
  touchAnchor, isSyntheticTouchDown,
  onCellPointerDown, onCellPointerUp, clearRegion,
} = useTouchRegion(region);

function onRegionStart(e: MouseEvent, ri: number, ci: number) {
  if ((compactMode.value && !miniDbxOn.value) || e.button !== 0 || e.ctrlKey || e.metaKey) return;
  if (isSyntheticTouchDown()) return;
  regionAnchor.value = { ri, ci };
  region.value = null;
  window.addEventListener('mousemove', onRegionMove);
  window.addEventListener('mouseup', onRegionEnd, { once: true });
}
function onRegionMove(e: MouseEvent) {
  const a = regionAnchor.value;
  if (!a) return;
  const td = (e.target as HTMLElement | null)?.closest?.('td.dg-cell') as HTMLElement | null;
  if (!td?.dataset.ri || !td.dataset.col) return;
  const ri = Number(td.dataset.ri);
  const ci = shownCols.value.indexOf(td.dataset.col);
  if (isNaN(ri) || ci < 0) return;
  if (ri === a.ri && ci === a.ci) { region.value = null; return; }
  region.value = { ri1: Math.min(a.ri, ri), ri2: Math.max(a.ri, ri), ci1: Math.min(a.ci, ci), ci2: Math.max(a.ci, ci) };
}
function onRegionEnd() {
  window.removeEventListener('mousemove', onRegionMove);
  regionAnchor.value = null;
  if (region.value) {
    regionSuppressClick = true;
    setTimeout(() => { regionSuppressClick = false; }, 0);
  }
}
const regionSummary = computed(() => {
  const r = region.value;
  if (!r) return null;
  const vals: unknown[] = [];
  for (let ri = r.ri1; ri <= r.ri2; ri++) {
    const row = renderRows.value[ri];
    if (!row) continue;
    for (let ci = r.ci1; ci <= r.ci2; ci++) vals.push(row[ci]);
  }
  const nums = vals.filter((v): v is number => typeof v === 'number' && isFinite(v));
  if (!nums.length) return { numCount: 0, count: vals.length, sum: 0, avg: null as number | null };
  const sum = nums.reduce((a, b) => a + b, 0);
  return { numCount: nums.length, count: vals.length, sum, avg: sum / nums.length };
});
async function copyRegionMatrix(fmt: 'tsv' | 'json') {
  const r = region.value;
  if (!r) return;
  const cols = shownCols.value.slice(r.ci1, r.ci2 + 1);
  const rows: any[][] = [];
  for (let ri = r.ri1; ri <= r.ri2; ri++) {
    const row = renderRows.value[ri];
    if (row) rows.push(cols.map((c) => { const ci = shownCols.value.indexOf(c); return row[ci] ?? null; }));
  }
  if (!rows.length) return;
  const text = fmt === 'tsv'
    ? [cols.join('\t'), ...rows.map(row => row.map(v => (v == null ? '' : typeof v === 'object' ? JSON.stringify(v) : String(v)).replace(/[\t\r\n]/g, ' ')).join('\t'))].join('\n')
    : JSON.stringify(rows, null, 2);
  const ok = await copyText(text);
  store.notify(ok ? 'success' : 'error', ok ? `已复制选区 ${rows.length} 行 × ${cols.length} 列（${fmt.toUpperCase()}）` : '复制失败');
}
watch([() => renderRows.value.length, () => shownCols.value.length], () => { region.value = null; });

const showStatusBar = computed(() => {
  if (props.loading || isEmpty.value || hasRowsSlot.value) return false;
  if (compactMode.value) return !!(region.value || (selOn.value && selCount.value) || aggCellStats.value || (miniDbxOn.value && activeCell.value));
  return true;
});

/* ═══ 列宽测量与拖拽 ═══ */
const wrapRef = ref<HTMLElement>();
const wrapStyle = computed(() => {
  const s: Record<string, string> = {};
  if (effMaxHeight.value) s.maxHeight = effMaxHeight.value;
  if (props.minHeight) s.minHeight = props.minHeight;
  return Object.keys(s).length ? s : undefined;
});
const tableWidthStyle = computed(() => (
  Object.keys(colWidths.value).length ? { width: 'max-content', minWidth: '100%' } : undefined
));
function beginColResize(e: MouseEvent, col: string) {
  if (!Object.keys(colWidths.value).length) {
    const ths = wrapRef.value ? [...wrapRef.value.querySelectorAll<HTMLElement>('th[data-col]')] : [];
    const measured: Record<string, number> = {};
    for (const th of ths) {
      const name = th.dataset.col;
      const w = th.getBoundingClientRect().width;
      if (name && w > 0) measured[name] = Math.round(w);
    }
    if (Object.keys(measured).length) colWidths.value = measured;
  }
  startResize(e, col);
}

const { fitCol, fitAll } = useColFit({
  rootEl: () => rootEl.value,
  cols: () => shownCols.value,
  nameSel: '.dg-th-name',
  cellOffset: () => (selOn.value ? 1 : 0) + (showIdx.value ? 1 : 0),
  setWidth: (col, w) => { colWidths.value = { ...colWidths.value, [col]: w }; },
});

/* ═══ 行展开 / 单元格点击 / 自定义行菜单 ═══ */
const cellMenu = ref<{ x: number; y: number; ri: number; ci: number } | null>(null);
const {
  barMenu, colMenu, expandedRows,
  openBarMenu, openColMenu, onColMenuKey, toggleRowExpand, nudgeColWidth, closeCellMenu,
} = useTableMenus({
  getColWidth: c => colWidths.value[c] ?? 160,
  setColWidth: (c, w) => { colWidths.value = { ...colWidths.value, [c]: w }; },
  closeCellMenu: () => { cellMenu.value = null; },
});
function onThCtx(e: MouseEvent, col: string) {
  e.preventDefault();
  openColMenu(e, col);
}
function onTdCtx(e: MouseEvent, ri: number, ci: number) {
  e.preventDefault();
  cellMenu.value = { x: e.clientX, y: e.clientY, ri, ci };
}
function openCellMenuAt(x: number, y: number, ri: number, ci: number) {
  cellMenu.value = { x, y, ri, ci };
}
function onCustomRowCtx(e: MouseEvent, ri: number) {
  if (!props.rowMenu) return;
  e.preventDefault();
  emit('row-context-menu', { row: slotRowAt(ri), index: ri, x: e.clientX, y: e.clientY });
}
function onCustomRowKey(e: KeyboardEvent, ri: number) {
  if (!props.rowMenu || e.target !== e.currentTarget) return;
  if (isMenuKey(e)) {
    e.preventDefault();
    const at = menuKeyAnchor(e);
    emit('row-context-menu', { row: slotRowAt(ri), index: ri, x: at.x, y: at.y });
    return;
  }
  rowArrowNav(e);
}

watch(dimension, () => {
  expandedCells.value = new Set();
  expandedRows.value = new Set();
  colFilters.value = {};
  filterPop.value = null;
  chain.reload();
});
watch(shownCols, (cols) => { chain.pruneTo(cols); }, { immediate: true });

const cellKey = (ri: number, ci: number) => ri + ':' + ci;
function isExpanded(ri: number, ci: number) { return expandedCells.value.has(cellKey(ri, ci)); }
function toggleExpand(ri: number, ci: number) {
  const k = cellKey(ri, ci);
  const n = new Set(expandedCells.value);
  if (n.has(k)) n.delete(k); else n.add(k);
  expandedCells.value = n;
}
function qRowKey(ri: number): string { return rowId(ri) ?? ('r' + ri); }
function qRowObj(ri: number): Record<string, any> {
  const row = renderRows.value[ri] ?? [];
  const o: Record<string, any> = {};
  shownCols.value.forEach((c, i) => { o[c] = row[i] ?? null; });
  return o;
}
const MAX_CELL = 160;
const cellGuard = createPressGuard();
function onCellMouseDown(e: MouseEvent, ri: number, ci: number) {
  if (compactMode.value && !miniDbxOn.value) return;
  cellGuard.down(e);
  onRegionStart(e, ri, ci);
}
function onCellClick(e: MouseEvent | KeyboardEvent, cell: any, ri: number, ci: number) {
  if (e instanceof MouseEvent && (cellGuard.moved(e) || regionSuppressClick)) return;
  activeCell.value = { ri, ci };
  focusIdx.value = ri;
  if (cell === null || cell === undefined) return;
  if ((e.ctrlKey || e.metaKey) && typeof cell === 'number') {
    e.preventDefault();
    toggleAggCell(ri, ci);
    return;
  }
  if (cellText(cell).length > MAX_CELL || isExpanded(ri, ci)) toggleExpand(ri, ci);
}

const inspectedEntry = computed(() => {
  const pos = activeCell.value ?? (focusIdx.value >= 0 && shownCols.value.length ? { ri: focusIdx.value, ci: 0 } : null);
  if (!pos) return null;
  const row = renderRows.value[pos.ri];
  const col = shownCols.value[pos.ci];
  if (!row || !col) return null;
  const raw = row[pos.ci];
  return {
    ri: pos.ri,
    ci: pos.ci,
    col,
    raw,
    info: inspectGridCell(raw, effType(col)),
  };
});
const inspectedJsonHtml = computed(() =>
  inspectedEntry.value?.info.isJson ? highlightJson(inspectedEntry.value.info.formatted) : '',
);
const activeCellSummary = computed(() => {
  const pos = activeCell.value;
  if (!pos) return null;
  const row = renderRows.value[pos.ri];
  const col = shownCols.value[pos.ci];
  if (!row || !col) return null;
  const raw = row[pos.ci];
  const full = raw === null || raw === undefined ? '∅' : (typeof raw === 'object' ? JSON.stringify(raw) : String(raw));
  const preview = full.length > 48 ? full.slice(0, 48) + '…' : full;
  return { ri: pos.ri, ci: pos.ci, col, full, preview };
});
async function copyActiveCellValue() {
  const entry = inspectedEntry.value;
  if (!entry) return;
  const v = entry.raw;
  const txt = v === null || v === undefined ? '' : typeof v === 'object' ? JSON.stringify(v, null, 2) : String(v);
  const ok = await copyText(txt);
  store.notify(ok ? 'success' : 'error', ok ? `已复制「${colLabel(entry.col)}」格值` : '复制失败');
}
function filterByInspectedCell() {
  const entry = inspectedEntry.value;
  if (!entry || entry.raw === null || entry.raw === undefined) return;
  emit('filter-hit', { field: entry.col, value: entry.raw, op: props.fieldTypes?.[entry.col] === 'text' ? 'match' : 'term' });
}
function openRowDiffModal() {
  const indices = [...selSet.value].sort((a, b) => a - b);
  if (indices.length !== 2) return;
  const rowToObj = (rawIdx: number): { obj: Record<string, unknown>; label: string } => {
    const row = rawRows.value[rawIdx];
    const obj: Record<string, unknown> = {};
    if (docMode.value) {
      const h = hitsList.value?.[rawIdx];
      if (h?._id) obj._id = h._id;
      for (const c of shownCols.value) obj[c] = h ? docVal(h, c) : row?.[columns.value.indexOf(c)];
      return { obj, label: h?._id ? `行 #${rawIdx + 1} (${h._id})` : `行 #${rawIdx + 1}` };
    }
    for (const c of shownCols.value) {
      const ci = columns.value.indexOf(c);
      obj[c] = ci >= 0 ? row?.[ci] : undefined;
    }
    const hint = shownCols.value[0] ? String(obj[shownCols.value[0]] ?? '').slice(0, 24) : '';
    return { obj, label: hint ? `行 #${rawIdx + 1} (${hint})` : `行 #${rawIdx + 1}` };
  };
  const a = rowToObj(indices[0]!);
  const b = rowToObj(indices[1]!);
  rowDiffPair.value = { a: a.obj, b: b.obj, labels: [a.label, b.label] };
  rowDiffOnlyDiff.value = false;
  rowDiffOpen.value = true;
}
const rowDiffLabels = computed<[string, string]>(() => rowDiffPair.value?.labels ?? ['行 A', '行 B']);
const rowDiffData = computed(() =>
  rowDiffPair.value ? diffGridRows(rowDiffPair.value.a, rowDiffPair.value.b, shownCols.value) : null,
);
const rowDiffShownItems = computed(() => {
  const items = rowDiffData.value?.items ?? [];
  return rowDiffOnlyDiff.value ? items.filter(it => it.status !== 'same') : items;
});
async function copyRowDiffMd() {
  if (!rowDiffData.value) return;
  const md = formatRowDiffMarkdown(rowDiffLabels.value[0], rowDiffLabels.value[1], rowDiffShownItems.value);
  const ok = await copyText(md);
  store.notify(ok ? 'success' : 'error', ok ? `已复制双行差异对比（${rowDiffShownItems.value.length} 字段，Markdown）` : '复制失败');
}
async function copySelectedDocsBulk() {
  if (!docMode.value || !selSet.value.size) return;
  const docs = [...selSet.value]
    .sort((a, b) => a - b)
    .map(ri => hitsList.value?.[ri])
    .filter((h): h is any => !!h);
  const txt = formatDocsBulkNdjson(props.index || '', docs);
  if (!txt) return;
  const ok = await copyText(txt);
  store.notify(ok ? 'success' : 'error', ok ? `已复制 ${docs.length} 条文档为 Bulk NDJSON` : '复制失败');
}
async function copyColumnSqlIn(col: string, onlySelected = false) {
  const ci = columns.value.indexOf(col);
  if (ci < 0) return;
  const rows = onlySelected && selSet.value.size
    ? [...selSet.value].sort((a, b) => a - b).map(ri => rawRows.value[ri]).filter(Boolean)
    : filteredRows.value;
  const vals = rows.map(r => r?.[ci]);
  const sqlIn = formatSqlInList(vals);
  if (!sqlIn) { store.notify('warning', `「${col}」无可复制的非空值`); return; }
  const ok = await copyText(sqlIn);
  store.notify(ok ? 'success' : 'error', ok ? `已复制 ${col} 为 SQL IN 列表` : '复制失败');
}

/* ═══ 语义着色、单元格元数据缓存与稳定行 Key ═══ */
const NUMERIC_TYPES_RE = /^(long|integer|short|byte|double|float|half_float|scaled_float|unsigned_long)$/;
const docNumericCols = computed(() => {
  const s = new Set<string>();
  if (!docMode.value) return s;
  const sample = sortedRows.value.slice(0, 50);
  const colsIdx = columns.value;
  for (const c of shownCols.value) {
    const t = props.fieldTypes?.[c];
    if (t && isNonSemanticType(t)) continue;
    const ci = colsIdx.indexOf(c);
    if (ci < 0) continue;
    let num = 0, total = 0;
    for (const row of sample) {
      const v = row[ci];
      if (v === null || v === undefined || v === '') continue;
      total++;
      if (typeof v === 'number') num++;
    }
    if (total > 0 && num / total >= 0.6) s.add(c);
  }
  return s;
});
function isNumericCol(col: string): boolean {
  const def = colDefOf(col);
  if (def?.align === 'right') return true;
  const t = effType(col);
  if (t && isNonSemanticType(t)) return false;
  if (t) return NUMERIC_TYPES_RE.test(t);
  return docMode.value && docNumericCols.value.has(col);
}
function isRangeCol(col: string): boolean {
  const t = effType(col);
  if (t && isNonSemanticType(t)) return false;
  if (t) return isRangeType(t);
  return docMode.value && isRangeType(docSampledTypes.value[col]);
}
const semPref = usePref('es_tbl_sem', true) as Ref<boolean>;
const IP_NAME_RE = /(^|_)(ip|ipv4|ipv6)$/i;
function isIpCol(c: string): boolean {
  const t = effType(c);
  if (t) return isIpType(t);
  return IP_NAME_RE.test(c);
}
function isContainsCol(c: string): boolean {
  const t = effType(c);
  if (!t) return true;
  return !isNonSemanticType(t) && !isIpType(t);
}
function isDateCol(c: string): boolean {
  const t = effType(c);
  return !!t && RANGE_DATE_RE.test(t);
}
const P2 = (x: number) => String(x).padStart(2, '0');
function localDateTime(d: Date): string {
  return `${d.getFullYear()}-${P2(d.getMonth() + 1)}-${P2(d.getDate())} ${P2(d.getHours())}:${P2(d.getMinutes())}:${P2(d.getSeconds())}`;
}
function rangePlaceholder(col: string, side: 'min' | 'max'): string {
  return rangePlaceholderTxt(effType(col), side);
}
function qHlHtml(ri: number, ci: number): string {
  if (!(props.highlight || docMode.value) || !isHits.value) return '';
  const i = rawIdxOf(ri);
  const hit = i != null ? (hitsList.value ?? [])[i] : undefined;
  return hlSegment(hit?.highlight?.[shownCols.value[ci] ?? '']);
}
const semRawSet = computed(() => new Set(props.semRawCols ?? []));
const textColSet = computed(() => new Set(props.textCols ?? []));

function displayText(cell: any, ri: number, ci: number): string {
  if (compactMode.value) {
    if (cell === null || cell === undefined || cell === '') return '—';
    const def = colDefOf(shownCols.value[ci]);
    if (def?.mono) return String(cell);
    return typeof cell === 'object' ? JSON.stringify(cell) : String(cell);
  }
  const ep = epochMsText(cell);
  if (ep) return ep;
  if (isExpanded(ri, ci)) return fullText(cell);
  const col = shownCols.value[ci] ?? '';
  if (props.semOn && semPref.value && !isNonSemanticType(effType(col))) {
    const f = semFormat(cell, effType(col) ?? '', { noInfer: semRawSet.value.has(col) });
    if (f) return f.text;
  }
  if (semPref.value) {
    if (typeof cell === 'string' && isDateCol(col)) {
      const d = new Date(cell);
      if (!isNaN(d.getTime())) return localDateTime(d);
    }
    if (typeof cell === 'number' && isNumericCol(col)) return fmtNum(cell);
  }
  if (typeof cell === 'number' && Number.isInteger(cell) && Math.abs(cell) >= 1e4) return fmtNum(cell);
  return cellText(cell);
}
function semToneCls(cell: any, ci: number): Record<string, boolean> {
  if (compactMode.value) return {};
  const col = shownCols.value[ci] ?? '';
  if (!props.semOn || !semPref.value || cell === null || cell === undefined || isNonSemanticType(effType(col))) return {};
  const f = semFormat(cell, effType(col) ?? '', { noInfer: semRawSet.value.has(col) });
  return f?.tone ? { ['dg-sem-' + f.tone]: true } : {};
}

const cellSlotName = (col: string) => 'cell-' + col;
function hasCellSlot(col: string | undefined): boolean {
  return !!col && !!slots[cellSlotName(col)];
}
const lastColHasCellSlot = computed(() => hasCellSlot(shownCols.value[shownCols.value.length - 1]));

function rowCls(row: any, ri: number): string | undefined {
  const c = props.rowClass?.(docMode.value || isObjectRows.value ? slotRowAt(ri) : row, ri);
  return c || undefined;
}
function xCell(v: unknown, key: string, row: any): unknown {
  return props.exportCell ? props.exportCell(v, { key }, row) : v;
}

const cellMeta = computed(() => {
  const cols = shownCols.value;
  const numericCols = cols.map(c => isNumericCol(c));
  const ipCols = cols.map(c => !compactMode.value && semPref.value && isIpCol(c));
  return renderRows.value.map((row, ri) => {
    const hit = docMode.value ? docHitAt(ri) : undefined;
    return cols.map((col, ci) => {
      const cell = row[ci];
      const ch = hit ? pending.value.get(hit._id)?.get(col) : undefined;
      const shown = ch ? ch.newVal : cell;
      return {
        full: fullText(cell),
        text: displayText(shown, ri, ci),
        chip: compactMode.value ? null : objChip(shown),
        tone: semToneCls(shown, ci),
        expanded: isExpanded(ri, ci),
        numeric: !!numericCols[ci],
        ip: !!ipCols[ci],
        pended: !!ch,
      };
    });
  });
});

function tdClasses(ri: number, ci: number) {
  const col = shownCols.value[ci];
  const def = colDefOf(col);
  const meta = cellMeta.value[ri]?.[ci];
  return [
    {
      expanded: meta?.expanded,
      pended: docMode.value && meta?.pended,
      'dg-col-frozen': col ? isFrozenCol(col) : false,
      'dg-cell-text': col ? textColSet.value.has(col) || (compactMode.value && !def?.mono && def?.align !== 'right') : false,
      'dg-cell-mono': !compactMode.value || !!def?.mono || def?.align === 'right',
      'dg-cell-ctr': def?.align === 'center',
      'dg-cell-clamp': !!def?.clamp,
      'dg-cell-active': (!compactMode.value || miniDbxOn.value) && activeCell.value?.ri === ri && activeCell.value?.ci === ci,
      'dg-hit': isSearchHit(ri, ci),
      'dg-hit-cur': isSearchCur(ri, ci),
      'num-col': !!meta?.numeric,
      'ip-col': !!meta?.ip,
      'dg-agg-sel': isAggCell(ri, ci),
      'dg-region': isRegionCell(ri, ci),
      'dg-region-anchor': !!touchAnchor.value && touchAnchor.value.ri === ri && touchAnchor.value.ci === ci,
      ...(meta?.tone || {}),
    },
  ];
}
function cellTip(cell: any, ri: number, ci: number): string {
  if (compactMode.value) return '';
  if (cell === null || cell === undefined) return '';
  return cellMeta.value[ri]?.[ci]?.full || '';
}

const rowKeys = computed<string[]>(() => {
  const rs = renderRows.value;
  if (props.rowKey) {
    const seen = new Set<string>();
    const keys: string[] = new Array(rs.length);
    for (let i = 0; i < rs.length; i++) {
      const rawIdx = rawIdxOf(i);
      const k = rawIdx != null ? stableKeyOfRawIdx(rawIdx) : null;
      if (k == null || seen.has(k)) return rs.map((_, j) => String(j));
      seen.add(k);
      keys[i] = k;
    }
    return keys;
  }
  if (docMode.value) {
    const seen = new Set<string>();
    const keys: string[] = new Array(rs.length);
    for (let i = 0; i < rs.length; i++) {
      const k = rowId(i);
      if (k == null || seen.has(k)) return rs.map((_, j) => String(j));
      seen.add(k);
      keys[i] = k;
    }
    return keys;
  }
  const seen = new Set<string>();
  const keys: string[] = new Array(rs.length);
  for (let i = 0; i < rs.length; i++) {
    const v = rs[i]?.[0];
    if (v === null || v === undefined) return rs.map((_, j) => String(j));
    const k = typeof v === 'object' ? JSON.stringify(v) : String(v);
    if (seen.has(k)) return rs.map((_, j) => String(j));
    seen.add(k);
    keys[i] = k;
  }
  return keys;
});

/* ═══ 表头悬浮提示 ═══ */
function thTitle(c: string): string {
  const loaded = hitsList.value?.length ?? 0;
  const partial = sortOn.value && !props.useAsCondition && !props.remoteSort && Number(props.total ?? 0) > loaded;
  const scopeNote = partial ? '（仅排序已加载的 ' + loaded + ' 行，全部结果请改查询侧排序）' : '';
  const base = sortOn.value
    ? props.useAsCondition
      ? '点击本地排序：升序 → 降序 → 取消（不改 SQL）；Shift+点击：追加/翻转次键；右键：列管理 / 按此列升序或降序并重查（改 SQL）；拖列名可重排'
      : props.remoteSort
        ? '点击排序：升序 → 降序 → 取消（按服务端排序重查，跨页一致）；右键：列管理 / 按此列升序或降序并重查；拖列名可重排'
        : '点击排序：升序 → 降序 → 取消（回原始序）；Shift+点击：追加/翻转次键；拖列名可重排；右键：列管理' + scopeNote
    : '右键：列管理；拖列名可重排';
  const tip = props.colTips?.[c];
  const type = effType(c);
  const head = type ? type + ' · ' + colLabel(c) : colLabel(c);
  return [tip, head, base].filter(Boolean).join('\n');
}

/* ═══ 列统计与聚合 Footer ═══ */
const colDetail = ref<string | null>(null);
const colDetailOpen = computed({
  get: () => !!colDetail.value,
  set: (v: boolean) => { if (!v) colDetail.value = null; },
});
const aggBaseRows = computed<any[]>(() =>
  selSet.value.size
    ? filteredRows.value.filter(r => { const i = rawIdxMap.value.get(r); return i != null && selSet.value.has(i); })
    : filteredRows.value,
);
const colStats = useColStats({
  rows: () => aggBaseRows.value,
  getVal: (row, c) => qColVal(row, c),
  labelOf: (v) => (v === null || v === undefined ? '∅' : fullText(v)),
  fieldType: (c) => effType(c) ?? '',
  isNumeric: (c) => {
    const t = props.fieldTypes?.[c];
    if (t && isNonSemanticType(t)) return false;
    if (t) return NUMERIC_TYPES_RE.test(t);
    let num = 0, total = 0;
    for (const row of filteredRows.value.slice(0, 50)) {
      const v = qColVal(row, c);
      if (v === null || v === undefined || v === '') continue;
      total++;
      if (typeof v === 'number') num++;
    }
    return total > 0 && num / total >= 0.6;
  },
});
const colDetailStats = computed(() => (colDetail.value ? colStats.statsOf(colDetail.value) : null));

function numericOfCount(c: string) {
  const t = effType(c);
  if (t && isNonSemanticType(t)) return null;
  const s = colStats.statsOf(c);
  return s.numeric ? { ...s.numeric, count: s.count } : null;
}
const { aggOn, toggleAggRow, aggFoot, aggSpark, aggDist } = useAggRow(
  dimension,
  () => shownCols.value,
  (c) => { const n = numericOfCount(c); return n ? { ...n, median: colStats.statsOf(c).median ?? undefined } : null; },
  (c) => { const t = effType(c); if (t && isNonSemanticType(t)) return null; return colStats.seriesOf(c); },
  (c) => colStats.statsOf(c).dist,
);
const aggEmptyPct = computed<Record<string, number>>(() => {
  const out: Record<string, number> = {};
  if (!aggOn.value) return out;
  for (const c of shownCols.value) {
    if (!aggFoot.value?.[c]) continue;
    out[c] = colStats.emptyPctOf(c);
  }
  return out;
});
const aggSelHint = computed<string | null>(() => {
  if (!selSet.value.size) return null;
  const k = aggBaseRows.value.length;
  return k === selSet.value.size ? `选中 ${k} 行` : `选中 ${k}/${selSet.value.size} 行`;
});

/* ═══ 单元格详情 & 响应式行详情抽屉 ═══ */
const cellDetail = ref<{ ri: number; ci: number } | null>(null);
const detailOpen = computed({
  get: () => !!cellDetail.value,
  set: (v: boolean) => { if (!v) cellDetail.value = null; },
});
const detailData = computed(() => {
  const d = cellDetail.value;
  if (!d) return null;
  const raw = renderRows.value[d.ri]?.[d.ci];
  const col = shownCols.value[d.ci];
  return raw != null && typeof raw === 'object' ? raw : { [col ?? 'value']: raw };
});
const detailMeta = computed(() => {
  const d = cellDetail.value;
  if (!d) return '';
  const raw = renderRows.value[d.ri]?.[d.ci];
  const col = shownCols.value[d.ci] ?? '';
  const kind = raw == null ? 'null'
    : Array.isArray(raw) ? `数组（${raw.length} 项）`
    : typeof raw === 'object' ? `对象（${Object.keys(raw).length} 键）`
    : typeof raw === 'string' ? `字符串（${raw.length} 字符）`
    : typeof raw;
  const t = effType(col);
  if (docMode.value) {
    const id = docRowId(d.ri);
    return `${col} · _id ${id ?? ''}${t ? ' · ' + t : ''} · ${kind}`;
  }
  return `${colLabel(col)}（第 ${pagedOffset.value + d.ri + 1} 行）${t ? ' · ' + t : ''} · ${kind}`;
});

const rdwRow = ref<{ ri: number; raw?: boolean } | null>(null);
const rdwInspectorRef = ref<{ copyAllJson: () => Promise<void>; copyAllMd: () => Promise<void>; copyAllTsv: () => Promise<void> } | null>(null);
const rdwOpen = computed({
  get: () => !!rdwRow.value,
  set: (v: boolean) => { if (!v) rdwRow.value = null; },
});
const rdwCols = computed<string[]>(() => (rdwRow.value?.raw ? columns.value : shownCols.value));
const rdwCells = computed<any[] | undefined>(() => {
  const r = rdwRow.value;
  if (!r) return undefined;
  return r.raw ? rawRows.value[r.ri] : renderRows.value[r.ri];
});
const rdwTotal = computed(() => (rdwRow.value?.raw ? rawRows.value.length : renderRows.value.length));
const rdwRecord = computed<Record<string, unknown>>(() => {
  const out: Record<string, unknown> = {};
  const cells = rdwCells.value;
  rdwCols.value.forEach((c, ci) => {
    if (isActionOnlyCol(c)) return;
    out[c] = cells?.[ci] ?? null;
  });
  return out;
});
const rdwInspectorCols = computed<RowInspectorCol[]>(() =>
  rdwCols.value
    .filter(c => !isActionOnlyCol(c))
    .map(c => ({ key: c, label: colLabel(c), type: effType(c) })),
);
const rdwTitle = computed(() => {
  const r = rdwRow.value;
  if (!r) return '行详情';
  const lbl = pickRowLabel(rdwRecord.value, r.ri);
  return lbl.startsWith('第 ') ? '行详情' : '行详情 · ' + lbl;
});
const rdwMetaText = computed(() => {
  const r = rdwRow.value;
  if (!r) return '';
  const rowNo = (r.raw ? r.ri : pagedOffset.value + r.ri) + 1;
  return `第 ${rowNo} 行 · ${rdwInspectorCols.value.length} 列`;
});
const rdwCanPrev = computed(() => !!rdwRow.value && rdwRow.value.ri > 0);
const rdwCanNext = computed(() => !!rdwRow.value && rdwRow.value.ri < rdwTotal.value - 1);
function stepRdw(delta: number) {
  const r = rdwRow.value;
  if (!r) return;
  const next = Math.max(0, Math.min(rdwTotal.value - 1, r.ri + delta));
  if (next === r.ri) return;
  rdwRow.value = { ...r, ri: next };
  if (altDocsDerived.value && r.raw) altDocIdx.value = next;
}
function onRdwFilterField(p: { field: string; value: unknown }) {
  if (docMode.value) {
    emit('filter-hit', { field: p.field, value: p.value, op: props.fieldTypes?.[p.field] === 'text' ? 'match' : 'term' });
  } else if (props.useAsCondition) {
    emit('use-as-condition', { field: p.field, value: p.value, type: props.fieldTypes?.[p.field] });
  }
  rdwRow.value = null;
}
/* 响应式抽屉宽（修复窗口缩放后过宽问题） */
const calcRdwW = () => Math.min(560, Math.round(window.innerWidth * 0.94));
const rdwW = ref(calcRdwW());
function onWinResize() { rdwW.value = calcRdwW(); }
window.addEventListener('resize', onWinResize);
onBeforeUnmount(() => window.removeEventListener('resize', onWinResize));

async function copyDrawerRowJson() {
  const r = rdwRow.value; if (!r) return;
  const obj: Record<string, any> = {};
  rdwCols.value.forEach((c, ci) => { obj[c] = rdwCells.value?.[ci] ?? null; });
  const ok = await copyText(JSON.stringify(obj, null, 2));
  store.notify(ok ? 'success' : 'error', ok ? '已复制行 JSON' : '复制失败');
}

/* ═══ 右键上下文菜单（工具行 / 列头 / 单元格） ═══ */
const barMenuItems = computed<CcmItem[]>(() => {
  if (!barMenu.value) return [];
  return [
    { key: 'bar-export', label: '导出…（CSV/XLSX/JSON/PNG/MD）', icon: FileDown, run: () => { if (rawRows.value.length) expMenuOpen.value = true; } },
    { key: 'bar-rowh', label: `行高：${rowHLabel.value}（点击切换）`, icon: MoveHorizontal, run: () => cycleRowH() },
    {
      key: 'bar-more', label: '更多…', icon: ChevronDown, sep: true, children: <CcmItem[]>[
        { key: 'bar-reset-w', label: '重置全部列宽', icon: MoveHorizontal, run: () => resetColWidths() },
        { key: 'bar-fit-all', label: '全部列适应内容', icon: MoveHorizontal, run: () => fitAll() },
        { key: 'bar-agg', label: aggOn.value ? '✓ 聚合行' : '聚合行', icon: Table, run: () => toggleAggRow() },
        { key: 'bar-transpose', label: transposeOn.value ? '✓ 转置视图' : '转置视图', icon: RotateCcw, run: () => toggleTranspose() },
        { key: 'bar-sem', label: semPref.value ? '✓ 语义格式化' : '语义格式化', icon: Braces, run: () => { semPref.value = !semPref.value; } },
        ...(dbxInlineOn.value ? [
          { key: 'bar-inline-filter', label: inlineFilterOn.value ? '✓ 列筛行' : '列筛行', icon: Filter, run: () => toggleInlineFilter(!inlineFilterOn.value) },
          { key: 'bar-inspector', label: inspectorOn.value ? '✓ 值检视器' : '值检视器', icon: Eye, run: () => { inspectorOn.value = !inspectorOn.value; } },
        ] : []),
      ],
    },
    ...(props.barMenuExtra || []),
  ];
});

const colMenuItems = computed<CcmItem[]>(() => {
  const m = colMenu.value; if (!m) return [];
  const ci = shownCols.value.indexOf(m.col);
  const sortChildren: CcmItem[] = [
    ...(sortOn.value && ci >= 0 ? [
      { key: 'sort-asc', label: '升序排序', icon: ArrowUp, run: () => directSort(m.col, ci, 1) },
      { key: 'sort-desc', label: '降序排序', icon: ArrowDown, run: () => directSort(m.col, ci, -1) },
    ] : []),
    ...(props.useAsCondition && props.condSort && ci >= 0 ? [
      { key: 'sql-sort-asc', label: `按此列升序并重查（改 ${props.condTarget}）`, icon: ArrowUp, sep: true, run: () => emit('sort-by', { field: m.col, dir: 'asc' }) },
      { key: 'sql-sort-desc', label: `按此列降序并重查（改 ${props.condTarget}）`, icon: ArrowDown, run: () => emit('sort-by', { field: m.col, dir: 'desc' }) },
    ] : []),
    { key: 'filter-col', label: '筛选此列', icon: Filter, sep: true, run: () => { filterPop.value = { col: m.col, x: m.x, y: m.y }; } },
  ];
  const copyChildren: CcmItem[] = [
    { key: 'copy-col-name', label: '复制列名', icon: Copy, run: async () => {
      const ok = await copyText(m.col);
      store.notify(ok ? 'success' : 'error', ok ? '已复制列名' : '复制失败');
    } },
    { key: 'copy-head-tsv', label: '复制表头（TSV）', icon: ClipboardList, run: async () => {
      const ok = await copyText(matrixText({ rows: [], cols: shownCols.value, getVal: () => null }, 'tsv'));
      store.notify(ok ? 'success' : 'error', ok ? `已复制表头 ${shownCols.value.length} 列（TSV）` : '复制失败');
    } },
    { key: 'copy-col-vals', label: '复制整列值', icon: Copy, run: async () => {
      const rows = filteredRows.value;
      const ok = await copyText(matrixText({ rows, cols: [m.col], getVal: (row, c) => xCell(qColVal(row, c), c, row) }, 'tsv'));
      store.notify(ok ? 'success' : 'error', ok ? `已复制 ${m.col} 整列 ${rows.length} 行` : '复制失败');
    } },
    { key: 'copy-col-sql-in', label: '复制整列为 SQL IN (...)', icon: ClipboardList, run: () => copyColumnSqlIn(m.col, false) },
    { key: 'copy-table-json', label: '复制整表 JSON', icon: Braces, run: () => copyTableJson() },
  ];
  const viewChildren: CcmItem[] = [
    { key: 'hide-col', label: '隐藏此列', icon: EyeOff, run: () => {
      if (visibleCols.value.length <= 1) { store.notify('error', '至少保留一列'); return; }
      visibleCols.value = visibleCols.value.filter(c => c !== m.col);
      clearFilter(m.col);
      if (filterPop.value?.col === m.col) filterPop.value = null;
    } },
    { key: 'pin-col', label: '此列置首', icon: Pin, run: () => {
      visibleCols.value = [m.col, ...visibleCols.value.filter(c => c !== m.col)];
    } },
    ...(barOn.value && isFrozenCol(m.col)
      ? [{ key: 'unfreeze-col', label: freezeN.value > 1 ? `取消冻结（前 ${freezeN.value} 列）` : '取消冻结', icon: Pin, run: () => setFreezeN(0) }]
      : barOn.value
        ? [{ key: 'freeze-col', label: '冻结到此列', icon: Pin, run: () => {
            const idx = shownCols.value.indexOf(m.col);
            setFreezeN(idx + 1);
            store.notify('success', `已冻结前 ${idx + 1} 列（横向滚动时保持可见）`);
          } }]
        : []),
    { key: 'fit-col', label: '此列适应内容', icon: MoveHorizontal, run: () => fitCol(m.col) },
    { key: 'fit-all', label: '全列适应内容', icon: MoveHorizontal, run: () => fitAll() },
    ...(dimension.value ? [{ key: 'reset-order', label: '重置列序', icon: RotateCcw, sep: true, run: () => {
      const cur = new Set(shownCols.value);
      visibleCols.value = columns.value.filter(c => cur.has(c));
    } }] : []),
  ];
  return [
    { key: 'col-detail', label: '列详情', icon: Search, run: () => { colDetail.value = m.col; } },
    ...(sortChildren.length ? [{ key: 'sort-group', label: '排序与筛选…', icon: Filter, sep: true, children: sortChildren }] : []),
    { key: 'copy-group', label: '复制…', icon: Copy, children: copyChildren },
    { key: 'view-group', label: '列与视图…', icon: MoveHorizontal, sep: true, children: viewChildren },
  ];
});

function rowId(ri: number): string | null {
  if (!isHits.value) return null;
  if (docMode.value) {
    const raw = rawIdxOf(ri);
    const id = raw != null ? hitsList.value?.[raw]?._id : undefined;
    return typeof id === 'string' && id ? id : null;
  }
  const idx = shownCols.value.indexOf('_id');
  const v = idx >= 0 ? renderRows.value[ri]?.[idx] : null;
  return typeof v === 'string' && v ? v : null;
}
function openInBrowser(ri: number) {
  const q: Record<string, string> = { doc: rowId(ri)! };
  const idxCi = shownCols.value.indexOf('_index');
  const idxV = idxCi >= 0 ? renderRows.value[ri]?.[idxCi] : null;
  if (typeof idxV === 'string' && idxV) q.idx = idxV;
  router.push({ path: '/browser', query: q });
}

const cellMenuItems = computed<CcmItem[]>(() => {
  const m = cellMenu.value; if (!m) return [];
  const col = shownCols.value[m.ci];
  const mv = renderRows.value[m.ri]?.[m.ci];
  const canFilterByVal = !isHits.value && sortOn.value && col != null && (mv === null || (mv !== undefined && typeof mv !== 'object'));

  const copyChildren: CcmItem[] = [
    { key: 'copy-val', label: '复制值', icon: Copy, run: async () => {
      const v = renderRows.value[m.ri]?.[m.ci];
      const ok = await copyText(v === null || v === undefined ? '' : typeof v === 'object' ? JSON.stringify(v) : String(v));
      store.notify(ok ? 'success' : 'error', ok ? '已复制' : '复制失败');
    } },
    { key: 'copy-col-name', label: '复制列名', icon: Copy, run: async () => {
      const ok = await copyText(col);
      store.notify(ok ? 'success' : 'error', ok ? '已复制列名' : '复制失败');
    } },
    ...(rowId(m.ri)
      ? [{ key: 'copy-id', label: '复制 _id', icon: Copy, run: async () => {
          const ok = await copyText(rowId(m.ri)!);
          store.notify(ok ? 'success' : 'error', ok ? '已复制 _id' : '复制失败');
        } }]
      : []),
    { key: 'copy-row', label: '复制行 JSON', icon: Braces, run: () => copyRowJson(m.ri) },
    { key: 'copy-table-tsv', label: '复制整表（当前页）为 TSV', icon: ClipboardList, run: async () => {
      const rows = sortedRows.value;
      const ok = await copyText(matrixText({ rows, cols: shownCols.value, getVal: (row, c) => xCell(qColVal(row, c), c, row) }, 'tsv'));
      store.notify(ok ? 'success' : 'error', ok ? `已复制 ${rows.length} 行（TSV）` : '复制失败');
    } },
    ...((!isHits.value || docMode.value) && col && /^[A-Za-z_][\w.]*$/.test(col)
      ? (() => {
          const v = renderRows.value[m.ri]?.[m.ci];
          const hasVal = v !== undefined && v !== null && v !== '';
          const q = hasVal ? buildDsl(col, [v], cpTypes.value[col]) : null;
          const ex = col === '_id' ? null : buildExistsDsl(col);
          const out: CcmItem[] = [];
          if (q) {
            const op = Object.keys(q)[0]!;
            out.push({
              key: 'dsl-copy', label: `复制为 ${op} 查询`, icon: Braces,
              run: async () => {
                const ok = await copyText(JSON.stringify(q, null, 2));
                store.notify(ok ? 'success' : 'error', ok ? `已复制 ${col} 的 ${op} 查询 DSL` : '复制失败');
              },
            });
          }
          if (ex) {
            out.push({
              key: 'dsl-exists', label: '复制为 exists 查询（字段存在）', icon: Braces,
              run: async () => {
                const ok = await copyText(JSON.stringify(ex, null, 2));
                store.notify(ok ? 'success' : 'error', ok ? `已复制 ${col} 的 exists 查询` : '复制失败');
              },
            });
          }
          return out;
        })()
      : []),
    ...(selOn.value && selSet.value.size
      ? [
          { key: 'copy-sel-tsv', label: `复制选中 ${selSet.value.size} 行为 TSV`, icon: ClipboardList, sep: true, run: () => copySelMatrix('tsv') },
          { key: 'copy-sel-md', label: `复制选中 ${selSet.value.size} 行为 Markdown`, icon: FileText, run: () => copySelMatrix('md') },
          { key: 'copy-sel-json', label: `复制选中 ${selSet.value.size} 行为 JSON`, icon: Braces, run: () => copySelMatrix('json') },
          ...(col ? [{ key: 'copy-sel-sql-in', label: `复制选中「${col}」为 SQL IN (...)`, icon: ClipboardList, run: () => copyColumnSqlIn(col, true) }] : []),
          ...(docMode.value ? [{ key: 'copy-sel-bulk', label: `复制选中 ${selSet.value.size} 条为 Bulk NDJSON`, icon: Braces, run: () => copySelectedDocsBulk() }] : []),
          ...(col && /^[A-Za-z_][\w.]*$/.test(col)
            ? [{ key: 'copy-sel-terms', label: `复制 ${selSet.value.size} 行为 ${col === '_id' ? 'ids' : 'terms'} 查询（${col}）`, icon: Braces, run: async () => {
                const ci = columns.value.indexOf(col!);
                const vals = [...selSet.value].map(ri => rawRows.value[ri]?.[ci]).filter(v => v !== null && v !== undefined && v !== '');
                const q = buildDsl(col!, vals, cpTypes.value[col!]);
                if (!q) {
                  const hasObj = vals.some(v => v !== null && typeof v === 'object');
                  store.notify('warning', hasObj ? `「${col}」是对象/数组列，无法按值生成查询；请改用其子字段` : '选中的行在该列无值，未生成查询');
                  return;
                }
                const ok = await copyText(JSON.stringify(q, null, 2));
                store.notify(ok ? 'success' : 'error', ok ? `已复制 ${vals.length} 个值的查询 DSL` : '复制失败');
              } }]
            : []),
        ]
      : []),
  ];

  const rowChildren: CcmItem[] = [
    { key: 'detail-cell', label: '查看完整值', icon: Search, run: () => { cellDetail.value = { ri: m.ri, ci: m.ci }; } },
    { key: 'expand-row', label: expandedRows.value.has(qRowKey(m.ri)) ? '收起此行' : '展开此行', icon: ChevronDown, run: () => { toggleRowExpand(qRowKey(m.ri)); } },
    ...(props.rowDrawer ? [{ key: 'row-drawer', label: '行详情', icon: Search, run: () => { rdwRow.value = { ri: m.ri }; } }] : []),
    ...(rowId(m.ri) ? [{ key: 'open-browser', label: '在数据浏览器打开此文档', icon: Search, run: () => openInBrowser(m.ri) }] : []),
  ];

  const queryChildren: CcmItem[] = [
    { key: 'sort', label: `按「${col}」排序`, icon: ArrowDown, run: () => onSort(m.ci) },
    ...(col != null ? [{ key: 'filter-col', label: '筛选此列', icon: Filter, run: () => { filterKw.value = ''; filterPop.value = { col, x: m.x, y: m.y }; } }] : []),
    ...(canFilterByVal ? [{
      key: 'filter-by-val', label: '仅筛选当前结果（不改查询）', icon: Filter,
      run: () => {
        const v = renderRows.value[m.ri]?.[m.ci];
        if (v === undefined) return;
        toggleFilterVal(col, v);
        filterPop.value = { col, x: m.x, y: m.y };
      },
    }] : []),
  ];

  const rewriteChildren: CcmItem[] = [
    ...(docMode.value && col && mv !== undefined && mv !== null
      ? [
          { key: 'filter-hit', label: '以此值过滤并重查', icon: Filter, run: () => emit('filter-hit', { field: col, value: mv, op: props.fieldTypes?.[col] === 'text' ? 'match' : 'term' }) },
          { key: 'filter-hit-not', label: '排除此值并重查', icon: Filter, run: () => emit('filter-hit', { field: col, value: mv, op: props.fieldTypes?.[col] === 'text' ? 'match' : 'term', not: true }) },
        ]
      : []),
    ...(props.useAsCondition && col && /^[A-Za-z_][\w.]*$/.test(col)
      ? [
          { key: 'use-as-cond', label: `加入查询条件并重查（改 ${props.condTarget}）`, icon: Filter, run: () => {
            const v = renderRows.value[m.ri]?.[m.ci];
            emit('use-as-condition', { field: col, value: v === undefined ? null : v, type: props.fieldTypes?.[col] });
          } },
          { key: 'use-as-cond-not', label: `排除此值并重查（改 ${props.condTarget}）`, icon: Filter, run: () => {
            const v = renderRows.value[m.ri]?.[m.ci];
            emit('use-as-condition', { field: col, value: v === undefined ? null : v, type: props.fieldTypes?.[col], not: true });
          } },
          ...(props.condSort
            ? [
                { key: 'sort-asc', label: `按此列升序并重查（改 ${props.condTarget}）`, icon: ArrowUp, run: () => emit('sort-by', { field: col, dir: 'asc' }) },
                { key: 'sort-desc', label: `按此列降序并重查（改 ${props.condTarget}）`, icon: ArrowDown, run: () => emit('sort-by', { field: col, dir: 'desc' }) },
              ]
            : []),
        ]
      : []),
  ];

  const exportChildren: CcmItem[] = [
    { key: 'export-csv', label: '导出当前视图（CSV）', icon: FileDown, run: () => exportCsv() },
    { key: 'export-xlsx', label: '导出当前视图（XLSX）', icon: Table, run: () => exportXlsx() },
    { key: 'export-json', label: '导出当前视图（JSON）', icon: Braces, run: () => exportJson() },
    { key: 'export-md', label: '导出当前视图（Markdown）', icon: FileText, run: () => exportMd() },
    ...(exportNdjsonOn.value ? [{ key: 'export-ndjson', label: '导出当前视图（NDJSON）', icon: ClipboardList, run: () => exportNdjsonFile() }] : []),
  ];

  const colOpsChildren: CcmItem[] = barOn.value ? [
    { key: 'hide-col', label: '隐藏此列', icon: EyeOff, run: () => {
      if (visibleCols.value.length <= 1) { store.notify('error', '至少保留一列'); return; }
      visibleCols.value = visibleCols.value.filter(c => c !== col);
    } },
    { key: 'pin-col', label: '此列置首', icon: Pin, run: () => { visibleCols.value = [col, ...visibleCols.value.filter(c => c !== col)]; } },
    { key: 'fit-col', label: '此列适应内容', icon: MoveHorizontal, run: () => fitCol(col) },
    { key: 'fit-all', label: '全列适应内容', icon: MoveHorizontal, run: () => fitAll() },
  ] : [];

  const hostRowGroup = props.rowActionGroup?.(slotRowAt(m.ri), m.ri) ?? null;

  return [
    { key: 'copy-val', label: '复制值', icon: Copy, run: copyChildren[0].run },
    { key: 'detail-cell', label: '查看完整值', icon: Search, run: rowChildren[0].run },
    { key: 'copy-group', label: '复制…', icon: ClipboardList, sep: true, children: copyChildren.filter(c => c.key !== 'copy-val') },
    ...(rowChildren.length > 1 ? [{ key: 'row-group', label: '行操作…', icon: ChevronDown, children: rowChildren.filter(c => c.key !== 'detail-cell') }] : []),
    { key: 'query-group', label: '筛选与排序…', icon: Filter, sep: true, children: queryChildren },
    ...(rewriteChildren.length ? [{ key: 'rewrite-group', label: '改写查询…', icon: RefreshCw, children: rewriteChildren }] : []),
    { key: 'export-group', label: '导出…', icon: FileDown, sep: true, children: exportChildren },
    ...(colOpsChildren.length ? [{ key: 'col-group', label: '列操作…', icon: MoveHorizontal, children: colOpsChildren }] : []),
    ...(hostRowGroup ? [{ ...hostRowGroup, sep: true }] : []),
  ];
});

/* ═══ 键盘导航 & 网格内查找 ═══ */
const { focusIdx, tblFocus, onRowNavKey } = useRowNav(computed(() => renderRows.value.length), {
  onCopy: (i) => copyRowJson(i),
  onEnter: (i) => { const h = docHitAt(i); if (h) emit('open-doc', h); },
});

function onGridKeydown(e: KeyboardEvent) {
  if (compactMode.value && !miniDbxOn.value) return;
  const t = e.target as HTMLElement | null;
  const inInput = !!t && (t.tagName === 'INPUT' || t.tagName === 'TEXTAREA' || t.tagName === 'SELECT' || t.isContentEditable);
  if (docMode.value) {
    if ((e.ctrlKey || e.metaKey) && !e.shiftKey && !e.altKey && e.key.toLowerCase() === 'z' && !inInput) {
      if (pending.value.size) { e.preventDefault(); undoLastPending(); return; }
    }
    if ((e.ctrlKey || e.metaKey) && !e.shiftKey && !e.altKey && (e.key.toLowerCase() === 's' || e.key === 'Enter') && !inInput) {
      e.preventDefault();
      if (pending.value.size) void commitPending();
      return;
    }
    if (!inInput && e.key === 'F2' && !editing.value && focusIdx.value >= 0) {
      const h = docHitAt(focusIdx.value); const col = shownCols.value[activeCell.value?.ci ?? 0] ?? shownCols.value[0];
      if (h && col) { e.preventDefault(); void startEdit(h, col); return; }
    }
    if (!inInput && (e.key === 'Delete' || e.key === 'Backspace')) { e.preventDefault(); onDeleteKey(); return; }
  }
  /* DBX 二维单元格导航（←/→ 跨列移格、Ctrl+Shift+C 复制当前格值、I 值检视器、/ 列筛行） */
  if (!inInput && !editing.value && (e.ctrlKey || e.metaKey) && e.shiftKey && e.key.toLowerCase() === 'c' && activeCell.value) {
    e.preventDefault();
    void copyActiveCellValue();
    return;
  }
  if (!inInput && !editing.value && !e.ctrlKey && !e.metaKey && !e.altKey && (e.key === 'ArrowLeft' || e.key === 'ArrowRight') && shownCols.value.length && renderRows.value.length) {
    e.preventDefault();
    const curRi = Math.max(0, Math.min(renderRows.value.length - 1, activeCell.value?.ri ?? (focusIdx.value >= 0 ? focusIdx.value : 0)));
    const curCi = activeCell.value?.ci ?? 0;
    const nextCi = e.key === 'ArrowRight' ? Math.min(shownCols.value.length - 1, curCi + 1) : Math.max(0, curCi - 1);
    activeCell.value = { ri: curRi, ci: nextCi };
    focusIdx.value = curRi;
    const td = rootEl.value?.querySelector(`tbody td[data-ri="${curRi}"][data-col="${CSS.escape(shownCols.value[nextCi]!)}"]`) as HTMLElement | null;
    if (td && typeof td.scrollIntoView === 'function') td.scrollIntoView({ block: 'nearest', inline: 'nearest' });
    return;
  }
  if (!inInput && !editing.value && !e.ctrlKey && !e.metaKey && !e.altKey && (e.key === 'i' || e.key === 'I') && !hasRowsSlot.value) {
    e.preventDefault();
    inspectorOn.value = !inspectorOn.value;
    return;
  }
  if (!inInput && !editing.value && !e.ctrlKey && !e.metaKey && !e.altKey && e.key === '/' && dbxInlineOn.value) {
    e.preventDefault();
    toggleInlineFilter(!inlineFilterOn.value);
    return;
  }
  if ((e.key === 'ContextMenu' || (e.key === 'F10' && e.shiftKey)) && focusIdx.value >= 0) {
    e.preventDefault();
    const trs = [...(rootEl.value?.querySelectorAll('tbody tr') ?? [])].filter(el => !el.classList.contains('dg-expand')) as HTMLElement[];
    const tr = trs[focusIdx.value];
    const td = tr?.querySelector('td[data-col]') as HTMLElement | null;
    const r = (td ?? tr)?.getBoundingClientRect();
    openCellMenuAt(r ? r.left + 8 : 0, r ? r.top + 8 : 0, focusIdx.value, 0);
    return;
  }
  if ((e.key === 'e' || e.key === 'E') && !e.ctrlKey && !e.metaKey && !e.altKey && focusIdx.value >= 0 && !inInput) {
    e.preventDefault();
    toggleRowExpand(qRowKey(focusIdx.value));
    return;
  }
  if ((isServerPaged.value || isClientPaged.value) && !inInput) {
    const jump = e.ctrlKey && !e.shiftKey && !e.altKey && (e.key === 'Home' || e.key === 'End')
      ? (e.key === 'Home' ? 1 : activeTotalPages.value)
      : e.key === 'PageUp' ? Math.max(1, activePage.value - 1)
      : e.key === 'PageDown' ? Math.min(activeTotalPages.value, activePage.value + 1)
      : null;
    if (jump !== null) {
      e.preventDefault();
      if (jump !== activePage.value) onPageChange(jump);
      return;
    }
  }
  onRowNavKey(e);
}

function copyRowJson(ri: number) {
  const row = renderRows.value[ri]; if (!row) return;
  const obj: Record<string, any> = {};
  if (docMode.value) {
    const h = docHitAt(ri); if (!h) return;
    obj._id = h._id ?? null;
    shownCols.value.forEach(c => { obj[c] = docVal(h, c) ?? null; });
  } else {
    shownCols.value.forEach((c, ci) => { obj[c] = row[ci] ?? null; });
  }
  void copyText(JSON.stringify(obj, null, 2)).then(ok => store.notify(ok ? 'success' : 'error', ok ? '已复制行 JSON' : '复制失败'));
}
async function copyTableJson() {
  const rows = sortedRows.value;
  const ok = await copyText(matrixText({ rows, cols: shownCols.value, getVal: (row, c) => qColVal(row, c) }, 'json'));
  store.notify(ok ? 'success' : 'error', ok ? `已复制 ${rows.length} 行（JSON）` : '复制失败');
}
function gotoIndex(v: any) {
  if (typeof v !== 'string' || !v) return;
  router?.push({ path: '/indices', query: { idx: v } });
}

const {
  kw: searchKw, open: searchOpen, deferred: searchDeferred,
  matches: searchMatches, matchSet: searchMatchSet,
  current: searchCur, next: searchNext, prev: searchPrev,
} = useGridSearch({
  rows: () => renderRows.value.length,
  cols: () => shownCols.value.length,
  getText: (ri, ci) => {
    const row = renderRows.value[ri];
    return row ? displayText(row[ci], ri, ci) : '';
  },
  colType: (ci) => effType(shownCols.value[ci] ?? ''),
});
function isSearchHit(ri: number, ci: number) { return isSearchHitKey(searchMatchSet.value, ri, ci); }
function isSearchCur(ri: number, ci: number) { return isSearchCurMatch(searchMatches.value, searchCur.value, ri, ci); }

let prevHitCurEl: HTMLElement | null = null;
watch(searchCur, async () => {
  await nextTick();
  prevHitCurEl?.classList.remove('hit-cur');
  prevHitCurEl = null;
  const m = searchMatches.value[searchCur.value - 1];
  if (!m) return;
  const el = [...(rootEl.value?.querySelectorAll(`tbody td[data-ri="${m.ri}"]`) ?? [])]
    .find(td => (td as HTMLElement).dataset.col === shownCols.value[m.ci]) as HTMLElement | undefined;
  if (!el) return;
  el.classList.add('hit-cur');
  prevHitCurEl = el;
  if (typeof el.scrollIntoView === 'function') el.scrollIntoView({ block: 'nearest', inline: 'nearest' });
});
async function openSearch() {
  if (props.searchable) {
    qsearchRef.value?.focus();
    return;
  }
  searchOpen.value = true;
  await nextTick();
  (rootEl.value?.querySelector('.hn-inp') as HTMLInputElement | null)?.focus();
}
function closeSearch() {
  searchKw.value = '';
  searchOpen.value = false;
  searchDeferred.value = '';
  prevHitCurEl?.classList.remove('hit-cur');
  prevHitCurEl = null;
  rootEl.value?.focus();
}
watch(searchableKw, (v) => {
  searchKw.value = v;
  if (!v.trim()) searchDeferred.value = '';
});
const bridgeRi = ref(-1);
function bridgeNext() {
  const n = renderRows.value.length;
  if (!n) return;
  bridgeRi.value = (bridgeRi.value + 1) % n;
  const el = rootEl.value?.querySelector(`tbody td[data-ri="${bridgeRi.value}"]`) as HTMLElement | null;
  if (el && typeof el.scrollIntoView === 'function') el.scrollIntoView({ block: 'center' });
}

function onDocFind(e: KeyboardEvent) {
  if (compactMode.value && !props.searchable) return;
  handleDocFindKey(e, { root: rootEl.value, openSearch });
}
document.addEventListener('keydown', onDocFind, true);
onBeforeUnmount(() => document.removeEventListener('keydown', onDocFind, true));

const showTop = ref(false);
const hScrolled = ref(false);
function onWrapScroll() {
  const el = wrapRef.value;
  if (el) { showTop.value = el.scrollTop > 600; hScrolled.value = el.scrollLeft > 0; }
}
watch(dimension, () => {
  hScrolled.value = false;
  const el = wrapRef.value;
  if (el) el.scrollLeft = 0;
});
function backToTop() {
  const el = wrapRef.value;
  if (el) el.scrollTo({ top: 0, behavior: 'smooth' });
  showTop.value = false;
}
function onEscBlur(e: KeyboardEvent) {
  if (searchOpen.value) { closeSearch(); return; }
  if (expandedRows.value.size) { expandedRows.value = new Set(); return; }
  if (aggCells.value.size) { clearAggCells(); activeCell.value = null; return; }
  if (region.value || touchAnchor.value) { clearRegion(); return; }
  const t0 = e.target as HTMLElement | null;
  if (t0 && (t0.tagName === 'INPUT' || t0.tagName === 'TEXTAREA' || t0.tagName === 'SELECT' || t0.isContentEditable)) return;
  if (selOn.value && selSet.value.size) { clearSel(); return; }
  if (activeCell.value) { activeCell.value = null; return; }
  (e.currentTarget as HTMLElement | null)?.blur();
}
watch(focusIdx, (i) => {
  if (i >= 0 && activeCell.value && activeCell.value.ri !== i) {
    activeCell.value = { ri: i, ci: Math.min(activeCell.value.ci, Math.max(0, shownCols.value.length - 1)) };
  }
  if (i < 0 || !tblFocus.value) return;
  const tr = wrapRef.value?.querySelector('tbody tr:nth-child(' + (i + 1) + ')') as HTMLElement | null;
  tr?.scrollIntoView?.({ block: 'nearest' });
});

/* ═══ 文档档（mode='doc'）行内编辑与待提交队列 ═══ */
const auth = (activePinia ? useAuthStore(activePinia) : { canEndpoint: () => false }) as ReturnType<typeof useAuthStore>;
const canWrite = computed(() => auth.canEndpoint('write', 'POST', '/api/cluster/update-partial', store.target));
const canOps = computed(() => auth.canEndpoint('ops', 'POST', '/api/cluster/delete-by-id', store.target));

function docHitAt(ri: number): Hit | undefined {
  const i = rawIdxOf(ri);
  return i != null ? hitsList.value?.[i] : undefined;
}
function docRowId(ri: number): string | undefined { return docHitAt(ri)?._id; }
function onCellDbl(ri: number, ci: number) {
  if (!docMode.value) return;
  const h = docHitAt(ri); const col = shownCols.value[ci];
  if (h && col) void startEdit(h, col);
}

interface DocChange { oldVal: any; newVal: any }
const pending = ref<Map<string, Map<string, DocChange>>>(new Map());
const pendingCount = computed(() => { let n = 0; pending.value.forEach(f => (n += f.size)); return n; });
const pendItems = computed(() => {
  const out: Array<{ id: string; field: string; oldVal: any; newVal: any }> = [];
  pending.value.forEach((fields, id) => {
    fields.forEach((ch, field) => { if (out.length < 3) out.push({ id, field, oldVal: ch.oldVal, newVal: ch.newVal }); });
  });
  return out;
});
function jstr(v: any): string { return typeof v === 'object' ? JSON.stringify(v) : String(v ?? ''); }
const pendOpen = ref(false);
const previewOpen = ref(false);
const committing = ref(false);
const commitProgress = ref('');
const lastFailed = ref<Set<string>>(new Set());
const undoStack = ref<Array<{ id: string; field: string }>>([]);
const docKey = (id: string, field: string) => id + '::' + field;

const editing = ref<{ id: string; field: string; value: string } | null>(null);
const editInp = ref<HTMLInputElement[]>();
const imeComposing = ref(false);

async function startEdit(hit: Hit, field: string) {
  if (!docMode.value || !canWrite.value) return;
  const cur = docVal(hit, field);
  editing.value = { id: hit._id, field, value: typeof cur === 'object' ? JSON.stringify(cur) : String(cur ?? '') };
  await nextTick();
  editInp.value?.[0]?.focus();
}
function tabEdit(back: boolean) {
  const e = editing.value; if (!e) return;
  applyEdit();
  const cols = shownCols.value;
  const n = renderRows.value.length;
  let ci = cols.indexOf(e.field);
  let ri = -1;
  for (let i = 0; i < n; i++) { if (docRowId(i) === e.id) { ri = i; break; } }
  if (ci < 0) ci = 0;
  if (ri < 0) return;
  let nextCol = cols[ci + (back ? -1 : 1)];
  let nextRi = ri;
  if (!nextCol) {
    nextRi = ri + (back ? -1 : 1);
    if (nextRi < 0 || nextRi >= n) return;
    nextCol = back ? cols[cols.length - 1] : cols[0];
  }
  setTimeout(() => { const h = docHitAt(nextRi); if (h && nextCol) void startEdit(h, nextCol); }, 0);
}
function onEditEnter() { if (imeComposing.value) return; applyEdit(); }
function applyEdit() {
  if (!canWrite.value) return;
  const e = editing.value; if (!e) return;
  editing.value = null;
  const hit = hitsList.value?.find(h => h._id === e.id);
  if (!hit) return;
  const oldVal = docVal(hit, e.field);
  let newVal: any = e.value;
  if (typeof oldVal === 'number') { const num = Number(e.value); if (!isNaN(num)) newVal = num; }
  else if (typeof oldVal === 'boolean') newVal = e.value === 'true';
  else if (typeof oldVal === 'object' && oldVal !== null) {
    try { newVal = JSON.parse(e.value); } catch { store.notify('warning', 'JSON 解析失败，按字符串保存'); }
  }
  if (JSON.stringify(oldVal) === JSON.stringify(newVal)) {
    if (pending.value.get(e.id)?.has(e.field)) {
      revertOne(e.id, e.field);
      store.notify('success', `已撤销 ${e.field} 修改，恢复原值`);
    }
    return;
  }
  if (!pending.value.has(e.id)) pending.value.set(e.id, new Map());
  pending.value.get(e.id)!.set(e.field, { oldVal, newVal });
  pending.value = new Map(pending.value);
  undoStack.value.push({ id: e.id, field: e.field });
}
function revertOne(id: string, field: string) {
  const f = pending.value.get(id); if (!f) return;
  f.delete(field);
  lastFailed.value.delete(docKey(id, field));
  if (!f.size) pending.value.delete(id);
  pending.value = new Map(pending.value);
}
function revertAll() { pending.value = new Map(); lastFailed.value.clear(); undoStack.value = []; }
function undoLastPending() {
  while (undoStack.value.length) {
    const top = undoStack.value[undoStack.value.length - 1]!;
    if (pending.value.get(top.id)?.has(top.field)) {
      revertOne(top.id, top.field);
      undoStack.value.pop();
      store.notify('success', `已撤销 ${top.id} 的 ${top.field} 更改`);
      return;
    }
    undoStack.value.pop();
  }
}
function copyBulkNdjson() {
  const changes = [...pending.value.entries()].map(([id, fields]) => ({
    id, fields: Object.fromEntries([...fields.entries()].map(([f, ch]) => [f, ch.newVal])),
  }));
  if (!changes.length) return;
  const ndjson = buildBulkNdjson(props.index ?? '', changes);
  void copyText(ndjson).then(ok => store.notify(ok ? 'success' : 'error', ok ? `已复制 ${changes.length} 条的 bulk NDJSON（_bulk 请求体）` : '复制失败'));
}
async function commitPending() {
  if (!canWrite.value) { store.notify('warning', '当前身份无文档写权限'); return; }
  committing.value = true;
  const entries = [...pending.value.entries()];
  const failures: string[] = []; const tips: string[] = [];
  let done = 0;
  const digest = (m: string) => m.replace(/\s+/g, ' ').trim().slice(0, 80);
  for (const [id, fields] of entries) {
    const doc: Record<string, any> = {};
    fields.forEach((ch, f) => (doc[f] = ch.newVal));
    try {
      await api.updatePartial(props.index ?? '', id, JSON.stringify(doc));
      pending.value.delete(id);
      fields.forEach((_, f) => lastFailed.value.delete(docKey(id, f)));
    } catch (err: any) {
      const reason = digest(String(err?.message ?? err));
      failures.push(id); tips.push(`${id}: ${reason || '未知错误'}`);
      fields.forEach((_, f) => lastFailed.value.add(docKey(id, f)));
    }
    done++; commitProgress.value = `${done}/${entries.length}`;
  }
  committing.value = false;
  pending.value = new Map(pending.value);
  if (failures.length) store.notify('error', `失败 ${failures.length} 条（已保留待重试）— ${tips.slice(0, 3).join('；')}${failures.length > 3 ? ' …' : ''}`);
  else { store.notify('success', '已提交全部更改'); emit('refresh'); }
}

function selIds(): string[] {
  const out: string[] = [];
  for (const i of [...selSet.value].sort((a, b) => a - b)) {
    const h = hitsList.value?.[i];
    if (h?._id) out.push(h._id);
  }
  return out;
}
async function copyIds() {
  const ids = selIds(); if (!ids.length) return;
  const ok = await copyText(ids.join('\n'));
  store.notify(ok ? 'success' : 'error', ok ? `已复制 ${ids.length} 个 _id` : '复制失败：浏览器拦截了剪贴板');
}
function onDeleteKey() {
  if (!docMode.value || editing.value || !selSet.value.size || !canOps.value) return;
  emit('batch-delete', selIds());
}

const actMenu = ref<{ x: number; y: number; ri: number } | null>(null);
function openActMenu(e: MouseEvent, ri: number) {
  const r = (e.currentTarget as HTMLElement).getBoundingClientRect();
  actMenu.value = { x: Math.min(r.right - 8, window.innerWidth - 8), y: r.bottom + 4, ri };
}
const actMenuItems = computed<CcmItem[]>(() => {
  const m = actMenu.value; if (!m) return [];
  const hit = docHitAt(m.ri); if (!hit) return [];
  return [
    ...(props.editable && canWrite.value ? [{ key: 'act-edit', label: '编辑文档', icon: Pencil, run: () => emit('edit-doc', hit) }] : []),
    { key: 'act-copy', label: '复制行 JSON', icon: Copy, run: () => copyRowJson(m.ri) },
    ...(props.showRelevance ? [
      { key: 'act-explain', label: '解释这条命中得分', icon: SearchCheck, run: () => emit('explain-hit', hit) },
      { key: 'act-xray', label: '词频取证', icon: ScanSearch, run: () => emit('xray-hit', hit) },
    ] : []),
    ...(canOps.value ? [{ key: 'act-del', label: '删除文档', icon: Trash2, danger: true, sep: true, run: () => emit('delete-doc', hit) }] : []),
  ];
});

function clearSelected(ids?: string[]) {
  if (!ids || !ids.length) { clearSelRows(); return; }
  const drop = new Set(ids); const n = new Set<number>();
  for (const i of selSet.value) { const id = hitsList.value?.[i]?._id; if (!id || !drop.has(id)) n.add(i); }
  selSet.value = n;
  syncKeysFromSet();
  emitSelection();
}
function hasPending(): boolean { return pending.value.size > 0; }
function currentExportRows(): Hit[] {
  const sorted: Hit[] = [];
  for (const r of sortedRows.value) {
    const i = rawIdxMap.value.get(r);
    const h = i != null ? hitsList.value?.[i] : undefined;
    if (h) sorted.push(h);
  }
  if (!selSet.value.size) return sorted;
  return sorted.filter(h => { const i = hitsList.value?.indexOf(h); return i != null && i >= 0 && selSet.value.has(i); });
}
function exportMatrixRows(): any[] {
  const sel = selSet.value.size
    ? sortedRows.value.filter(r => { const i = rawIdxMap.value.get(r); return i != null && selSet.value.has(i); })
    : sortedRows.value;
  return props.exportRowFilter ? sel.filter(r => props.exportRowFilter!(r)) : sel;
}
function csvBlock() {
  const idxs = shownCols.value.map(c => columns.value.indexOf(c));
  const base = exportMatrixRows();
  const blk = {
    head: shownCols.value.slice(),
    rows: base.map(r => idxs.map(i => (i >= 0 ? r[i] ?? null : null))),
  };
  if (!props.exportCell) return blk;
  return { head: blk.head, rows: blk.rows.map(r => r.map((v, j) => xCell(v, blk.head[j], r))) };
}

function captureLayout() {
  return {
    sort: sortSpec.value.map(s => ({ ...s })),
    filters: JSON.parse(JSON.stringify(colFilters.value)),
    cols: [...visibleCols.value],
    widths: JSON.parse(JSON.stringify(colWidths.value)),
    freeze: freezeN.value,
    transpose: transpose.value ? transposeN.value : 0,
    rowH: rowH.value,
  };
}
function applyLayout(l: any): boolean {
  if (!l || typeof l !== 'object') return false;
  let touched = false;
  if (Array.isArray(l.sort)) {
    sortSpec.value = l.sort.filter((s: any) => s && typeof s.f === 'string' && (s.d === 'asc' || s.d === 'desc')).slice(0, 3);
    chain.persist(); touched = true;
  }
  if (l.filters && typeof l.filters === 'object' && !Array.isArray(l.filters)) { colFilters.value = JSON.parse(JSON.stringify(l.filters)); touched = true; }
  if (Array.isArray(l.cols) && l.cols.length && l.cols.every((c: any) => typeof c === 'string')) { visibleCols.value = [...l.cols]; touched = true; }
  if (l.widths && typeof l.widths === 'object' && !Array.isArray(l.widths)) { colWidths.value = { ...l.widths }; touched = true; }
  if (typeof l.freeze === 'number' && l.freeze >= 0 && l.freeze < 20) { setFreezeN(l.freeze); touched = true; }
  if (typeof l.transpose === 'number') {
    if (l.transpose > 0) { if (!transpose.value) toggleTranspose(); setTransposeN(l.transpose); }
    else if (transpose.value) toggleTranspose();
    touched = true;
  }
  if (l.rowH === 'compact' || l.rowH === 'standard' || l.rowH === 'cozy') { setRowH(l.rowH); touched = true; }
  return touched;
}
function clearSel() { clearSelRows(); clearRegion(); }

watch([() => props.index, dimension], () => {
  pending.value = new Map();
  undoStack.value = [];
  lastFailed.value = new Set();
  editing.value = null;
  actMenu.value = null;
});

defineExpose({
  getSortedRows: () => sortedRows.value,
  getCsvBlock: csvBlock,
  cycleRowH,
  copyTableJson,
  clearSel,
  revertAll,
  clearSelected,
  getExportRows: () => currentExportRows(),
  hasPending,
  captureLayout,
  applyLayout,
});

/* ═══ 列定位 & 命令面板广播 ═══ */
const flashCol = ref('');
let flashTimer: ReturnType<typeof setTimeout> | null = null;
function locateCol(col: string) {
  if (!shownCols.value.includes(col)) visibleCols.value = [...visibleCols.value, col];
  flashCol.value = col;
  if (flashTimer) clearTimeout(flashTimer);
  flashTimer = setTimeout(() => { flashCol.value = ''; }, 1400);
  void nextTick(() => {
    const th = [...(rootEl.value?.querySelectorAll('thead th[data-col]') ?? [])]
      .find(th => (th as HTMLElement).dataset.col === col) as HTMLElement | undefined;
    if (typeof th?.scrollIntoView === 'function') th.scrollIntoView({ block: 'nearest', inline: 'nearest' });
  });
}
const tableRegId = registerTable({
  cols: () => shownCols.value,
  locate: locateCol,
  visible: () => {
    const r = rootEl.value;
    const op = r && (r as HTMLElement).offsetParent;
    return !!r && op !== null && op !== undefined;
  },
});
onBeforeUnmount(() => unregisterTable(tableRegId));

function onTableCmd(e: Event) {
  const detail = (e as CustomEvent<{ cmd?: string; col?: string; markHandled?: () => void }>)?.detail;
  const cmd = detail?.cmd;
  if (!cmd) return;
  const root = rootEl.value;
  const op = root && (root as HTMLElement).offsetParent;
  if (!root || op === null || op === undefined) return;
  detail.markHandled?.();
  if (cmd === 'dense') { if (barOn.value) cycleRowH(); }
  else if (cmd === 'reset-widths') { if (barOn.value) resetColWidths(); }
  else if (cmd === 'locate-col' && detail.col) locateCol(detail.col);
  else if (cmd === 'export') exportCsv();
}
window.addEventListener('table-cmd', onTableCmd);
onBeforeUnmount(() => window.removeEventListener('table-cmd', onTableCmd));

/* ═══ 六格式统一导出与选中行复制 ═══ */
async function copySelMatrix(fmt: 'tsv' | 'md' | 'json') {
  const rows = [...selSet.value].sort((a, b) => a - b).map(i => rawRows.value[i]).filter(r => r !== undefined);
  if (!rows.length) { store.notify('warning', '没有选中的行'); return; }
  const text = matrixText({ rows, cols: shownCols.value, getVal: (row, c) => xCell(qColVal(row, c), c, row) }, fmt);
  const ok = await copyText(text);
  store.notify(ok ? 'success' : 'error', ok ? `已复制 ${rows.length} 行（${fmt.toUpperCase()}）` : '复制失败');
}
function exportStampSuffix(): string { return selSet.value.size ? '-selected' : ''; }
function exportCsv() {
  if (isEmpty.value) { store.notify('warning', '当前表格无数据可导出'); return; }
  const blk = csvBlock();
  const csv = [blk.head.map(csvCell).join(',')]
    .concat(blk.rows.map(r => r.map(v => csvCell(v !== null && typeof v === 'object' ? JSON.stringify(v) : v)).join(',')))
    .join('\n');
  downloadText(`${props.exportName || props.index || 'table-export'}${exportStampSuffix()}-${exportStamp()}.csv`, csv, 'text/csv', { bom: true });
  store.notify('success', `已导出 ${blk.rows.length} 行（CSV）${props.exportNote}`);
}
function exportMd() {
  if (isEmpty.value) { store.notify('warning', '当前表格无数据可导出'); return; }
  const blk = csvBlock();
  const esc = (v: any) => String(v == null ? '' : typeof v === 'object' ? JSON.stringify(v) : v).replace(/\|/g, '\\|').replace(/\n/g, ' ');
  const content = [
    '| ' + blk.head.join(' | ') + ' |',
    '| ' + blk.head.map(() => '---').join(' | ') + ' |',
    ...blk.rows.map(r => '| ' + r.map(esc).join(' | ') + ' |'),
  ].join('\n');
  downloadText(`${props.exportName || props.index || 'table-export'}${exportStampSuffix()}-${exportStamp()}.md`, content, 'text/markdown');
  store.notify('success', `已导出 ${blk.rows.length} 行（Markdown）${props.exportNote}`);
}
function exportXlsx() {
  if (isEmpty.value) { store.notify('warning', '当前表格无数据可导出'); return; }
  const blk = csvBlock();
  const [sheet, meta] = buildExportSheets([], { head: blk.head, rows: blk.rows.map(r => r.map(v => (v !== null && typeof v === 'object' ? JSON.stringify(v) : v))) });
  const bytes = buildXlsx([sheet, meta]);
  downloadBlob(`${props.exportName || props.index || 'table-export'}${exportStampSuffix()}-${exportStamp()}.xlsx`,
    new Blob([bytes as BlobPart], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' }));
  store.notify('success', `已导出 ${blk.rows.length} 行（XLSX，含 meta 页）${props.exportNote}`);
}
function exportJson() {
  if (isEmpty.value) { store.notify('warning', '当前表格无数据可导出'); return; }
  if (docMode.value) {
    const rows = currentExportRows();
    const docs = rows.map(r => ({ _id: r._id, ...r._source }));
    downloadText(`${props.exportName || props.index || 'table-export'}${exportStampSuffix()}-${exportStamp()}.json`, JSON.stringify(docs, null, 2), 'application/json');
    store.notify('success', `已导出 ${rows.length} 行（JSON）${props.exportNote}`);
    return;
  }
  const rows = exportMatrixRows();
  const content = matrixText({ rows, cols: shownCols.value, getVal: (row, c) => qColVal(row, c) }, 'json');
  downloadText(`${props.exportName || props.index || 'table-export'}${exportStampSuffix()}-${exportStamp()}.json`, content, 'application/json');
  store.notify('success', `已导出 ${rows.length} 行（JSON）${props.exportNote}`);
}
function exportNdjsonFile() {
  if (isEmpty.value) { store.notify('warning', '当前表格无数据可导出'); return; }
  if (docMode.value) {
    const rows = currentExportRows();
    const lines = rows.map(r => JSON.stringify({ _id: r._id, ...r._source }));
    downloadText(`${props.exportName || props.index || 'table-export'}${exportStampSuffix()}-${exportStamp()}.ndjson`, lines.join('\n'), 'application/x-ndjson');
    store.notify('success', `已导出 ${lines.length} 行（NDJSON）${props.exportNote}`);
    return;
  }
  const blk = csvBlock();
  const lines = blk.rows.map(r => {
    const o: Record<string, unknown> = {};
    blk.head.forEach((c, i) => { o[c] = r[i] ?? null; });
    return JSON.stringify(o);
  });
  downloadText(`${props.exportName || props.index || 'table-export'}${exportStampSuffix()}-${exportStamp()}.ndjson`, lines.join('\n'), 'application/x-ndjson');
  store.notify('success', `已导出 ${lines.length} 行（NDJSON）${props.exportNote}`);
}
async function exportPng() {
  if (!rootEl.value) return;
  const ok = await snapshotTableToPng(rootEl.value, `table-snapshot-${exportStamp()}.png`);
  store.notify(ok ? 'success' : 'error', ok ? '已导出表格快照 PNG' : '快照导出失败');
}
</script>

<style scoped>
/* ═══════════════════════════════════════════════════════════════════════
   统一数据网格视觉系统（唯一 .dg-* 单源，零双前缀、零镜像重复）
   ═══════════════════════════════════════════════════════════════════════ */
.fs { display: flex; flex-direction: column; width: 100%; }
.fs.dg-fs-fill { flex: 1 1 auto; min-height: 0; }
.fs.dg-fs-fill.dg-fs-body-hidden { flex: 0 0 auto; height: auto; }
.fs-active .dg-wrap { max-height: none !important; height: 100%; }
.fs-active .dg-loading { max-height: none !important; }
.fs-active .dg-alt-body { max-height: none !important; height: 100%; }

.dg {
  position: relative;
  outline: none;
  width: 100%;
  container-type: inline-size;
  container-name: dg;
}
.dg.dg-doc {
  display: flex;
  flex-direction: column;
  min-height: 0;
  height: 100%;
}
.dg.dg-fill {
  display: flex;
  flex-direction: column;
  min-height: 0;
}
.dg.dg-doc > .dg-wrap-shell,
.dg.dg-fill > .dg-wrap-shell {
  flex: 1 1 auto;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.dg.dg-doc > .dg-wrap-shell > .dg-wrap,
.dg.dg-fill > .dg-wrap-shell > .dg-wrap {
  flex: 1 1 auto;
  min-height: 0;
}
.dg.dg-doc:not(.dg-fill) > .dg-wrap-shell {
  min-height: 240px;
}
.dg.dg-body-hidden {
  flex: 0 0 auto;
  height: auto;
}
.dg.dg-body-hidden.dg-has-alt {
  flex: 1 1 auto;
  min-height: 0;
  height: 100%;
  display: flex;
  flex-direction: column;
}
.dg.dg-body-hidden .dg-wrap-shell {
  display: none;
}
.dg-alt-body {
  flex: 1 1 auto;
  min-height: 0;
  padding: var(--sp-2);
  border: 1px solid var(--line);
  border-radius: 0 0 var(--r-m) var(--r-m);
  background: var(--bg1);
}
.dg-alt-body.is-cards {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(250px, 1fr));
  gap: var(--sp-2h);
  align-content: start;
}

/* ═══ 工具行内部控件与容器响应（全档位共用，窄分屏零截断） ═══ */
.dg-coln {
  font-size: var(--fs-sm);
  color: var(--tx2);
  font-variant-numeric: tabular-nums;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.dg-qsearch {
  flex: 1 1 110px;
  min-width: 96px;
  max-width: 220px;
}
.dg-compact .dg-qsearch {
  max-width: 280px;
}
.dg-filtered {
  display: inline-flex;
  align-items: center;
  gap: var(--sp-1);
  padding: 1px var(--sp-1h);
  border-radius: var(--r-xs);
  background: var(--info-soft);
  font-size: var(--fs-xs);
  color: var(--info);
  white-space: nowrap;
}
.dg-fmode {
  border: 1px solid var(--info-line, var(--line));
  background: var(--bg1);
  color: var(--info);
  cursor: pointer;
  font-size: var(--fs-2xs);
  border-radius: 3px;
  padding: 0 var(--sp-1);
  line-height: 1.4;
  transition: border-color var(--tr), background-color var(--tr);
}
.dg-fmode:hover {
  border-color: var(--info);
}
.dg-filtered-clear {
  border: 0;
  background: transparent;
  color: var(--info);
  cursor: pointer;
  font-size: var(--fs-xs);
  padding: 0 var(--sp-0);
  transition: color var(--tr);
}
.dg-filtered-clear:hover {
  color: var(--err);
}

/* 容器查询响应：窄分屏先隐藏工具钮文字再优雅折行（doc / matrix / compact 全生效） */
@container dg (max-width: 960px) {
  .dg :deep(.dg-tool-t),
  .dg :deep(.cp-label),
  .dg :deep(.tpm-label) {
    display: none;
  }
}
@container dg (max-width: 720px) {
  .dg :deep(.dg-bar) {
    flex-wrap: wrap;
    row-gap: var(--sp-1);
  }
  .dg :deep(.dg-bar-l),
  .dg :deep(.dg-bar-r) {
    flex-wrap: wrap;
  }
}
/* 1440px 带侧栏实测容器宽 ≈1188px：宿主注入视图 seg/分页器后，1260px 内提前图标化工具钮文案、
   1020px 内允许工具行安全折行，彻底消除搜索框与导出/刷新钮重叠 */
@container dg (max-width: 1260px) {
  .dg :deep(.dg-bar) {
    gap: var(--sp-1h);
    padding: 5px var(--sp-2);
  }
  .dg :deep(.dg-bar-l) {
    gap: var(--sp-1h);
  }
  .dg :deep(.dg-tool-t),
  .dg :deep(.cp-label),
  .dg :deep(.tpm-label) {
    display: none;
  }
}
@container dg (max-width: 1020px) {
  .dg :deep(.dg-bar) {
    flex-wrap: wrap;
    row-gap: var(--sp-1);
  }
  .dg :deep(.dg-bar-l),
  .dg :deep(.dg-bar-r) {
    flex-wrap: wrap;
  }
}

/* 非工具行通道的右上悬浮控制组 */
.dg-fs-corner {
  position: absolute;
  top: 4px;
  right: 6px;
  z-index: 4;
  display: inline-flex;
  align-items: center;
  gap: var(--sp-1);
}
.dg-fs-corner.shifted {
  right: 320px;
}
.dg-fs-btn {
  padding: 0 7px;
  background: var(--bg1);
  border: 1px solid var(--line);
}

/* 结果内查找条 & 获焦提示 */
.dg-hn {
  position: absolute;
  top: 2px;
  right: 6px;
  z-index: 4;
}
.dg-search-note {
  position: absolute;
  top: 6px;
  right: 8px;
  z-index: 4;
  font-size: var(--fs-2xs);
  color: var(--tx2);
  background: var(--bg0);
  padding: 1px var(--sp-1h);
  border-radius: var(--r-xs);
  border: 1px solid var(--line);
}
.dg-kbd-float {
  position: absolute;
  top: 2px;
  right: 6px;
  z-index: 3;
  pointer-events: none;
  font-size: var(--fs-xs);
  color: var(--tx2);
  background: var(--bg0);
  border: 1px solid var(--line);
  border-radius: var(--r-xs);
  padding: 1px var(--sp-1h);
  letter-spacing: .5px;
}

/* 隐藏列 / 筛选提示条 & 转置条 */
.dg-filter-bar {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: var(--sp-2);
  padding: 3px var(--sp-3);
  background: var(--bg2);
  border: 1px solid var(--line);
  border-bottom: 0;
}
.dg-col-hint {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
  padding: 3px var(--sp-3);
  background: var(--bg2);
  border: 1px solid var(--line);
  border-bottom: 0;
  font-size: var(--fs-2xs);
  color: var(--tx2);
}
.dg-tr-bar {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
  padding: 5px var(--sp-2h);
  background: var(--bg1);
  border: 1px solid var(--line);
  border-bottom: 0;
  border-radius: var(--r-m) var(--r-m) 0 0;
}
.dg-tr-bar.after-bar {
  border-radius: 0;
  border-top: 0;
}
.dg-t-n {
  width: auto;
  font-size: var(--fs-xs);
}
.dg-tr-off {
  border: 0;
  background: transparent;
  color: var(--tx2);
  cursor: pointer;
  font-size: var(--fs-xs);
  margin-left: auto;
  padding: 0 var(--sp-0);
  transition: color var(--tr);
}
.dg-tr-off:hover {
  color: var(--err);
}

/* ═══ 表格滚动画布壳 / 加载 / 空态 ═══ */
.dg-wrap-shell {
  position: relative;
}
.dg-loading {
  display: flex;
  flex-direction: column;
  gap: var(--sp-1h);
  padding: var(--sp-2h);
  border: 1px solid var(--line);
  border-radius: var(--r-m);
  background: var(--bg1);
  overflow: hidden;
}
.dg-loading.has-bar {
  border-top: 0;
  border-radius: 0 0 var(--r-m) var(--r-m);
}
.dg-empty-box {
  border: 1px solid var(--line);
  border-radius: var(--r-m);
  background: var(--bg1);
}
.dg-empty-box.has-bar {
  border-top: 0;
  border-radius: 0 0 var(--r-m) var(--r-m);
}
.dg-empty-box.dg-empty-compact {
  border: 0;
  background: transparent;
}

.dg-wrap {
  overflow: auto;
  overscroll-behavior: contain;
  border: 1px solid var(--line);
  border-radius: var(--r-m);
  background: var(--bg1);
  contain: paint;
}
.dg-wrap.has-bar {
  border-top: 0;
  border-radius: 0 0 var(--r-m) var(--r-m);
}
.dg-wrap.has-foot {
  border-bottom-left-radius: 0;
  border-bottom-right-radius: 0;
}
.dg-wrap.dg-wrap-bare {
  border: 0;
  border-radius: 0;
  background: transparent;
  contain: none;
}

/* 空白区网格底纹（仅完整表格，与数据行高严丝合缝） */
.dg:not(.dg-compact) .dg-wrap {
  --dg-row-h: 26px;
  background-image: linear-gradient(var(--line) 1px, transparent 1px);
  background-size: 100% var(--dg-row-h);
  background-repeat: repeat;
  background-position: 0 0;
}
.dg:not(.dg-compact) .dg-wrap:has(.dg-tbl.dense) { --dg-row-h: 22px; }
.dg:not(.dg-compact) .dg-wrap:has(.dg-tbl.cozy) { --dg-row-h: 42px; }

/* 回顶悬浮胶囊 */
.dg-backtop {
  position: absolute;
  right: 18px;
  bottom: 16px;
  z-index: 6;
  display: inline-flex;
  align-items: center;
  gap: 3px;
  padding: var(--sp-1) var(--sp-2h);
  border-radius: 999px;
  background: var(--bg1);
  border: 1px solid var(--line-strong);
  color: var(--tx1);
  font-size: var(--fs-xs);
  cursor: pointer;
  box-shadow: var(--shadow-pop);
  transition: color var(--tr), border-color var(--tr), transform 120ms ease-out;
}
@media (hover: hover) and (pointer: fine) {
  .dg-backtop:hover {
    color: var(--ac-hi);
    border-color: var(--ac-line);
  }
}
.dg-backtop:active {
  transform: scale(0.96);
}

/* ═══ 主表格排版与统一表面 ═══ */
.dg-tbl {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--fs-xs);
}
.dg-compact .dg-tbl {
  font-size: var(--fs-sm);
}
.dg-tbl.dg-fixed {
  table-layout: fixed;
}
.dg-cap {
  caption-side: top;
  text-align: left;
  font-size: var(--fs-xs);
  color: var(--tx2);
  padding-bottom: var(--sp-1);
  letter-spacing: var(--ls-wide);
}
.dg-tbl.readable {
  font-size: var(--fs-sm);
}
.dg-tbl.readable th,
.dg-tbl.readable .dg-cell {
  line-height: 16.5px;
}

.dg-tbl th,
.dg-tbl td {
  padding: var(--sp-1) var(--sp-2);
  border-bottom: 1px solid var(--line);
  text-align: left;
}
.dg-tbl th {
  position: sticky;
  top: 0;
  z-index: 2;
  padding-left: var(--sp-2h);
  padding-right: var(--sp-2h);
  background: var(--tbl-th);
  font-weight: 600;
  border-bottom-color: var(--line-strong);
  color: var(--tx2);
  white-space: nowrap;
  user-select: none;
  transition: color var(--tr);
}
.dg-tbl.dense th,
.dg-tbl.dense td {
  padding-top: var(--sp-0);
  padding-bottom: var(--sp-0);
}
.dg-tbl.cozy th,
.dg-tbl.cozy td {
  padding-top: var(--sp-3);
  padding-bottom: var(--sp-3);
}
.dg-tbl th.dg-th-r { text-align: right; }
.dg-tbl th.dg-th-c { text-align: center; }
.dg-tbl th.sortable { cursor: pointer; }
@media (hover: hover) and (pointer: fine) {
  .dg-tbl th.sortable:hover { color: var(--ac-hi); }
}
.dg-tbl th.on { color: var(--ac-hi); }

/* 表头内容、排序指示、筛选漏斗与列宽拖拽柄 */
.dg-th-name {
  display: block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: bottom;
}
.dg-tbl th.has-tools .dg-th-name {
  padding-right: 35px;
}
.dg-tbl th.has-tools {
  min-width: 96px;
}
.dg-tbl th:not(.has-tools).sortable .dg-th-name {
  display: inline;
}
.dg-th-name.dg-drag-src {
  opacity: .4;
}
.dg-sort-i {
  position: absolute;
  right: 25px;
  top: 50%;
  transform: translateY(-50%);
  font-size: var(--fs-2xs);
  opacity: 0;
  transition: opacity var(--tr);
}
.dg-sort-i.dg-sort-plain {
  position: static;
  transform: none;
  margin-left: var(--sp-1);
}
.dg-tbl th:hover .dg-sort-i,
.dg-tbl th:focus-visible .dg-sort-i {
  opacity: .55;
}
.dg-tbl th.on .dg-sort-i {
  opacity: 1;
}
.dg-sort-ord {
  position: absolute;
  right: 39px;
  top: 50%;
  transform: translateY(-50%);
  font-size: var(--fs-2xs);
  color: var(--ac-hi);
  font-weight: 650;
}
.dg-th-sub,
.dg-th-type {
  display: none;
}
.dg-funnel {
  position: absolute;
  right: 6px;
  top: 50%;
  transform: translateY(-50%);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 16px;
  height: 16px;
  margin: 0;
  padding: 0;
  border: 0;
  border-radius: 3px;
  background: transparent;
  color: var(--tx2);
  opacity: 0;
  cursor: pointer;
  transition: opacity var(--tr), color var(--tr);
}
.dg-tbl th:hover .dg-funnel,
.dg-tbl th:focus-within .dg-funnel,
.dg-funnel:focus-visible {
  opacity: .8;
}
.dg-funnel:hover {
  opacity: 1;
  color: var(--ac-hi);
}
.dg-funnel.on {
  opacity: 1;
  color: var(--info);
}
@media (hover: none) {
  .dg-funnel, .dg-sort-i { opacity: .55; }
}

/* 列拖拽插入线（修复旧版 th/*...*\/ th.qrt-drop-before 失效 Bug） */
.dg-tbl th.dg-drop-before { box-shadow: inset 3px 0 0 var(--info); }
.dg-tbl th.dg-drop-after { box-shadow: inset -3px 0 0 var(--info); }

.dg-col-flash { animation: dg-col-flash-kf 1.4s ease-out; }
@keyframes dg-col-flash-kf {
  0%, 60% { background: var(--info-soft); box-shadow: inset 0 0 0 2px var(--info); }
  100% { background: var(--tbl-th); }
}
.dg-rs {
  position: absolute;
  right: 0;
  top: 0;
  bottom: 0;
  width: 5px;
  cursor: col-resize;
  user-select: none;
  transition: background-color var(--tr);
}
.dg-rs:hover,
.dg-rs:focus-visible {
  background: var(--ac-soft);
  outline: none;
}

/* ═══ 行态、斑马纹、悬停与单元格 ═══ */
.dg-tbl tbody tr {
  background: var(--bg1);
  transition: background-color 100ms ease-out;
}
.dg-compact .dg-tbl tbody tr {
  background: transparent;
}
.dg-tbl.zebra tbody tr:nth-child(even) {
  background: linear-gradient(var(--tbl-zebra), var(--tbl-zebra)), var(--bg1);
}
.dg-compact .dg-tbl.zebra tbody tr:nth-child(even) {
  background: var(--tbl-zebra);
}
.dg-tbl.dense tbody tr:nth-child(even) {
  background: var(--bg1);
}
.dg-compact .dg-tbl.dense tbody tr:nth-child(even) {
  background: transparent;
}
@media (hover: hover) and (pointer: fine) {
  .dg-tbl tbody tr:hover {
    background: var(--bg2);
    box-shadow: inset 3px 0 0 var(--ac-hi);
  }
}
.dg-tbl tbody tr.dg-row-focus > td {
  background: var(--ac-soft);
  box-shadow: inset 3px 0 0 var(--ac-hi);
}
.dg-tbl tbody tr.sel > td {
  background: var(--ac-soft);
}
.dg-nomatch td {
  text-align: center;
  color: var(--tx2);
  padding: var(--sp-4) var(--sp-2);
  font-size: var(--fs-sm);
}
.dg-trunc-row td {
  text-align: center;
  color: var(--tx2);
  font-size: var(--fs-xs);
  padding: var(--sp-2);
  background: var(--bg1);
}

.dg-cell {
  position: relative;
  max-width: 320px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: top;
}
.dg-cell:hover {
  box-shadow: inset 0 0 0 1px var(--info-line);
}
.dg-compact .dg-cell {
  max-width: none;
  overflow: visible;
  text-overflow: clip;
  white-space: normal;
  vertical-align: middle;
}
.dg-compact .dg-cell.dg-cell-clamp {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.dg:not(.dg-compact) .dg-tbl tbody td.dg-cell {
  user-select: none;
}
.dg-cell.dg-cell-mono { font-family: var(--mono); }
.dg-cell.dg-cell-text { font-family: var(--font); font-size: var(--fs-sm); line-height: 16.5px; letter-spacing: 0; }
.dg-cell.dg-cell-ctr { text-align: center; }
.dg-cell.num-col { text-align: right; font-family: var(--mono); font-variant-numeric: tabular-nums; }
.dg-cell.ip-col { font-family: var(--mono); }
.dg-cell.expanded { white-space: normal; word-break: break-all; max-width: 520px; }
.dg-cell.dg-hit { background: var(--warn-soft); }
.dg-cell.dg-hit-cur { box-shadow: inset 0 0 0 2px var(--warn); }
.dg-cell.dg-agg-sel { background: var(--ac-soft); box-shadow: inset 2px 0 0 var(--ac-hi); }
.dg-cell.dg-region { background: var(--info-soft); box-shadow: inset 0 0 0 1px var(--info-line); }
.dg-cell.dg-region-anchor { outline: 2px dashed var(--info-line); outline-offset: -2px; }
.dg-cell.pended { background: var(--warn-soft); box-shadow: inset 0 0 0 1px var(--warn-line); }
.dg-cell.dg-sem-g { color: var(--ok); }
.dg-cell.dg-sem-y { color: var(--warn); }
.dg-cell.dg-sem-r { color: var(--err); }
.dg-cell.dg-sem-b { color: var(--info); }
.dg-cell.dg-sem-n { color: var(--tx2); }
.dg-null { color: var(--tx2); opacity: .55; user-select: none; }
mark.dg-mark,
.dg-hl em,
.dg-hl mark {
  font-style: normal;
  background: var(--warn);
  color: var(--tx-on-strong);
  border-radius: 2px;
  padding: 0 1px;
}

/* ═══ 冻结前置列（勾选 46px + 序号 52px + 动态冻结业务列） ═══ */
.dg-tbl th.dg-chk,
.dg-tbl td.dg-chk {
  box-sizing: border-box;
  position: sticky;
  left: 0;
  width: 46px;
  min-width: 46px;
  text-align: center;
  z-index: 2;
  box-shadow: inset -1px 0 0 var(--line);
  vertical-align: middle;
}
.dg-tbl th.dg-chk { z-index: 4; background: var(--tbl-th); }
.dg-tbl td.dg-chk { background: var(--bg2); }
.dg-tbl .dg-chk .n-checkbox { vertical-align: middle; }

.dg-tbl th.dg-idx,
.dg-tbl td.dg-idx {
  box-sizing: border-box;
  position: sticky;
  left: 0;
  width: 52px;
  min-width: 52px;
  z-index: 2;
  box-shadow: inset -1px 0 0 var(--line);
  color: var(--tx2);
  text-align: right;
  padding-left: var(--sp-0);
  vertical-align: middle;
}
.dg-tbl.has-sel th.dg-idx,
.dg-tbl.has-sel td.dg-idx {
  left: 46px;
}
.dg-tbl th.dg-idx { z-index: 4; background: var(--tbl-th); }
.dg-tbl td.dg-idx { background: var(--bg2); }

.dg-tbl th.dg-col-frozen,
.dg-tbl td.dg-col-frozen {
  position: sticky;
  z-index: 3;
  box-shadow: inset -1px 0 0 var(--line-strong);
}
.dg-tbl th.dg-col-frozen { z-index: 4; background: var(--tbl-th); }
.dg-tbl td.dg-col-frozen { background: var(--bg1); }

.dg-tbl tbody tr:hover td.dg-chk,
.dg-tbl tbody tr:hover td.dg-idx,
.dg-tbl tbody tr:hover td.dg-col-frozen { background: var(--bg2); }
.dg-tbl tbody tr.sel td.dg-chk,
.dg-tbl tbody tr.sel td.dg-idx,
.dg-tbl tbody tr.sel td.dg-col-frozen,
.dg-tbl tbody tr.dg-row-focus td.dg-chk,
.dg-tbl tbody tr.dg-row-focus td.dg-idx,
.dg-tbl tbody tr.dg-row-focus td.dg-col-frozen { background: var(--ac-soft); }

.dg.is-hscrolled .dg-tbl th.dg-chk,
.dg.is-hscrolled .dg-tbl td.dg-chk,
.dg.is-hscrolled .dg-tbl th.dg-idx,
.dg.is-hscrolled .dg-tbl td.dg-idx,
.dg.is-hscrolled .dg-tbl th.dg-col-frozen,
.dg.is-hscrolled .dg-tbl td.dg-col-frozen {
  box-shadow: inset -1px 0 0 var(--line-strong), 8px 0 10px -6px rgba(15, 23, 42, .18);
}

/* ═══ 末列悬浮快捷按钮 & JSON 预览芯片 & doc 操作列 ═══ */
.dg:not(.dg-compact) .dg-tbl tbody tr > td:last-child { white-space: nowrap; }
.dg:not(.dg-compact) .dg-tbl tbody tr > td:last-child > * { display: inline-flex; vertical-align: middle; align-items: center; }

.dg-row-copy,
.dg-row-expand-float {
  position: absolute;
  top: 50%;
  transform: translateY(-50%);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 20px;
  height: 20px;
  padding: 0;
  border: 1px solid var(--line);
  border-radius: var(--r-xs);
  background: var(--bg1);
  color: var(--tx2);
  cursor: pointer;
  opacity: 0;
  pointer-events: none;
  transition: opacity 120ms ease-out, color var(--tr), border-color var(--tr);
}
.dg-row-copy { right: 3px; }
.dg-row-expand-float { right: 26px; }
.dg-tbl tbody tr:hover .dg-row-copy,
.dg-tbl tbody tr:hover .dg-row-expand-float {
  opacity: 1;
  pointer-events: auto;
}
.dg-row-copy:hover,
.dg-row-expand-float:hover {
  color: var(--ac-hi);
  border-color: var(--ac-line);
}

.dg-act {
  width: 1px;
  white-space: nowrap;
  position: relative;
}
.dg-act .btn {
  vertical-align: middle;
}
.dg-row-expand {
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.dg-idx-go {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 18px;
  height: 18px;
  padding: 0;
  margin-left: 5px;
  vertical-align: middle;
  border: 1px solid var(--line);
  border-radius: var(--r-xs);
  background: var(--bg1);
  color: var(--tx2);
  cursor: pointer;
  transition: color var(--tr), border-color var(--tr), background-color var(--tr);
}
.dg-idx-go:hover {
  color: var(--ac-hi);
  border-color: var(--ac-line);
  background: var(--ac-soft);
}

.dg-json-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  max-width: 100%;
  overflow: hidden;
  padding: 1px var(--sp-2);
  border: 1px solid var(--line);
  border-radius: 99px;
  background: var(--bg2);
  color: var(--tx1);
  font-size: var(--fs-xs);
  font-family: var(--mono);
  cursor: zoom-in;
  transition: border-color var(--tr), color var(--tr);
}
.dg-json-chip:hover {
  border-color: var(--ac-line);
  color: var(--ac-hi);
}
.dg-json-chip-p { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.dg-json-chip-n { color: var(--tx2); flex-shrink: 0; }

/* ═══ 转置表 ═══ */
.dg-transposed .dg-t-field,
.dg-transposed .dg-t-key {
  position: sticky;
  left: 0;
  z-index: 1;
  background: var(--bg2);
  box-shadow: inset -1px 0 0 var(--line);
  text-align: left;
}
.dg-transposed .dg-t-field { min-width: 140px; }
.dg-transposed .dg-t-key { min-width: 120px; max-width: 220px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.dg-transposed .dg-t-val { white-space: pre-wrap; word-break: break-word; max-width: 320px; vertical-align: top; }

/* ═══ 页脚状态栏与底部分页栏（无缝贴合，无缺角双线） ═══ */
.dg-status {
  display: flex;
  align-items: center;
  gap: var(--sp-3);
  padding: var(--sp-1h) var(--sp-2h);
  background: var(--bg1);
  border: 1px solid var(--line);
  border-top: 0;
  border-radius: 0 0 var(--r-m) var(--r-m);
  font-size: var(--fs-xs);
  color: var(--tx1);
  flex-wrap: wrap;
  row-gap: var(--sp-1);
}
.dg-status.has-pgr {
  border-radius: 0;
}
.dg-stat-seg {
  display: inline-flex;
  align-items: center;
  gap: var(--sp-2h);
  min-width: 0;
  white-space: nowrap;
}
.dg-stat-seg > .dg-stat-x { flex: none; }
.dg-stat-seg > .dg-stat-hint { min-width: 0; overflow: hidden; text-overflow: ellipsis; }
.dg-status > .dg-kbd-hint { margin-left: auto; }
.dg-status-fill { flex: 1 1 0; min-width: 0; height: 0; }
.dg-stat { font-family: var(--mono); font-variant-numeric: tabular-nums; }
.dg-stat-hint { color: var(--tx2); min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.dg-sel-badge { color: var(--tx1); }
.dg-sel-badge b { color: var(--ac-hi); }
.dg-stat-x {
  flex: none;
  padding: 1px var(--sp-2);
  font-size: var(--fs-xs);
  cursor: pointer;
  background: var(--bg2);
  color: var(--tx1);
  border: 1px solid var(--line);
  border-radius: var(--r-xs);
  transition: border-color var(--tr), color var(--tr), transform 120ms ease-out;
}
.dg-stat-x:hover { border-color: var(--ac-line); color: var(--ac-hi); }
.dg-stat-x:active { transform: scale(0.96); }
.dg-stat-x.danger { color: var(--err); }
.dg-stat-x.danger:hover { color: var(--err); border-color: var(--err); }
.dg-kbd-hint {
  font-size: var(--fs-xs);
  color: var(--tx2);
  background: var(--bg0);
  border: 1px solid var(--line);
  border-radius: var(--r-xs);
  padding: 1px var(--sp-1h);
  letter-spacing: .5px;
  flex-shrink: 0;
}

.dg-pgr {
  display: flex;
  justify-content: flex-end;
  align-items: center;
  gap: var(--sp-2h);
  padding: 5px var(--sp-2h);
  border: 1px solid var(--line);
  border-top: 0;
  border-radius: 0 0 var(--r-m) var(--r-m);
  background: var(--bg1);
}
.dg-pgr.dg-pgr-bare {
  padding: var(--sp-1h) 0 0;
  border: 0;
  border-top: 1px solid var(--line);
  border-radius: 0;
  background: transparent;
}
.dg-pgr-meta {
  font-size: var(--fs-xs);
  color: var(--tx2);
  margin-right: auto;
  font-variant-numeric: tabular-nums;
}

/* ═══ doc 档行内编辑与待提交弹窗 ═══ */
.dg-edit {
  width: 100%;
  padding: var(--sp-0) var(--sp-1h);
  font-size: var(--fs-sm);
  background: var(--bg0);
  border: 1px solid var(--ac-line);
  border-radius: var(--r-xs);
  color: var(--tx0);
  outline: none;
}
.dg-old {
  display: block;
  font-size: var(--fs-xs);
  color: var(--tx2);
  text-decoration: line-through;
}
.dg-pend-chip {
  display: inline-flex;
  align-items: center;
  gap: var(--sp-1);
  padding: var(--sp-0) var(--sp-2);
  border-radius: 99px;
  font-size: var(--fs-xs);
  color: var(--warn);
  background: var(--warn-soft);
  border: 1px solid var(--warn-line);
  cursor: pointer;
}
.dg-pend-chip:hover { border-color: var(--warn); }
.dg-pend-chip.committing { color: var(--tx2); background: var(--bg2); border-color: var(--line); cursor: default; }
.dg-pend-chip-n { font-weight: 650; }
.dg-pend-mini-commit {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  padding: var(--sp-0) var(--sp-2);
  border-radius: 99px;
  font-size: var(--fs-xs);
  font-weight: 600;
  color: var(--warn);
  background: var(--warn-soft);
  border: 1px solid var(--warn-line);
  cursor: pointer;
}
.dg-pend-mini-commit:hover { border-color: var(--warn); }
.dg-pend-mini-commit:disabled { opacity: .55; cursor: not-allowed; }
.dg-pend-pop { width: 360px; max-width: 94vw; }
.dg-pend-pop-hd { display: flex; align-items: center; gap: var(--sp-1h); font-size: var(--fs-sm); font-weight: 650; color: var(--tx1); padding: var(--sp-1) var(--sp-1h) var(--sp-2); border-bottom: 1px solid var(--line); }
.dg-pend-pop-n { color: var(--ac-hi); background: var(--ac-soft); border-radius: 99px; padding: 0 var(--sp-2); font-size: var(--fs-xs); }
.dg-pend-pop-id { margin-left: auto; font-size: var(--fs-xs); color: var(--tx2); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 150px; }
.dg-pend-pop-prog { font-size: var(--fs-sm); color: var(--tx2); padding: var(--sp-1) var(--sp-1h); }
.dg-pend-pop-list { display: flex; flex-direction: column; gap: var(--sp-1); padding: var(--sp-1) var(--sp-1h); }
.dg-pend-pop-item { display: flex; align-items: center; gap: var(--sp-2); padding: var(--sp-1) var(--sp-2); border: 1px solid var(--line); border-radius: var(--r-s); background: var(--bg1); font-size: var(--fs-xs); }
.dg-pend-pop-fld { color: var(--tx0); font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 45%; }
.dg-pend-pop-vals { display: inline-flex; align-items: center; gap: var(--sp-1); color: var(--ac-hi); min-width: 0; overflow: hidden; }
.dg-pend-pop-vals s { color: var(--err); opacity: .75; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 100px; }
.dg-pend-pop-arr { color: var(--tx2); }
.dg-pend-pop-undo { margin-left: auto; border: 0; background: transparent; color: var(--tx2); cursor: pointer; font-size: var(--fs-xs); font-family: inherit; padding: 0 var(--sp-1); }
.dg-pend-pop-undo:hover { color: var(--err); }
.dg-pend-pop-more { font-size: var(--fs-xs); color: var(--tx2); padding: 0 var(--sp-2); }
.dg-pend-pop-foot { display: flex; align-items: center; gap: var(--sp-1); padding: var(--sp-1) var(--sp-1h) var(--sp-1h); border-top: 1px solid var(--line); background: var(--bg2); }
.dg-pend-pop-sp { flex: 1; }

.dg-d-meta { font-size: var(--fs-xs); color: var(--tx2); padding: var(--sp-1h) var(--sp-2); margin-bottom: var(--sp-2); background: var(--bg2); border-radius: var(--r-s); }
.dg-pv-list { display: flex; flex-direction: column; gap: var(--sp-3); max-height: 400px; overflow-y: auto; }
.dg-pv-item { border: 1px solid var(--line); border-radius: var(--r-m); padding: var(--sp-2) var(--sp-2h); }
.dg-pv-id { font-size: var(--fs-xs); color: var(--tx2); margin-bottom: var(--sp-1h); }
.dg-pv-row { display: flex; align-items: center; gap: var(--sp-2); padding: 3px 0; font-size: var(--fs-sm); }
.dg-pv-field { color: var(--ac-hi); min-width: 120px; }
.dg-pv-old { color: var(--err); text-decoration: line-through; max-width: 180px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.dg-pv-new { color: var(--ok); max-width: 180px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.dg-pv-row.pv-failed { background: var(--err-soft); border-radius: var(--r-s); }
.dg-pv-fail-tag { margin-left: var(--sp-1h); font-size: var(--fs-2xs); color: var(--err); border: 1px solid var(--err); border-radius: 99px; padding: 0 5px; }

/* ═══ DBX 级交互视觉：直达按钮、行详情页脚、二维活动格、表头内联列筛行、底部值检视器、双行差异对比 ═══ */
.dg-dbx-btn.on {
  color: var(--ac-hi);
  background: var(--ac-soft);
  border-color: var(--ac-line);
}
.dg-dbx-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 15px;
  height: 15px;
  padding: 0 var(--sp-1);
  border-radius: 99px;
  background: var(--ac);
  color: #fff;
  font-size: var(--fs-2xs);
  font-weight: 650;
  line-height: 1;
}
.dg-rdw-foot {
  display: flex;
  align-items: center;
  gap: var(--sp-1h);
  flex-wrap: wrap;
}
.dg-cell.dg-cell-active {
  box-shadow: inset 0 0 0 1.5px var(--ac);
  background: color-mix(in srgb, var(--ac) 8%, transparent);
}
.dg-filter-row th {
  padding: var(--sp-0) var(--sp-1);
  background: var(--bg2);
  border-bottom: 1px solid var(--line-strong);
  vertical-align: middle;
}
.dg-frow-blank { text-align: center; }
.dg-frow-clr {
  border: 0; background: transparent; color: var(--tx2); cursor: pointer;
  font-size: var(--fs-2xs); padding: 0 var(--sp-0); line-height: 1;
}
.dg-frow-clr:hover { color: var(--err); }
.dg-frow-cell.active { background: var(--ac-soft); }
.dg-frow-cell :deep(.dg-frow-inp) {
  width: 100%; height: 22px; padding: 0 var(--sp-1);
  font-size: var(--fs-2xs); border: 1px solid var(--line); border-radius: var(--r-xs);
  background: var(--bg0); color: var(--tx0);
}
.dg-frow-cell :deep(.dg-frow-inp:focus) { border-color: var(--ac-line); outline: none; }

.dg-inspector {
  border: 1px solid var(--line); border-top: 1px solid var(--line-strong);
  background: var(--bg1); display: flex; flex-direction: column;
}
.dg-ins-hd {
  display: flex; align-items: center; gap: var(--sp-1h); flex-wrap: wrap;
  padding: var(--sp-1) var(--sp-2h); border-bottom: 1px solid var(--line);
  background: var(--bg2); font-size: var(--fs-xs);
}
.dg-ins-coord {
  padding: 0 var(--sp-1); border-radius: var(--r-xs);
  background: var(--ac-soft); color: var(--ac-hi); font-size: var(--fs-2xs); font-weight: 600;
}
.dg-ins-col { color: var(--tx0); font-size: var(--fs-xs); }
.dg-ins-meta { color: var(--tx2); font-size: var(--fs-2xs); }
.dg-ins-sp { flex: 1 1 auto; }
.dg-ins-body { max-height: 168px; padding: var(--sp-2) var(--sp-2h); background: var(--bg0); }
.dg-ins-pre { margin: 0; font-size: var(--fs-xs); line-height: 1.5; white-space: pre-wrap; word-break: break-word; color: var(--tx0); }

.dg-cell-coord { color: var(--ac-hi); font-weight: 600; }
.dg-cell-preview { max-width: 280px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.dg-stat-ac { color: var(--ac-hi); border-color: var(--ac-line); display: inline-flex; align-items: center; gap: var(--sp-0); }

.dg-diff-shell { display: flex; flex-direction: column; max-height: 82vh; background: var(--bg1); color: var(--tx0); }
.dg-diff-hd {
  display: flex; align-items: center; gap: var(--sp-2); flex-wrap: wrap;
  padding: var(--sp-3) var(--sp-4); border-bottom: 1px solid var(--line); background: var(--bg1);
}
.dg-diff-title { display: inline-flex; align-items: center; gap: var(--sp-1h); font-size: var(--fs-md); font-weight: 650; color: var(--tx0); }
.dg-diff-counts { font-size: var(--fs-2xs); color: var(--tx2); }
.dg-diff-acts { margin-left: auto; display: flex; align-items: center; gap: var(--sp-1h); }
.dg-diff-body { padding: var(--sp-2h) var(--sp-4) var(--sp-4); display: flex; flex-direction: column; gap: var(--sp-1); }
.dg-diff-grid { display: grid; grid-template-columns: minmax(120px, 160px) minmax(0, 1fr) minmax(0, 1fr) 68px; gap: var(--sp-2); align-items: start; padding: var(--sp-1h) var(--sp-2); border-radius: var(--r-s); font-size: var(--fs-xs); }
.dg-diff-head { background: var(--bg2); color: var(--tx2); font-weight: 600; position: sticky; top: 0; z-index: 1; }
.dg-diff-row { border: 1px solid var(--line); background: var(--bg0); }
.dg-diff-row.st-changed { border-color: var(--warn-line); background: var(--warn-soft); }
.dg-diff-row.st-onlyA { border-color: var(--err-line); background: var(--err-soft); }
.dg-diff-row.st-onlyB { border-color: var(--ok-line); background: var(--ok-soft); }
.dg-diff-k { color: var(--tx0); font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.dg-diff-v { color: var(--tx1); word-break: break-word; max-height: 76px; overflow: hidden; }

@media (prefers-reduced-motion: reduce) {
  .dg-fmode, .dg-filtered-clear, .dg-tr-off, .dg-backtop, .dg-tbl th, .dg-sort-i,
  .dg-funnel, .dg-rs, .dg-tbl tbody tr, .dg-row-copy, .dg-row-expand-float,
  .dg-idx-go, .dg-json-chip, .dg-stat-x {
    transition: none;
  }
  .dg-col-flash { animation: none; }
}
</style>
