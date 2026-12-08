<template>
  <section class="cm" :class="{ 'cm-closed': !open, 'cm-page': pageMode, 'cm-split': splitMode }" aria-label="云 ES 实例与云监控">
    <header class="cm-hd">
      <div v-if="!pageMode" class="cm-tt">
        <span class="cm-ic" aria-hidden="true"><Cloud :size="15" /></span>
        <div class="cm-tt-tx">
          <b>云监控</b>
          <span class="cm-sub">实例匹配 · 云侧原生指标</span>
        </div>
        <span v-if="inventory" class="cm-sum">
          <b>{{ inventory.totalInstances }}</b> 实例
          <em>·</em>
          <b class="cm-linked">{{ inventory.linkedInstances }}</b> 已接入连接
        </span>
      </div>
      <div class="cm-acts">
        <span v-if="chartStamp" class="cm-live-stamp" v-tip="auto ? '云监控最小采样周期 60 秒，自动刷新' : '已暂停会自动刷新'" :class="{ paused: !auto }">
          <Activity :size="11" :class="{ pulse: auto }" />{{ auto ? '实时' : '已暂停' }} · {{ chartStamp }}
        </span>
        <button class="btn ghost sm cm-icon-btn" type="button" :aria-pressed="auto" :aria-label="auto ? '暂停云监控刷新' : '恢复云监控刷新'"
          v-tip="auto ? '暂停云监控刷新' : '恢复云监控刷新'" @click="auto = !auto">
          <Pause v-if="auto" :size="13" /><Play v-else :size="13" />
        </button>
        <button class="btn ghost sm cm-icon-btn" type="button" :disabled="loading || store.serverOnly" :aria-label="loading ? '同步中' : '刷新云实例'"
          v-tip="store.serverOnly ? '服务端专属' : refreshTip" @click="refresh">
          <RefreshCw :size="13" :class="{ spin: loading }" />
        </button>
        <button v-if="!pageMode" class="btn ghost sm cm-icon-btn" type="button" :aria-expanded="open" :aria-label="open ? '收起云监控' : '展开云监控'"
          v-tip="open ? '收起云监控' : '展开云监控'" @click="open = !open">
          <ChevronDown :size="14" class="cm-chev" :class="{ open }" />
        </button>
      </div>
    </header>

    <div v-if="open" class="cm-body">
      <div v-if="store.serverOnly" class="cm-boundary">
        <CloudOff :size="18" />
        <div>
          <b>云监控需要服务端模式</b>
          <p>阿里云 / 腾讯云官方 SDK 与 AK/SK 只在服务端运行；浏览器与演示站不伪造云数据。</p>
        </div>
      </div>

      <div v-else class="cm-live">
        <div v-if="loading && !inventory" class="cm-skeleton">
          <SkeletonBox v-for="i in 3" :key="i" :height="76" round />
        </div>

        <EmptyState v-else-if="error && !inventory" :icon="CloudOff" text="云实例读取失败" :hint="error"
          action-text="重试" @action="refresh" compact />

        <template v-else-if="inventory">
          <div class="cm-split-body" :class="{ split: splitMode }">
          <!-- 页面形态：实例横条（不占左侧一整列，避免大屏留出整列空白），
               与官方控制台一致——实例选择在顶部，下面是 KPI + 分组图表全宽栅格。 -->
          <div v-if="splitMode" class="cm-rail-strip" role="listbox" aria-label="云实例">
            <button v-for="i in railInstances" :key="keyOf(i)" type="button" class="cm-rail-chip"
              role="option" :aria-selected="selectedKey === keyOf(i)"
              :class="{ sel: selectedKey === keyOf(i), active: i.link?.connId === activeTarget }"
              v-tip="`${i.provider === 'aliyun' ? '阿里云' : '腾讯云'} · ${i.region || '—'} · ${i.nodeCount != null ? i.nodeCount + ' 节点' : '—'}${i.link ? ' · 已接入连接' : ''}`"
              @click="store.select(i)">
              <i class="cm-dot" :class="statusTone(i)" aria-hidden="true" />
              <span class="cm-rail-nm">{{ i.name }}</span>
              <span class="cm-rail-pv">{{ i.provider === 'aliyun' ? '阿' : '腾' }}</span>
              <em v-if="i.link" class="cm-rail-link" :class="{ live: i.link.connId === activeTarget }"><Link2 :size="10" /></em>
            </button>
            <div v-if="!railInstances.length" class="cm-rail-empty">当前厂商没有云实例</div>
          </div>
          <div class="cm-main">
          <!-- 实例导航已由左栏承担：split 模式不再重复铺厂商实例块，避免「未发现实例」空壳 -->
          <template v-if="!splitMode">
          <div v-for="p in shownProviders" :key="p.id" class="cm-provider" :style="{ '--cm-accent': accentOf(p.id) }">
            <div class="cm-provider-hd">
              <span class="cm-provider-mark" aria-hidden="true">{{ p.id === 'aliyun' ? '阿' : '腾' }}</span>
              <b>{{ p.label }}</b>
              <span class="cm-provider-regions">{{ (p.regions || []).join(' / ') }}</span>
              <StatusPill v-if="p.stale" tone="y" label="陈旧" v-tip="'本次同步失败，显示上次成功快照'" />
              <StatusPill v-else-if="p.ok === false && p.error" tone="r" label="失败" v-tip="p.error" />
              <span class="cm-provider-count">{{ (p.instances || []).length }} 实例</span>
            </div>

            <div v-if="!p.configured || !p.enabled" class="cm-unconfigured">
              <CloudOff :size="15" />
              <span>{{ p.hint || '未启用' }}</span>
            </div>
            <div v-else-if="p.error && !(p.instances || []).length" class="cm-unconfigured err">
              <AlertTriangle :size="15" />
              <span>{{ p.error }}</span>
              <button v-if="(p.warnings || []).length" class="btn ghost sm" type="button" v-tip="(p.warnings || []).join('；')">告警明细</button>
            </div>
            <div v-else-if="(p.instances || []).length && !splitMode" class="cm-inst-grid" role="listbox" :aria-label="p.label + ' 实例'">
              <div v-for="i in p.instances" :key="i.instanceId" class="cm-inst" role="option"
                :aria-selected="selectedKey === keyOf(i)" :tabindex="0"
                :class="{ sel: selectedKey === keyOf(i), matched: !!i.link, active: i.link?.connId === activeTarget }"
                @click="store.select(i)" @keydown.enter.prevent="store.select(i)" @keydown.space.prevent="store.select(i)">
                <div class="cm-inst-top">
                  <span class="cm-dot" :class="statusTone(i)" aria-hidden="true" />
                  <b class="cm-inst-name" v-tip="i.name">{{ i.name }}</b>
                  <span class="cm-inst-ver">{{ i.version || '—' }}</span>
                </div>
                <div class="cm-inst-meta">
                  <span>{{ i.region || '—' }}</span>
                  <span>{{ i.nodeCount != null ? i.nodeCount + ' 节点' : '—' }}</span>
                  <span class="cm-inst-status">{{ i.statusText || i.status || '未知' }}</span>
                </div>
                <div class="cm-inst-link">
                  <template v-if="i.link">
                    <span class="cm-link-chip" :class="{ live: i.link.connId === activeTarget }">
                      <Link2 :size="11" />
                      {{ i.link.connId === activeTarget ? '正在观测' : i.link.connName }}
                    </span>
                    <span class="cm-link-by">{{ matchLabel(i.link.matchedBy) }}</span>
                    <button v-if="i.link.connId !== activeTarget" class="btn ghost sm cm-mini-btn" type="button"
                      v-tip="'切换大屏到该连接'" @click.stop="emit('switch-conn', i.link!.connId, i.link!.connName)">切到连接</button>
                  </template>
                  <template v-else>
                    <span class="cm-link-none"><Unlink :size="11" /> 未接入连接</span>
                    <button v-if="i.endpoint" class="btn ghost sm cm-mini-btn" type="button" v-tip="i.endpoint"
                      @click.stop="copyEndpoint(i.endpoint)">复制地址</button>
                  </template>
                </div>
              </div>
            </div>
            <div v-else class="cm-unconfigured">
              <Info :size="15" />
              <span>已配置，当前地域未发现实例</span>
            </div>
            <div v-if="(p.warnings || []).length" class="cm-warn-line" v-tip="(p.warnings || []).join('；')">
              <AlertTriangle :size="12" /> 部分地域查询失败（{{ (p.warnings || []).length }}）
            </div>
          </div>
          </template>
          <EmptyState v-if="!splitMode && !selected && !loading" compact :icon="Cloud" text="选择上方云实例查看指标"
            hint="云实例按连接匹配；匹配后可切到该连接继续用大屏观测" class="cm-pick-hint" />
          <div v-if="selected" class="cm-detail">
          <div class="cm-detail-hd">
            <div class="cm-detail-tt">
              <span class="cm-detail-mark" :style="{ '--cm-accent': accentOf(selected.provider) }">{{ selected.provider === 'aliyun' ? '阿' : '腾' }}</span>
              <b v-tip="selected.name">{{ selected.name }}</b>
              <StatusPill :tone="statusTone(selected)" :label="selected.statusText || selected.status || '未知'" />
              <StatusPill v-if="detail?.health" :tone="healthTone(detail.health)" :label="detail.health" />
              <span class="cm-detail-id mono" v-tip="selected.instanceId">{{ selected.instanceId }}</span>
            </div>
            <div class="cm-detail-acts">
              <template v-if="selected.link">
                <span class="cm-link-strong"><Link2 :size="12" /> {{ selected.link.connName }}</span>
                <button v-if="selected.link.connId !== activeTarget" class="btn sm" type="button" @click="emit('switch-conn', selected.link!.connId, selected.link!.connName)">
                  切到此连接
                </button>
                <button v-else class="btn ghost sm" type="button" v-tip="'切到实时大屏，用这条连接看集群自身指标'"
                  @click="openLive(selected.link!.connId, selected.link!.connName)">在实时大屏查看</button>
                <button class="btn ghost sm" type="button" :disabled="!localHitNodes.length"
                  v-tip="localHitNodes.length ? '把本页节点视图过滤到该实例节点' : '本地连接节点尚未匹配到云侧节点名'"
                  @click="toggleNodeFilter">{{ filterActive ? '清除节点过滤' : '只看该实例节点' }}</button>
              </template>
              <template v-else>
                <span class="cm-link-none"><Unlink :size="12" /> 未接入连接</span>
                <button v-if="selected.endpoint" class="btn ghost sm" type="button" @click="copyEndpoint(selected.endpoint)">复制连接地址</button>
              </template>
              <button v-if="pageMode" class="btn ghost sm" type="button" v-tip="'携带该云实例跳入 MCP 工具台执行 cloud:insights 诊断'"
                @click="openCloudInMcp">MCP 诊断</button>
              <a class="btn ghost sm" :href="consoleHref" target="_blank" rel="noopener noreferrer"
                v-tip="'打开云控制台；可先复制实例 ID 搜索'">云控制台 <ExternalLink :size="11" /></a>
              <button class="btn ghost sm" type="button" @click="copyText(selected.instanceId)">复制实例 ID</button>
              <a v-if="kibanaHref" class="btn ghost sm" :href="kibanaHref" target="_blank" rel="noopener noreferrer">打开 Kibana <ExternalLink :size="11" /></a>
            </div>
          </div>

          <div class="cm-detail-meta">
            <span><Server :size="12" /> {{ selected.region || '—' }}</span>
            <span><Boxes :size="12" /> {{ selected.nodeCount != null ? selected.nodeCount + ' 节点' : '—' }}</span>
            <span v-if="selected.endpoint" class="mono" v-tip="'云侧端点'">{{ selected.endpoint }}</span>
            <span v-if="selected.paymentType">{{ selected.paymentType }}</span>
            <span v-if="selected.appId">AppID {{ selected.appId }}</span>
            <span v-if="detail?.message" class="cm-detail-note" v-tip="detail.message"><AlertTriangle :size="12" /> 云侧部分快照不可用</span>
          </div>

          <!-- 官方控制台同款 KPI 数字条：节点数 / 索引数 / 分片数 / 主分片 / 文档数 / 写入速率 …
               取自同一批真实时序的最新点（不另造数字），点卡即切到对应指标组与图表。 -->
          <div v-if="kpiCards.length" class="cm-kpis" role="list" aria-label="云侧关键指标">
            <button v-for="k in kpiCards" :key="k.key" type="button" class="cm-kpi" role="listitem"
              :class="{ active: metricView === k.group }"
              v-tip="`${k.label} · ${k.metric}${k.at ? ' · ' + fmtTime(k.at) : ''}`"
              @click="focusKpi(k)">
              <span class="cm-kpi-k">{{ k.label }}</span>
              <b class="cm-kpi-v" :class="k.tone">{{ k.text }}</b>
              <span v-if="k.sub" class="cm-kpi-s">{{ k.sub }}</span>
              <svg v-if="k.spark" class="cm-kpi-spark" viewBox="0 0 84 18" preserveAspectRatio="none"
                aria-hidden="true" focusable="false"><path :d="k.spark" /></svg>
            </button>
          </div>

          <div v-if="alarms || alarmsLoading || alarmsError" class="cm-alarms" :class="{ alert: alarmActiveCount > 0 }">
            <div class="cm-alarms-hd">
              <span class="cm-alarms-title"><BellRing :size="13" /> 云告警</span>
              <span v-if="alarms" class="cm-alarms-sum">
                <b v-if="alarmActiveCount" class="cm-alarms-active">{{ alarmActiveCount }} 活跃</b>
                <span v-else class="cm-alarms-ok">当前无告警</span>
                <em>{{ (alarms.rules || []).length }} 条规则</em>
              </span>
              <StatusPill v-if="alarms?.warnings?.length" tone="y" label="限制" v-tip="(alarms?.warnings || []).join('；')" />
              <span v-if="alarmUpdatedAt" class="cm-alarms-stamp">更新 {{ fmtTime(alarmUpdatedAt) }}</span>
              <span class="cm-alarms-spacer" />
              <span class="seg cm-seg cm-alarms-range" role="group" aria-label="云告警时间窗">
                <button v-for="h in ALARM_HOURS" :key="h.v" type="button" :class="{ on: Number(alarmHours) === h.v }"
                  :aria-pressed="Number(alarmHours) === h.v" @click="store.setAlarmHours(h.v)">{{ h.label }}</button>
              </span>
              <button class="btn ghost sm cm-mini-btn" type="button" :disabled="alarmsLoading" v-tip="'刷新云告警'"
                aria-label="刷新云告警" @click="store.loadAlarms(true)"><RefreshCw :size="12" :class="{ spin: alarmsLoading }" /></button>
              <a class="btn ghost sm cm-mini-btn" :href="alarmHref" target="_blank" rel="noopener noreferrer"
                v-tip="'打开云监控告警控制台'">云控制台 <ExternalLink :size="11" /></a>
            </div>
            <div v-if="alarmsLoading && !alarms" class="cm-alarms-load"><SkeletonBox :height="16" round /></div>
            <div v-else-if="alarmsError" class="cm-alarms-err"><AlertTriangle :size="12" /> {{ alarmsError }}</div>
            <template v-else-if="alarms">
              <div v-if="alarmActiveCount" class="cm-alarms-active-list">
                <div v-for="e in alarms.active" :key="'a' + (e.id || e.ruleId) + String(e.startMs)"
                  class="cm-alarm-row">
                  <i class="cm-alarm-dot" :class="alarmTone(e.level)" aria-hidden="true" />
                  <b class="cm-alarm-name">{{ e.ruleName || e.metric || '云告警' }}</b>
                  <span class="cm-alarm-meta">{{ e.metricLabel || e.metric || '' }}<template v-if="e.content"> · {{ e.content }}</template></span>
                  <span v-if="e.startMs" class="cm-alarm-time">{{ fmtTime(e.startMs) }}</span>
                </div>
              </div>
              <div v-else class="cm-alarms-empty">
                当前时间窗无触发 · {{ (alarms.rules || []).length }} 条规则在值守
                <span v-if="alarms.warnings?.length" class="cm-alarms-note" v-tip="alarms.warnings.join('；')">（含接口限制）</span>
              </div>
              <div v-if="(alarms.rules || []).length" class="cm-alarm-rules">
                <span v-for="r in alarms.rules" :key="r.id" class="cm-alarm-rule"
                  :class="{ off: r.enabled === false }" v-tip="ruleTip(r)">
                  <i class="cm-alarm-dot" :class="alarmTone(r.level || r.state)" aria-hidden="true" />
                  <span class="cm-alarm-rule-name">{{ r.name || r.metric || r.id }}</span>
                  <em v-if="ruleCondition(r)" class="cm-alarm-cond">{{ ruleCondition(r) }}</em>
                  <StatusPill v-if="r.state" :tone="r.state === 'ALARM' ? 'r' : 'g'" :label="r.state" />
                </span>
              </div>
              <div v-if="alarmHistoryRows.length" class="cm-alarm-hist">
                <div class="cm-alarm-hist-hd">
                  <span>最近告警 · {{ filteredAlarmHistoryRows.length }} / {{ alarmHistoryRows.length }} 条</span>
                  <div v-if="alarmHistoryShown" class="facet-bar" role="group" aria-label="告警级别快筛">
                    <button type="button" class="facet-chip" :class="{ on: alarmLevelFilter === 'all' }" @click="alarmLevelFilter = 'all'">全部</button>
                    <button type="button" class="facet-chip err" :class="{ on: alarmLevelFilter === 'err' }" @click="alarmLevelFilter = alarmLevelFilter === 'err' ? 'all' : 'err'">严重</button>
                    <button type="button" class="facet-chip warn" :class="{ on: alarmLevelFilter === 'warn' }" @click="alarmLevelFilter = alarmLevelFilter === 'warn' ? 'all' : 'warn'">警告</button>
                  </div>
                  <button class="btn ghost sm cm-mini-btn" type="button" @click="alarmHistoryShown = !alarmHistoryShown">
                    {{ alarmHistoryShown ? '收起' : '展开' }}
                  </button>
                </div>
                <template v-if="alarmHistoryShown">
                  <div v-for="e in filteredAlarmHistoryRows" :key="'h' + (e.id || e.ruleId) + String(e.startMs)"
                    class="cm-alarm-row">
                    <i class="cm-alarm-dot" :class="alarmTone(e.level)" aria-hidden="true" />
                    <b class="cm-alarm-name">{{ e.ruleName || e.metric || '云告警' }}</b>
                    <span class="cm-alarm-meta">{{ e.content || e.metricLabel || '' }}</span>
                    <span v-if="e.startMs || e.lastMs" class="cm-alarm-time">{{ fmtTime(e.lastMs || e.startMs!) }}</span>
                  </div>
                </template>
              </div>
            </template>
          </div>

          <div v-if="detailLoading && !detail" class="cm-skeleton">
            <SkeletonBox :height="120" round />
            <SkeletonBox :height="120" round />
          </div>
          <EmptyState v-else-if="detailError" :icon="CloudOff" text="实例详情读取失败" :hint="detailError" compact />

          <template v-else-if="detail">
            <div v-if="detail.nodes?.length" class="cm-nodes">
              <div class="cm-nodes-hd">
                <span class="sec-t">云侧节点快照</span>
                <span class="cm-nodes-sum">{{ detail.nodes.length }} 节点 · 点击节点定位本地视图</span>
              </div>
              <div class="cm-node-grid">
                <button v-for="n in detail.nodes" :key="n.name || n.ip || ''" type="button" class="cm-node"
                  :class="{ hit: localHitSet.has(nodeLabel(n)), focused: store.selectedNode === nodeLabel(n) }"
                  :disabled="!localHitSet.has(nodeLabel(n))"
                  v-tip="localHitSet.has(nodeLabel(n)) ? '定位本地节点卡' : '本地连接未匹配到该节点名'"
                  @click="focusNode(n)">
                  <span class="cm-node-name" v-tip="n.name || n.ip || ''">{{ n.name || n.ip }}</span>
                  <span class="cm-node-role">{{ n.role || '—' }}<template v-if="n.zone"> · {{ n.zone }}</template></span>
                  <span class="cm-node-metrics">
                    <em>CPU {{ pct(n.cpuPct) }}</em>
                    <em>Heap {{ pct(n.heapPct) }}</em>
                    <em>Disk {{ pct(n.diskPct) }}</em>
                  </span>
                  <StatusPill v-if="n.health" :tone="healthTone(n.health)" :label="n.health" />
                </button>
              </div>
            </div>

            <!-- 扩展观测：控制台「集群监控」之外的只读面（索引/分片恢复/运维事件/日志/诊断/E-Mon）。
                 每个面各自报告真实状态——接口存在不等于这台实例可用，不把「不可用」写成「无数据」。 -->
            <div v-if="insights || insightsLoading || insightsError" class="cm-insights">
              <div class="cm-insights-hd">
                <button class="cm-insights-toggle" type="button" :aria-expanded="insightsOpen"
                  :aria-label="insightsOpen ? '收起扩展观测' : '展开扩展观测'"
                  v-tip="insightsOpen ? '收起扩展观测' : '展开扩展观测'" @click="insightsOpen = !insightsOpen">
                  <ChevronDown :size="13" class="cm-chev" :class="{ open: insightsOpen }" />
                  <Layers :size="13" /> 扩展观测
                </button>
                <span v-if="insights" class="cm-insights-sum">{{ insightSummary }}</span>
                <StatusPill v-if="insights?.warnings?.length" tone="y" label="限制" v-tip="insights.warnings.join('；')" />
                <span class="cm-alarms-spacer" />
                <button class="btn ghost sm cm-mini-btn" type="button" :disabled="insightsLoading"
                  v-tip="'刷新扩展观测面'" aria-label="刷新扩展观测" @click="store.loadInsights(true)">
                  <RefreshCw :size="12" :class="{ spin: insightsLoading }" />
                </button>
              </div>
              <div v-if="!insightsOpen" class="cm-insights-folded">
                <span v-for="s in (insights?.sections || []).slice(0, 4)" :key="'fold' + s.key"
                  class="cm-insights-folded-chip">{{ s.label }} {{ insightCount(s) }}</span>
              </div>
              <template v-if="insightsOpen">
              <div v-if="insightsLoading && !insights" class="cm-insights-load"><SkeletonBox :height="16" round /></div>
              <div v-else-if="insightsError" class="cm-alarms-err"><AlertTriangle :size="12" /> {{ insightsError }}</div>
              <template v-else-if="insights">
                <div class="cm-insight-tabs" role="tablist" aria-label="扩展观测数据面">
                  <button v-for="s in insights.sections" :key="s.key" type="button" role="tab"
                    class="cm-insight-tab" :class="{ on: insightView === s.key }"
                    :aria-selected="insightView === s.key" @click="insightView = s.key">
                    {{ s.label }}
                    <em class="cm-insight-n" :class="'st-' + s.state">{{ insightCount(s) }}</em>
                  </button>
                </div>
                <div v-if="activeInsight" class="cm-insight-body">
                  <p v-if="activeInsight.note" class="cm-insight-note"
                    :class="{ warn: activeInsight.state === 'unavailable' }">{{ activeInsight.note }}</p>
                  <DataGrid
                    v-if="insightColumns.length"
                    :key="'ins-' + activeInsight.key"
                    table-bar
                    view-seg
                    row-drawer
                    selectable
                    table-class="cm-insight-tbl"
                    :storage-key="'cm:ins:' + activeInsight.key"
                    :columns="insightColumns"
                    :rows="insightDgRows"
                    :export-cell="insightExportCell"
                    export-name="cloud-insights"
                    searchable
                    sortable
                    :page-size="20"
                    max-height="420px"
                    dense
                    zebra
                    search-placeholder="筛选本面（索引名 / 状态 / 大小 …）"
                    empty-text="本面暂无可展示行"
                  >
                    <template #cell-name="{ value }">
                      <a
                        v-if="activeInsight.key === 'indices' && value && value !== '—'"
                        class="cm-idx-link mono"
                        :href="'#/indices?idx=' + encodeURIComponent(String(value))"
                        v-tip="'在索引工作区查看：' + value"
                      >{{ value }}</a>
                      <span v-else class="mono">{{ value ?? '—' }}</span>
                    </template>
                    <template #cell-health="{ value }">
                      <StatusPill v-if="value && value !== '—'" :tone="healthTone(String(value))" :label="String(value)" />
                      <span v-else class="mono">—</span>
                    </template>
                    <template #cell-managedStatus="{ value }">
                      <StatusPill v-if="value && value !== '—'" :tone="insightStatusTone(String(value))" :label="String(value)" />
                      <span v-else class="mono">—</span>
                    </template>
                    <template #cell-status="{ value }">
                      <StatusPill v-if="value && value !== '—'" :tone="insightStatusTone(String(value))" :label="String(value)" />
                      <span v-else class="mono">—</span>
                    </template>
                    <template #cell-state="{ value }">
                      <StatusPill v-if="value && value !== '—'" :tone="insightStatusTone(String(value))" :label="String(value)" />
                      <span v-else class="mono">—</span>
                    </template>
                    <template #cell-size="{ value }"><span class="mono">{{ fmtInsightBytes(value) }}</span></template>
                    <template #cell-diskUsedInBytes="{ value }"><span class="mono">{{ fmtInsightBytes(value) }}</span></template>
                    <template #cell-indexStorage="{ value }"><span class="mono">{{ fmtInsightBytes(value) }}</span></template>
                    <template #cell-createTime="{ value }">
                      <TimeCell v-if="value && value !== '—'" :ts="value as any" abs />
                      <span v-else class="mono">—</span>
                    </template>
                    <template #cell-finishTime="{ value }">
                      <TimeCell v-if="value && value !== '—'" :ts="value as any" abs />
                      <span v-else class="mono">—</span>
                    </template>
                    <template #cell-startTime="{ value }">
                      <TimeCell v-if="value && value !== '—'" :ts="value as any" abs />
                      <span v-else class="mono">—</span>
                    </template>
                    <template #cell-endTime="{ value }">
                      <TimeCell v-if="value && value !== '—'" :ts="value as any" abs />
                      <span v-else class="mono">—</span>
                    </template>
                    <template #cell-timestamp="{ value }">
                      <TimeCell v-if="value && value !== '—'" :ts="value as any" abs />
                      <span v-else class="mono">—</span>
                    </template>
                  </DataGrid>
                  <div v-if="insightHasRemoteMore" class="cm-insight-more">
                    <span>{{ insightRemoteMoreText }}</span>
                    <button class="btn ghost sm" type="button" :disabled="insightMoreLoading"
                      @click="showMoreInsight">{{ insightMoreLoading ? '加载中…' : '加载更多远端行' }}</button>
                  </div>
                </div>
              </template>
              </template>
            </div>

            <div class="cm-chart-bar">
              <span class="seg cm-seg" role="group" aria-label="云监控时间窗">
                <button v-for="r in RANGES" :key="r.h" type="button" :class="{ on: Number(rangeHours) === r.h }"
                  :aria-pressed="Number(rangeHours) === r.h" @click="store.setRange(r.h)">{{ r.label }}</button>
              </span>
              <span v-if="curatedGroups.length > 1" class="cm-group-pick">
                <span class="cm-filter-label">分组</span>
                <n-select :value="metricView" size="small" class="cm-group-sel" :options="groupSelectOptions"
                  aria-label="云监控指标分组" @update:value="v => switchGroup(String(v))" />
              </span>
              <span class="seg cm-seg" role="group" aria-label="云监控聚合">
                <button v-for="s in statChoices" :key="s.v" type="button" :class="{ on: stat === s.v }"
                  :aria-pressed="stat === s.v" @click="store.setStat(s.v)">{{ s.label }}</button>
              </span>
              <span class="cm-filter-label">采样</span>
              <n-select :value="Number(period) || 0" size="small" class="cm-period-sel" :options="PERIOD_OPTIONS"
                aria-label="云监控采样周期" @update:value="v => store.setPeriod(Number(v) || 0)" />
              <span v-if="nodeOptions.length > 1" class="cm-filter-label">节点</span>
              <n-select v-if="nodeOptions.length > 1" v-model:value="store.selectedNode" size="small" class="cm-node-sel"
                :options="nodeSelectOptions" aria-label="云监控节点" />
              <n-checkbox v-if="selected?.link" v-model:checked="store.compareLocal" size="small" class="cm-compare">对照本地</n-checkbox>
              <span v-if="compareStateText" class="cm-compare-state" :class="{ err: !!store.localError, loading: store.localLoading }"
                v-tip="compareTip">{{ compareStateText }}</span>
              <button class="btn ghost sm cm-catalog-toggle" type="button" :aria-expanded="showCatalog"
                @click="showCatalog = !showCatalog">
                <ListFilter :size="12" /> {{ showCatalog ? '收起指标目录' : '全部指标' }}
                <em class="cm-count">{{ catalog.length }}</em>
              </button>
              <button class="btn ghost sm" type="button" :disabled="store.coverageLoading"
                v-tip="'逐个指标真实查询一次（约 30 秒），盘点有数据 / 需选维度 / 厂商无样本'"
                @click="store.loadCoverage()">
                <Activity :size="12" :class="{ spin: store.coverageLoading }" />
                {{ store.coverageLoading ? '体检中…' : '全量体检' }}
              </button>
              <span v-if="store.coverage" class="cm-cov-sum"
                v-tip="coverageTip">
                有数据 {{ store.coverage.summary.data || 0 }} / {{ store.coverage.total }}
                · 需维度 {{ coverageNeedDim }}
                · 无样本 {{ store.coverage.summary.noSample || 0 }}
              </span>
              <span v-if="store.coverageError" class="cm-cov-err" v-tip="store.coverageError">体检失败</span>
            </div>

            <div v-if="catalogError" class="cm-note-line err"><AlertTriangle :size="12" /> {{ catalogError }}</div>

            <div v-if="showCatalog" class="cm-catalog">
              <div class="cm-catalog-hd">
                <SearchFilterBar v-model="search" size="sm" clearable class="cm-search" placeholder="搜索指标名 / 中文说明" aria-label="搜索云监控指标" :matched="filteredCatalog.length" :total="catalog.length" />
                <span class="seg cm-seg cm-kind-seg" role="group" aria-label="指标类型">
                  <button v-for="k in KINDS" :key="k.v" type="button" :class="{ on: kindFilter === k.v }"
                    :aria-pressed="kindFilter === k.v" @click="kindFilter = k.v as any">{{ k.label }}</button>
                </span>
                <span v-if="hasEmonGroups" class="seg cm-seg cm-kind-seg cm-emon-seg" role="group" aria-label="E-Mon 官方分组">
                  <button v-for="g in emonGroupOptions" :key="g.v" type="button" :class="{ on: emonGroup === g.v }"
                    :aria-pressed="emonGroup === g.v" v-tip="'E-Mon ' + g.label + ' 分组（' + g.count + ' 个指标）'"
                    @click="emonGroup = g.v">{{ g.label }}<em class="cm-count">{{ g.count }}</em></button>
                </span>
                <n-checkbox v-model:checked="onlyScoped" size="small" class="cm-scoped">仅实例级</n-checkbox>
                <span class="cm-catalog-total">{{ filteredCatalog.length }} / {{ catalog.length }}</span>
              </div>
              <div class="cm-dims">
                <n-input v-model:value="dimsText" size="small" placeholder='高级：附加维度 JSON（与行内维度合并，JSON 优先）'
                  class="cm-dims-input" aria-label="云监控附加维度" />
                <span v-if="dimsError" class="cm-dims-err">{{ dimsError }}</span>
              </div>
              <DataGrid
                v-if="filteredCatalog.length"
                mode="mini"
                table-class="cm-catalog-tbl"
                :columns="CATALOG_COLS"
                :rows="filteredCatalog"
                row-key="name"
                :page-size="CATALOG_PAGE_SIZE"
                dense
                body-max-height="min(46vh, 460px)"
              >
                <template #rows="{ rows: pageMetrics }">
                  <template v-for="d in (pageMetrics as CloudMetricDef[])" :key="d.name">
                    <tr class="cm-metric-tr" :class="{ added: isMetricAdded(d.name) }" tabindex="0"
                      :aria-label="needsDimensionChoice(d) ? '配置维度后添加 ' + d.name : '添加 ' + d.name"
                      @click="pickMetric(d)" @keydown.enter.prevent="pickMetric(d)" @keydown.space.prevent="pickMetric(d)">
                      <td class="cm-metric-name mono" v-tip="d.name">{{ d.name }}</td>
                      <td class="cm-metric-label" v-tip="d.label">{{ d.label }}</td>
                      <td class="cm-metric-unit">{{ d.unit || '—' }}</td>
                      <td><StatusPill tone="n" :label="kindLabel(d.kind)" v-tip="metricTip(d)" /></td>
                      <td>
                        <span v-if="needsDimensionChoice(d)" class="cm-dim-need" v-tip="'该指标有 ' + editableDims(d).length + ' 个可选维度'">维度</span>
                      </td>
                      <td class="cm-metric-act">
                        <Plus v-if="!isMetricAdded(d.name)" :size="12" />
                        <Check v-else :size="12" class="cm-added-ic" />
                      </td>
                    </tr>
                    <tr v-if="dimEditor === d.name" class="cm-dim-editor-tr">
                      <td colspan="6">
                        <div class="cm-dim-editor" role="group" :aria-label="d.name + ' 查询维度'">
                          <div class="cm-dim-edit-hd">
                            <span class="sec-t">{{ d.name }} · 查询维度</span>
                            <span class="cm-dim-auto">{{ d.instanceScoped ? '实例维度自动注入' : '不按实例维度采集' }}</span>
                          </div>
                          <div v-if="dimGroups(d).length" class="cm-dim-groups">
                            维度组合：{{ dimGroups(d).map(g => g.join('+')).join(' / ') }}
                            <template v-if="d.stats?.length"> · 口径：{{ d.stats.map(cloudStatLabel).join('/') }}</template>
                            <template v-if="d.periods"> · 周期：{{ d.periods }}s</template>
                          </div>
                          <div class="cm-dim-edit-grid">
                            <label v-for="dim in editableDims(d)" :key="dim" class="cm-dim-field">
                              <span class="mono">{{ dim }}<em v-if="autoDimOf(dim)" class="cm-dim-auto-tag" v-tip="'服务端会按实例信息自动补全该维度，留空即可'">自动</em></span>
                              <n-select :value="dimDraft[dim] || null" size="small" filterable clearable tag
                                :options="dimensionOptions(dim, d.name)" placeholder="留空 = 全部"
                                @update:value="v => setDim(dim, v)" />
                            </label>
                            <span v-if="!editableDims(d).length" class="cm-dim-none">该指标无需额外维度</span>
                          </div>
                          <div class="cm-dim-actions">
                            <span class="cm-dim-note">可只填部分维度，值可手输；周期/口径会按厂商支持范围自动对齐并在图卡标注；同指标不同维度并存为多张图</span>
                            <button class="btn ghost sm" type="button" @click="dimEditor = ''">取消</button>
                            <button class="btn sm" type="button" @click="confirmDimensions(d)">添加图表</button>
                          </div>
                        </div>
                      </td>
                    </tr>
                  </template>
                </template>
              </DataGrid>
              <EmptyState v-else compact :icon="Activity" text="没有匹配的指标" hint="尝试缩短搜索词或切换指标分组" />
            </div>

            <div v-if="chartsBooting" class="cm-chart-boot" role="status" aria-live="polite">
              <div class="cm-chart-boot-hd">
                <Activity :size="12" class="cm-boot-pulse" />
                <span>正在加载指标目录与首屏走势…</span>
              </div>
              <div class="cm-chart-grid">
                <div v-for="i in 6" :key="'boot' + i" class="cm-chart-load">
                  <SkeletonBox :height="14" width="55%" /><SkeletonBox :height="112" round />
                </div>
              </div>
            </div>
            <div v-if="activeGroups.length || extraMetrics.length" class="cm-charts">
              <template v-for="g in activeGroups" :key="g.key">
                <div class="cm-chart-grid">
                  <div v-for="m in store.visibleMetrics(g.key)" :key="m" class="cm-chart">
                    <template v-if="charts[m]?.loading && !charts[m]?.result">
                      <div class="cm-chart-load"><SkeletonBox :height="14" width="55%" /><SkeletonBox :height="112" round /></div>
                    </template>
                    <HistoryChart v-else-if="seriesOf(m).length" :title="store.chartMeta(m).title" :unit="store.chartMeta(m).unit"
                      :fmt="v => fmtValue(v, store.chartMeta(m).unit, seriesOf(m))"
                      :series="seriesOf(m)" :height="112" :threshold="pctThreshold(m)" :gap-ms="gapMsFor(m)"
                      :note="store.chartMeta(m).note" :expanded="expandedMetric === m"
                      :caliber="caliberFor(m)" :caliber-aligned="store.chartMeta(m).caliberAligned"
                      :events="chartEvents(m)" sync-group="cloud-metrics"
                      @expand="expandedMetric = expandedMetric === m ? '' : m" />
                    <div v-else class="cm-chart-empty" v-tip="charts[m]?.errorDetail || undefined">
                      <div class="cm-chart-empty-hd">
                        <span class="cm-chart-empty-tt">{{ store.chartMeta(m).title }}</span>
                        <span class="cm-chart-empty-tag">无数据</span>
                      </div>
                      <EmptyState compact :icon="Activity" :text="store.chartMeta(m).title"
                        :hint="emptyHintOf(m, charts[m]?.error || store.chartMeta(m).note)" />
                    </div>
                  </div>
                </div>
                <div v-if="store.indexDimMetrics(g.key).length" class="cm-index-callout">
                  <Info :size="12" />
                  <span>另有 {{ store.indexDimMetrics(g.key).length }} 个逐索引指标（查询 QPS / 写入 TPS / 存储 / 延迟 / 分片 / 段合并）需要先选索引：
                    点「全部指标」→ 搜索指标名 → 维度里选择 index_name；下方「索引级时序」已按全部索引展开。</span>
                </div>
                <div v-if="g.metrics.length > store.chartLimit(g.key)" class="cm-chart-more">
                  <button class="btn ghost sm" type="button" @click="store.moreCharts(g.key)">
                    <Plus :size="12" /> 加载更多（已 {{ store.visibleMetrics(g.key).length }} / {{ g.metrics.length }}）
                  </button>
                  <button class="btn ghost sm" type="button" @click="store.allCharts(g.key)">
                    全部加载（{{ g.metrics.length }} 张）
                  </button>
                </div>
              </template>
              <template v-if="extraMetrics.length">
                <div class="cm-group-hd"><span class="sec-t">目录指标</span>
                  <button class="btn ghost sm" type="button" @click="clearExtra">清空</button>
                </div>
                <div class="cm-chart-grid">
                  <div v-for="m in extraMetrics" :key="m.key" class="cm-chart">
                    <div class="cm-chart-hd-extra">
                      <span class="mono" v-tip="m.metric">{{ m.metric }}</span>
                      <span v-if="m.dimensions" class="cm-dim-chip" v-tip="'查询维度：' + dimsLabel(m.dimensions)">{{ dimsLabel(m.dimensions) }}</span>
                      <button class="btn ghost sm cm-mini-btn" type="button" aria-label="移除该指标" @click="removeExtra(m.key)">移除</button>
                    </div>
                    <template v-if="charts[m.key]?.loading && !charts[m.key]?.result">
                      <div class="cm-chart-load"><SkeletonBox :height="14" width="55%" /><SkeletonBox :height="112" round /></div>
                    </template>
                    <HistoryChart v-else-if="seriesOf(m.key).length" :title="store.chartMeta(m.key).title"
                      :unit="store.chartMeta(m.key).unit" :series="seriesOf(m.key)" :height="112" :gap-ms="gapMsFor(m.key)"
                      :fmt="v => fmtValue(v, store.chartMeta(m.key).unit, seriesOf(m.key))"
                      :threshold="pctThreshold(m.metric)" :expanded="expandedMetric === m.key"
                      :note="store.chartMeta(m.key).note"
                      :caliber="caliberFor(m.key)" :caliber-aligned="store.chartMeta(m.key).caliberAligned"
                      :events="chartEvents(m.metric)" sync-group="cloud-metrics"
                      @expand="expandedMetric = expandedMetric === m.key ? '' : m.key" />
                    <div v-else class="cm-chart-empty" v-tip="charts[m.key]?.errorDetail || undefined">
                      <div class="cm-chart-empty-hd">
                        <span class="cm-chart-empty-tt">{{ store.chartMeta(m.key).title }}</span>
                        <span class="cm-chart-empty-tag">无数据</span>
                      </div>
                      <EmptyState compact :icon="Activity" :text="store.chartMeta(m.key).title"
                        :hint="emptyHintOf(m.key, charts[m.key]?.error || store.chartMeta(m.key).note)" />
                    </div>
                  </div>
                </div>
              </template>
            </div>
            <EmptyState v-else-if="!catalogLoading" compact :icon="Activity" text="该实例暂无可用云监控指标"
              :hint="catalogError || '该账号可能未开通云监控；连接本身的观测仍然可用'" />

            <!-- 索引级时序：每个索引的查询 QPS / 写入 TPS / 延迟 / 存储。
                 底座是连接自身 /_stats 差分（本产品口径）；阿里云连接还会用 E-Mon 引擎指标
                 index:'*' 逐索引补齐(TPS 常被 /_stats 空窗漏掉)，被补齐的行标 source=vendor/merged。 -->
            <div v-if="indexRows.length || store.indexSeriesLoading || store.indexSeriesError" class="cm-idx">
              <div class="cm-idx-hd">
                <button class="cm-insights-toggle" type="button" :aria-expanded="idxOpen"
                  :aria-label="idxOpen ? '收起索引级时序' : '展开索引级时序'"
                  v-tip="idxOpen ? '收起索引级时序' : '展开索引级时序'" @click="idxOpen = !idxOpen">
                  <ChevronDown :size="13" class="cm-chev" :class="{ open: idxOpen }" />
                  <ListFilter :size="13" /> 索引级时序
                </button>
                <span class="cm-idx-sum">{{ idxQuery.trim() ? `${indexRows.length} / ${(store.indexSeries || []).length}` : indexRows.length }} 个索引 · 查询 QPS / 写入 TPS / 存储</span>
                <div class="cm-idx-views" role="group" aria-label="索引级时序视图">
                  <button type="button" class="cm-idx-view" :class="{ on: idxView === 'overlay' }"
                    :aria-pressed="idxView === 'overlay'" v-tip="'多索引叠加图 + 图例表（阿里云高级监控同款）'"
                    @click="idxView = 'overlay'">叠加图</button>
                  <button type="button" class="cm-idx-view" :class="{ on: idxView === 'table' }"
                    :aria-pressed="idxView === 'table'" data-test="cm-idx-view-table" v-tip="'统一 DataGrid 明细表（支持数值排序 / 列筛 / 检视 / 导出 / 行详情）'"
                    @click="idxView = 'table'">表格</button>
                  <button type="button" class="cm-idx-view" :class="{ on: idxView === 'cards' }"
                    :aria-pressed="idxView === 'cards'" v-tip="'逐索引指标卡片'"
                    @click="idxView = 'cards'">卡片</button>
                </div>
                <span class="cm-alarms-spacer" />
                <span v-if="idxView === 'overlay'" class="seg cm-seg cm-ov-top" role="group" aria-label="叠加图 TopN">
                  <button v-for="n in OVERLAY_TOPS" :key="n" type="button" :class="{ on: overlayTop === n }"
                    :aria-pressed="overlayTop === n" v-tip="'每个面板只画当前值前 ' + n + ' 个索引'"
                    @click="overlayTop = n">Top {{ n }}</button>
                </span>
                <button class="cm-idx-toggle" type="button" :class="{ on: idxActiveOnly }"
                  :aria-pressed="idxActiveOnly"
                  v-tip="idxActiveOnly ? '显示全部索引' : '只显示当前有查询/写入流量的索引'"
                  @click="idxActiveOnly = !idxActiveOnly">
                  <Filter :size="12" /> 只看有流量
                </button>
                <button class="cm-idx-toggle cm-idx-sys" type="button" :class="{ on: includeSystemIdx }"
                  :aria-pressed="includeSystemIdx"
                  v-tip="includeSystemIdx ? '隐藏 . 开头的系统索引' : '显示 . 开头的系统索引（默认隐藏，避免挤占业务曲线）'"
                  @click="includeSystemIdx = !includeSystemIdx">
                  含系统索引
                </button>
                <SearchFilterBar v-model="idxQuery" size="sm" clearable class="cm-idx-search" placeholder="筛选索引名" aria-label="筛选索引名" />
                <button class="btn ghost sm cm-mini-btn" type="button" :disabled="store.indexSeriesLoading"
                  v-tip="'刷新索引级时序'" aria-label="刷新索引级时序" @click="store.loadIndexSeries(true)">
                  <RefreshCw :size="12" :class="{ spin: store.indexSeriesLoading }" />
                </button>
              </div>
              <div v-if="idxOpen" class="cm-idx-body">
                <div v-if="store.indexSeriesLoading && !indexRows.length" class="cm-insights-load">
                  <SkeletonBox :height="16" round />
                </div>
                <!-- 有数据就先显示数据；抓取失败只作为顶部提示，不让一行错误吃掉整张列表
                     （历史数据仍在、用户仍要能看明细）。 -->
                <template v-else>
                  <p v-if="store.indexSeriesError" class="cm-alarms-err">
                    <AlertTriangle :size="12" /> 刷新失败：{{ store.indexSeriesError }}
                  </p>
                  <p v-if="store.indexSeriesDegraded" class="cm-idx-degraded">{{ store.indexSeriesDegraded }}</p>
                  <!-- 叠加图（阿里云高级监控报警 / Grafana 同款）：同一张图多条索引曲线 +
                       图例表 min/max/avg/当前；悬停列出全部序列在该刻的值（HistoryChart 原生）。 -->
                  <div v-if="idxView === 'overlay'" class="cm-ov">
                    <div v-for="g in overlayGroups" :key="g.key" class="cm-ov-card">
                      <div class="cm-ov-hd">
                        <span class="cm-ov-title">{{ g.title }}</span>
                        <em class="cm-ov-meta">{{ g.series.length }} 个索引 · 按当前值 Top {{ overlayTop }}</em>
                      </div>
                      <HistoryChart v-if="g.series.length" :title="g.title" unit="count/s"
                        :series="g.series" :height="200" :hide-legend="true" sync-group="cloud-overlay"
                        :palette="OVERLAY_PALETTE" :fmt="v => fmtValue(v, 'count/s', g.series)" />
                      <div v-else class="cm-ov-empty">
                        {{ indexRows.length ? '当前筛选内没有可成曲线的索引（点数不足或全为 0）' : '暂无索引速率样本' }}
                      </div>
                      <!-- 图例表走 MiniTable 统一件（列声明式 + cell-索引 槽接管色点/名称）：
                           视觉基线仍为 theme.css .tbl 全套，宿主类 cm-ov-legend 经 tableClass
                           透传，既有选择器与列宽规则零漂移 -->
                      <DataGrid mode="mini" v-if="g.stats.length"
                        :table-class="'cm-ov-legend'" :columns="LEGEND_COLS" :rows="g.stats" row-key="name"
                        body-max-height="260px" dense>
                        <template #cell-index="{ row }">
                          <span class="cm-ov-nm" v-tip="row.name">
                            <i :style="{ background: String(row.color) }" aria-hidden="true" />
                            <span class="cm-ov-nm-t">{{ row.name }}</span>
                          </span>
                        </template>
                      </DataGrid>
                    </div>
                  </div>
                  <DataGrid
                    v-if="idxView === 'table'"
                    table-bar
                    view-seg
                    row-drawer
                    selectable
                    searchable
                    sortable
                    dense
                    zebra
                    table-class="cm-idx-tbl"
                    storage-key="cm:idx-series"
                    export-name="cloud-index-series"
                    :columns="IDX_SERIES_COLS"
                    :rows="idxSeriesTableRows"
                    :export-cell="idxSeriesExportCell"
                    :page-size="20"
                    max-height="460px"
                    search-placeholder="筛选索引名 / 数据源…"
                    empty-text="当前筛选内暂无索引级时序数据"
                  >
                    <template #cell-index="{ value }">
                      <a class="cm-idx-link mono" :href="'#/indices?idx=' + encodeURIComponent(String(value || ''))">{{ value }}</a>
                    </template>
                    <template #cell-qpsNum="{ value }"><span class="mono">{{ value == null ? '—' : fmtNumber(Number(value)) }}</span></template>
                    <template #cell-idxRateNum="{ value }"><span class="mono">{{ value == null ? '—' : fmtNumber(Number(value)) }}</span></template>
                    <template #cell-storeBytes="{ value }"><span class="mono">{{ value == null ? '—' : fmtSize(Number(value)) }}</span></template>
                    <template #cell-latencyNum="{ value }"><span class="mono">{{ value == null ? '—' : fmtNumber(Number(value)) + ' ms' }}</span></template>
                    <template #cell-src="{ value }">
                      <StatusPill
                        :tone="value === 'merged' ? 'b' : value === 'vendor' ? 'y' : 'n'"
                        :label="value === 'merged' ? '本地+云补' : value === 'vendor' ? '云 E-Mon' : '本地 /_stats'"
                      />
                    </template>
                  </DataGrid>
                  <template v-if="idxView === 'cards'">
                  <div class="cm-idx-grid">
                    <div v-for="row in indexRowsShown" :key="row.index" class="cm-idx-card">
                      <div class="cm-idx-name" v-tip="row.index">
                        {{ row.index }}
                        <em v-if="row.src === 'merged'" class="cm-idx-src"
                          v-tip="'写入/查询速率由云监控 E-Mon 逐索引指标补齐（/_stats 空窗或代理截断）'">云补</em>
                        <em v-else-if="row.src === 'vendor'" class="cm-idx-src"
                          v-tip="'该索引在连接侧 /_stats 中没有数据，速率全部来自云监控 E-Mon'">云</em>
                      </div>
                      <div class="cm-idx-kpis">
                        <span class="cm-idx-kpi"><em>查询</em><b>{{ row.qps }}</b><i>QPS</i></span>
                        <span class="cm-idx-kpi"><em>写入</em><b>{{ row.idxRate }}</b><i>TPS</i></span>
                        <span class="cm-idx-kpi"><em>存储</em><b>{{ row.store }}</b></span>
                        <span class="cm-idx-kpi" v-if="row.latency !== '—'"><em>延迟</em><b>{{ row.latency }}</b></span>
                      </div>
                      <HistoryChart v-if="row.pointN > 2" :title="row.index" :unit="'count/s'"
                        :series="row.points" :height="72" :fmt="v => fmtValue(v, 'count/s', row.points)" />
                      <div v-else class="cm-idx-flat">
                        {{ row.pointN ? `已采 ${row.pointN} 轮，再采 1 轮即出曲线` : '暂无速率样本（首轮后开始差分）' }}
                      </div>
                    </div>
                  </div>
                  <div v-if="indexHasMore" class="cm-idx-more">
                    <button class="btn ghost sm" type="button" @click="idxShown += IDX_PAGE">
                      再看 {{ Math.min(IDX_PAGE, indexRows.length - idxShown) }} 个（已显示 {{ idxShown }} / {{ indexRows.length }}）
                    </button>
                  </div>
                  <EmptyState v-if="!indexRows.length && idxQuery.trim()" compact :icon="Search"
                    text="没有匹配的索引" :hint="`当前采集到 ${(store.indexSeries || []).length} 个索引，试试更短的关键词`" />
                  </template>
                </template>
              </div>
            </div>

            <div class="cm-foot">
              <span>数据源：{{ selected.provider === 'aliyun' ? '阿里云 CMS acs_elasticsearch' : '腾讯云 Monitor qce/ces' }} · 告警：{{ selected.provider === 'aliyun' ? 'CMS 规则 + 资源告警' : 'CES 策略 + 告警事件' }}</span>
              <span>观测以连接采集为准；云监控与「对照本地」为同窗近似交叉校验</span>
            </div>
          </template>
          </div>
          </div>
          </div>
        </template>
      </div>
    </div>

    <Teleport to="body">
      <div v-if="expandedMetric" class="cm-expand-mask" @click="expandedMetric = ''" />
    </Teleport>
  </section>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { NInput, NSelect, NCheckbox } from 'naive-ui';
import {
  AlertTriangle, Activity, BellRing, Boxes, Check, ChevronDown, Cloud, CloudOff, ExternalLink,
  Info, Layers, Link2, ListFilter, Filter, Pause, Play, Plus, RefreshCw, Search, Server, Unlink,
} from 'lucide-vue-next';
import HistoryChart from './HistoryChart.vue';
import DataGrid, { type DataGridColumn } from './DataGrid.vue';
import SearchFilterBar from './SearchFilterBar.vue';
import EmptyState from './EmptyState.vue';
import SkeletonBox from './SkeletonBox.vue';
import StatusPill from './StatusPill.vue';
import TimeCell from './TimeCell.vue';
import { cloudStatLabel, isAutoCloudDimension, useCloudMonitorStore } from '../stores/cloudMonitor';
import type { CloudAlarmEvent, CloudAlarmRule, CloudInstance, CloudMetricDef, CloudNode } from '../api';
import { copyText, fmtSize, fmtTime } from '../utils/format';
import { usePref } from '../composables/urlState';

const props = withDefaults(defineProps<{
  activeTarget?: string;
  localNodes?: any[];
  filterActive?: boolean;
  /** page=专属云监控页（常驻展开、无标题/折叠钮）；embed=大屏内嵌 */
  variant?: 'embed' | 'page';
  /** page 模式的厂商页签；空=全部 */
  providerFilter?: string;
  /** split=左实例栏 + 右观测区（专属页面正式布局） */
  layout?: 'stack' | 'split';
}>(), { activeTarget: '', localNodes: () => [], filterActive: false, variant: 'embed', providerFilter: '', layout: 'stack' });

const emit = defineEmits<{
  (e: 'switch-conn', connId: string, connName: string): void;
  (e: 'focus-node', nodeName: string): void;
  (e: 'filter-nodes', nodeNames: string[] | null): void;
  /** 切到该连接后打开实时大屏（导航由页面负责，面板不耦合路由）。 */
  (e: 'open-live', connId: string): void;
  /** 携带当前云实例跳入 MCP 诊断（导航由页面负责，面板不耦合路由）。 */
  (e: 'open-mcp', provider: string, instanceId: string): void;
}>();

const store = useCloudMonitorStore();
const alarmLevelFilter = ref<'all' | 'err' | 'warn'>('all');
const filteredAlarmHistoryRows = computed(() => {
  const rows = alarmHistoryRows.value || [];
  if (alarmLevelFilter.value === 'all') return rows;
  return rows.filter(e => {
    const t = alarmTone(e.level);
    return alarmLevelFilter.value === 'err' ? t === 'r' : t === 'y';
  });
});
function openCloudInMcp() {
  if (!selected.value) return;
  emit('open-mcp', selected.value.provider, selected.value.instanceId);
}
const pageMode = computed(() => props.variant === 'page');
const splitMode = computed(() => props.layout === 'split');
const openPref = usePref('cloud.open', true);
const open = computed({
  get: () => (pageMode.value ? true : !!openPref.value),
  set: (v: boolean) => { openPref.value = v; },
});
const auto = usePref('cloud.auto', true);
/** 扩展观测折叠态：默认展开；用户收起后记住（大屏嵌入时这段很占高度）。 */
const insightsOpenPref = usePref('cloud.insights.open', true);
const insightsOpen = computed({
  get: () => !!insightsOpenPref.value,
  set: (v: boolean) => { insightsOpenPref.value = v; },
});
/** 索引级时序折叠态（默认展开：这是用户要看的主数据）。 */
const idxOpenPref = usePref('cloud.idx.open', true);
const idxOpen = computed({
  get: () => !!idxOpenPref.value,
  set: (v: boolean) => { idxOpenPref.value = v; },
});

/** 索引行：把 store 的时序压平成卡片需要的「末值 + 曲线」。 */
const idxQuery = ref('');
/** 只看有流量:500+ 索引里多数写入为 0,默认全部列出会让「写入明细」淹没在空行里。 */
const idxActiveOnly = ref(false);
/** 系统点索引（. 开头）默认隐藏：它们不是业务数据面，会挤占 Top 曲线与图例。 */
const includeSystemIdx = ref(false);
/** 首屏卡片数（567 个索引全画曲线会卡；渐进展开，每步 60 张）。 */
const idxShown = ref(60);
const IDX_PAGE = 60;

const indexRows = computed(() => {
  const needle = idxQuery.value.trim().toLowerCase();
  const list = [...(store.indexSeries ?? [])]
    .filter((r: any) => includeSystemIdx.value || !String(r.index || '').startsWith('.'))
    .filter((r: any) => !needle || String(r.index || '').toLowerCase().includes(needle))
    .filter((r: any) => !idxActiveOnly.value || (r.last?.qps ?? 0) > 0 || (r.last?.idxRate ?? 0) > 0)
    .sort((a: any, b: any) => {
      const rate = (x: any) => (x.last?.qps ?? 0) + (x.last?.idxRate ?? 0);
      const ra = rate(a), rb = rate(b);
      if ((ra > 0) !== (rb > 0)) return ra > 0 ? -1 : 1;
      if (Math.abs(rb - ra) > 1e-9) return rb - ra;
      return (b.last?.storeMb ?? 0) - (a.last?.storeMb ?? 0);
    });
  return list.map((r: any) => {
    const qpsPts = (r.qps ?? []) as Array<{ ts: number; v: number }>;
    const idxPts = (r.idxRate ?? []) as Array<{ ts: number; v: number }>;
    const storePts = (r.storeMb ?? []) as Array<{ ts: number; v: number }>;
    const latPts = (r.latencyMs ?? []) as Array<{ ts: number; v: number }>;
    const last = (a: Array<{ ts: number; v: number }>) => (a.length ? a[a.length - 1].v : null);
    /* 曲线未成形时退到 latest 标量（采集刚启动/只采了一轮） */
    const fallback = r.last ?? {};
    const qps = qpsPts.length ? last(qpsPts) : (fallback.qps ?? null);
    const tps = idxPts.length ? last(idxPts) : (fallback.idxRate ?? null);
    const smb = storePts.length ? last(storePts) : (fallback.storeMb ?? null);
    const lat = latPts.length ? last(latPts) : (fallback.latencyMs ?? null);
    /* 用户要的是「QPS 和写入 TPS 明细」：两条线同图，两条都有才画得出来。
       但连接侧常把查询差分到 0（只读负载低/只写集群），若把全 0 的 QPS 放第一条，
       主图会画成一条贴底线、把真信号（写入 TPS）挤成看不见的第二条。
       所以先剔掉整条全 0 的线，只在两条都全 0 时才保留（如实显示 0）。 */
    const nonZero = (pts: Array<{ t: number; v: number }>) => pts.some(p => (p.v || 0) > 0);
    const rawLines: Array<{ name: string; points: Array<{ t: number; v: number }> }> = [];
    if (qpsPts.length > 1) rawLines.push({ name: '查询 QPS', points: qpsPts.map(p => ({ t: p.ts, v: p.v })) });
    if (idxPts.length > 1) rawLines.push({ name: '写入 TPS', points: idxPts.map(p => ({ t: p.ts, v: p.v })) });
    const lines = rawLines.length > 1 ? (rawLines.filter(l => nonZero(l.points)).length ? rawLines.filter(l => nonZero(l.points)) : rawLines) : rawLines;
    return {
      index: r.index,
      src: r.source ?? '',
      qps: qps == null ? '—' : fmtNumber(qps),
      idxRate: tps == null ? '—' : fmtNumber(tps),
      store: smb == null ? '—' : fmtSize(smb * 1048576),
      latency: lat == null ? '—' : fmtNumber(lat) + ' ms',
      qpsNum: qps == null ? null : Number(qps),
      idxRateNum: tps == null ? null : Number(tps),
      storeBytes: smb == null ? null : Number(smb) * 1048576,
      latencyNum: lat == null ? null : Number(lat),
      points: lines,
      pointN: Math.max(qpsPts.length, idxPts.length),
    };
  });
});

/** 只渲染前 N 张（每张卡内嵌一张 HistoryChart，567 张同时挂会拖死主线程）。 */
const indexRowsShown = computed(() => indexRows.value.slice(0, idxShown.value));
const indexHasMore = computed(() => indexRows.value.length > idxShown.value);
watch([idxQuery, idxActiveOnly, () => store.indexSeries], () => { idxShown.value = IDX_PAGE; });

/* ═══ 叠加图（对标阿里云高级监控报警「index bulk写入tps / index查询qps」Grafana 面板）═══ */
/** 视图：overlay=多索引叠加 + 图例表（默认，贴厂商大盘）；table=统一 DataGrid 明细表；cards=逐索引卡片明细。 */
const idxView = ref<'overlay' | 'table' | 'cards'>('overlay');
const IDX_SERIES_COLS: DataGridColumn[] = [
  { key: 'index', label: '索引', mono: true },
  { key: 'qpsNum', label: '查询 QPS', align: 'right', mono: true },
  { key: 'idxRateNum', label: '写入 TPS', align: 'right', mono: true },
  { key: 'storeBytes', label: '存储大小', align: 'right', mono: true },
  { key: 'latencyNum', label: '查询延迟', align: 'right', mono: true },
  { key: 'pointN', label: '采样点', align: 'right', mono: true },
  { key: 'src', label: '来源' },
];
const idxSeriesTableRows = computed(() => indexRows.value.map(r => ({
  index: r.index,
  qpsNum: r.qpsNum,
  idxRateNum: r.idxRateNum,
  storeBytes: r.storeBytes,
  latencyNum: r.latencyNum,
  pointN: r.pointN,
  src: r.src || 'local',
})));
function idxSeriesExportCell(value: unknown, col: { key: string }): unknown {
  if (value == null) return '';
  if (col.key === 'storeBytes' && typeof value === 'number') return fmtSize(value);
  if (col.key === 'latencyNum' && typeof value === 'number') return fmtNumber(value) + ' ms';
  return value;
}
/** 叠加图 TopN 档位（6/12/20）：索引多时图例与悬停都可控，Top 表仍按当前值排序。 */
const OVERLAY_TOPS = [6, 12, 20] as const;
const overlayTop = ref<number>(12);
/** 20 色（含 TopN=20 档；HistoryChart 按名字排序位轮替取色，表内色号同源）。 */
const OVERLAY_PALETTE = ['#73bf69', '#f2cc0c', '#5794f2', '#b877d9', '#ff780a', '#f2495c',
  '#37872d', '#1f78c1', '#705da0', '#c4162a', '#3274d9', '#8ab8ff',
  '#e0b400', '#5b9bd5', '#a352cc', '#d44fb3', '#ff9830', '#6edff6', '#c8a5e6', '#9ac48a'];
/** 叠加图图例列声明（MiniTable 统一件）：数值列右对齐；首列由 cell-index 槽接管色点与悬浮全名。 */
const LEGEND_COLS: DataGridColumn[] = [
  { key: 'index', label: '索引' },
  { key: 'min', label: 'min', align: 'right' },
  { key: 'max', label: 'max', align: 'right' },
  { key: 'avg', label: 'avg', align: 'right' },
  { key: 'cur', label: '当前', align: 'right' },
];
const overlayGroups = computed(() => {
  const needle = idxQuery.value.trim().toLowerCase();
  const rows = (store.indexSeries ?? [])
    .filter((r: any) => includeSystemIdx.value || !String(r.index || '').startsWith('.'))
    .filter((r: any) => !needle || String(r.index || '').toLowerCase().includes(needle))
    .filter((r: any) => !idxActiveOnly.value || (r.last?.qps ?? 0) > 0 || (r.last?.idxRate ?? 0) > 0);
  const build = (field: 'qps' | 'idxRate') => {
    const cand = rows
      .map((r: any) => {
        const pts = (r[field] ?? []) as Array<{ ts: number; v: number }>;
        return { name: String(r.index), pts, last: pts.length ? pts[pts.length - 1].v : -Infinity };
      })
      .filter(x => x.pts.length > 1)
      .sort((a, b) => b.last - a.last)
      .slice(0, overlayTop.value);
    const series = cand.map(x => ({ name: x.name, points: x.pts.map(p => ({ t: p.ts, v: p.v })) }));
    /* 色号锚定与 HistoryChart.colorOf 同源：按序列名升序位取色，图例表里的点色=线色。 */
    const order = series.map(s => s.name).slice().sort();
    const stats = cand.map(x => {
      const vs = x.pts.map(p => p.v).filter(v => Number.isFinite(v));
      const sum = vs.reduce((a, b) => a + b, 0);
      const ci = order.indexOf(x.name);
      return {
        name: x.name,
        color: OVERLAY_PALETTE[ci < 0 ? 0 : ci % OVERLAY_PALETTE.length],
        min: vs.length ? fmtNumber(Math.min(...vs)) : '—',
        max: vs.length ? fmtNumber(Math.max(...vs)) : '—',
        avg: vs.length ? fmtNumber(sum / vs.length) : '—',
        cur: vs.length ? fmtNumber(vs[vs.length - 1]) : '—',
      };
    });
    return { series, stats };
  };
  const w = build('idxRate');
  const r = build('qps');
  return [
    { key: 'write', title: 'index 写入 TPS', ...w },
    { key: 'read', title: 'index 查询 QPS', ...r },
  ];
});

/** 索引级数字：千分位 + 保留两位小数（QPS/TPS 常有小数）。 */
function fmtNumber(v: number): string {
  if (!Number.isFinite(v)) return '—';
  if (Math.abs(v) >= 1000) return Math.round(v).toLocaleString('en-US');
  return Math.abs(v) >= 10 ? v.toFixed(1) : v.toFixed(2);
}

/** 全量体检结果：需维度 = 需要补维度 + 需要选索引（两者都是「补一步就能看」）。 */
const coverageNeedDim = computed(() => {
  const s = store.coverage?.summary || {};
  return (s.needDimension || 0) + (s.needIndex || 0);
});
const coverageTip = computed(() => {
  const c = store.coverage;
  if (!c) return '';
  const parts: string[] = [];
  for (const [k, v] of Object.entries(c.byKind || {})) {
    const cnt = Object.values(v as Record<string, number>).reduce((a, b) => a + b, 0);
    parts.push(`${kindLabel(k)} ${(v as any).data || 0}/${cnt}`);
  }
  return `${fmtTime(c.generatedAt)} 全量体检（有数据/总数）：${parts.join('；')}；结果缓存 10 分钟`;
});

const showCatalog = ref(false);
const search = ref('');
const kindFilter = ref<'all' | 'cluster' | 'node' | 'index' | 'app' | 'other'>('all');
const emonGroup = ref<string>('all');
const onlyScoped = ref(false);
const dimsText = ref('');
const dimsError = ref('');
const extraMetrics = ref<Array<{ key: string; metric: string; dimensions?: Record<string, string> }>>([]);
const dimEditor = ref('');
const dimDraft = ref<Record<string, string>>({});
const dimHistory = ref<Record<string, Record<string, string>>>({});
const CATALOG_PAGE_SIZE = 120;
const CATALOG_COLS: DataGridColumn[] = [
  { key: 'name', label: '指标名', mono: true },
  { key: 'label', label: '说明' },
  { key: 'unit', label: '单位', width: '72px' },
  { key: 'kind', label: '类型', width: '72px' },
  { key: 'dim', label: '维度', width: '56px' },
  { key: 'act', label: '', width: '32px', align: 'center' },
];
const metricView = ref<string>('cluster');
const insightView = ref('');
const insights = computed(() => store.insights);
const insightsLoading = computed(() => store.insightsLoading);
const insightsError = computed(() => store.insightsError);
watch(insights, v => {
  const secs = Array.isArray(v?.sections) ? v!.sections : [];
  if (!secs.length) { insightView.value = ''; return; }
  if (!secs.some(s => s.key === insightView.value)) {
    insightView.value = secs[0]!.key;
  }
});
const activeInsight = computed(() => {
  const secs = insights.value?.sections;
  if (!Array.isArray(secs)) return null;
  return secs.find(s => s.key === insightView.value) || null;
});
const insightSummary = computed(() => {
  const secs = Array.isArray(insights.value?.sections) ? insights.value!.sections : [];
  if (!secs.length) return '';
  const data = secs.filter(s => s.state === 'data').length;
  const unavailable = secs.filter(s => s.state === 'unavailable').length;
  return `${data} 个面有数据${unavailable ? ' · ' + unavailable + ' 个需开通/授权' : ''}`;
});
function insightCount(s: { state: string; total: number; rows: unknown[] }): string {
  if (s.state === 'unavailable') return '需授权';
  if (s.state === 'unsupported') return '不支持';
  if (s.state === 'empty') return '空';
  return String(s.total || s.rows.length);
}
const insightMoreLoading = ref(false);
const insightHasRemoteMore = computed(() => !!(activeInsight.value?.hasMore));
const insightRemoteMoreText = computed(() => {
  const a = activeInsight.value;
  if (!a) return '';
  const total = a.total >= 0 ? a.total : null;
  return total == null ? `已加载 ${a.rows.length} 条` : `已加载 ${a.rows.length} / ${total} 条`;
});
async function showMoreInsight() {
  const a = activeInsight.value;
  if (!a || !(a.hasMore ?? false)) return;
  insightMoreLoading.value = true;
  try {
    await store.loadInsightMore(a.key, 100);
  } catch (e: any) {
    store.insightsError = String(e?.message || e);
  } finally {
    insightMoreLoading.value = false;
  }
}

/* 每面列序与中文表头：列键必须与厂商回包的真实行键一致——
   索引清单此前写的是 docs（服务端从不产出），又漏了 phase/managed，
   等于把云侧已返回的字段静默丢掉，表头也只剩英文键。 */
const INSIGHT_COLUMNS: Record<string, Array<{ key: string; label: string }>> = {
  views: [
    { key: 'kind', label: '类型' }, { key: 'health', label: '健康' }, { key: 'nodeIp', label: '节点 IP' },
    { key: 'nodeRole', label: '角色' }, { key: 'cpuUsage', label: 'CPU' }, { key: 'memUsage', label: '内存' },
    { key: 'diskUsage', label: '磁盘' }, { key: 'nodeNum', label: '节点数' }, { key: 'indexNum', label: '索引数' },
    { key: 'docNum', label: '文档数' }, { key: 'shardNum', label: '分片数' }, { key: 'diskUsedInBytes', label: '占用' },
  ],
  indices: [
    { key: 'name', label: '索引' }, { key: 'health', label: '健康' }, { key: 'phase', label: '阶段' },
    { key: 'managed', label: '托管' }, { key: 'managedStatus', label: '托管状态' },
    { key: 'size', label: '大小' }, { key: 'createTime', label: '创建时间' },
  ],
  plugins: [
    { key: 'name', label: '插件' }, { key: 'version', label: '版本' },
    { key: 'desc', label: '说明' }, { key: 'removable', label: '可卸载' },
  ],
  logs: [
    { key: 'time', label: '时间' }, { key: 'timestamp', label: '时间戳' }, { key: 'level', label: '级别' },
    { key: 'ip', label: 'IP' }, { key: 'host', label: '主机' }, { key: 'nodeId', label: '节点' },
    { key: 'content', label: '内容' },
  ],
  operations: [
    { key: 'kind', label: '类型' }, { key: 'type', label: '操作' }, { key: 'id', label: 'ID' },
    { key: 'desc', label: '说明' }, { key: 'state', label: '状态' }, { key: 'progress', label: '进度' },
    { key: 'startTime', label: '开始时间' },
  ],
  forceMerge: [
    { key: 'kind', label: '类型' }, { key: 'taskName', label: '任务' }, { key: 'type', label: '方式' },
    { key: 'status', label: '状态' }, { key: 'cron', label: '周期' }, { key: 'indexName', label: '索引' },
  ],
  snapshots: [
    { key: 'kind', label: '类型' }, { key: 'snapshotName', label: '快照' }, { key: 'status', label: '状态' },
    { key: 'endTime', label: '完成时间' }, { key: 'totalShards', label: '分片' },
  ],
  shardRecoveries: [
    { key: 'index', label: '索引' }, { key: 'stage', label: '阶段' }, { key: 'sourceNode', label: '源节点' },
    { key: 'targetNode', label: '目标节点' }, { key: 'bytesPercent', label: '字节' },
    { key: 'filesPercent', label: '文件' }, { key: 'translogOpsPercent', label: 'Translog' },
  ],
  events: [
    { key: 'eventType', label: '类型' }, { key: 'subEventName', label: '子事件' }, { key: 'eventContent', label: '内容' },
    { key: 'level', label: '级别' }, { key: 'status', label: '状态' }, { key: 'nodeIp', label: '节点 IP' },
    { key: 'createTime', label: '创建时间' }, { key: 'finishTime', label: '完成时间' },
  ],
  diagnose: [
    { key: 'reportId', label: '报告 ID' }, { key: 'state', label: '状态' }, { key: 'trigger', label: '触发' },
    { key: 'health', label: '健康' }, { key: 'createTime', label: '创建时间' },
  ],
  snapshotRepos: [
    { key: 'snapWarehouse', label: '仓库' }, { key: 'repoPath', label: '路径' }, { key: 'status', label: '状态' },
  ],
  dynamicSettings: [{ key: 'raw', label: '配置' }],
  emonDashboards: [
    { key: 'projectId', label: '项目' }, { key: 'success', label: '成功' },
    { key: 'code', label: '码' }, { key: 'message', label: '说明' },
  ],
  emonAlerts: [
    { key: 'projectId', label: '项目' }, { key: 'success', label: '成功' },
    { key: 'code', label: '码' }, { key: 'message', label: '说明' },
  ],
};
const insightColumns = computed(() => {
  const a = activeInsight.value;
  if (!a || !a.rows.length) return [] as Array<{ key: string; label: string }>;
  const preset = INSIGHT_COLUMNS[a.key];
  if (preset) {
    const present = preset.filter(c => a.rows.some(r => r[c.key] !== undefined && r[c.key] !== null));
    if (present.length) return present;
  }
  /* 预设与回包不对版时退回行键（英文键也比空表好），并在渲染时照常显示 */
  void preset;
  return Object.keys(a.rows[0]).slice(0, 8).map(k => ({ key: k, label: k }));
});
const RAW_BYTE_COLS = new Set(['size', 'diskUsedInBytes', 'indexStorage']);
const RAW_TIME_COLS = new Set(['createTime', 'finishTime', 'startTime', 'endTime', 'timestamp']);

function insightStatusTone(val: string): 'g' | 'y' | 'r' | 'n' {
  const s = val.trim().toLowerCase();
  if (/^(open|opened|active|running|success|succeeded|normal|ok|enabled|green|true|完成|正常|已开启)$/.test(s)) return 'g';
  if (/^(closed|close|stopped|disabled|paused|false|none|已关闭)$/.test(s)) return 'n';
  if (/^(pending|processing|initializing|relocating|yellow|warn|warning|进行中|处理中)$/.test(s)) return 'y';
  if (/^(failed|error|red|crit|critical|abnormal|失败|异常)$/.test(s)) return 'r';
  return 'n';
}

function fmtInsightBytes(v: unknown): string {
  if (v == null || v === '' || v === '—') return '—';
  if (typeof v === 'number' && Number.isFinite(v)) return fmtSize(v);
  return String(v);
}

function insightExportCell(value: unknown, col: { key: string }): unknown {
  if (value == null || value === '—') return '';
  if (RAW_BYTE_COLS.has(col.key) && typeof value === 'number') return fmtSize(value);
  if (col.key === 'timestamp' && typeof value === 'number') return fmtTime(value);
  return value;
}

function insightCell(row: Record<string, unknown>, col: string): unknown {
  const v = row[col];
  if (v == null) return '—';
  /* 字节列保留原始数值以便 DataGrid 精确数值排序与列聚合，展示层由 #cell-* 槽走 fmtSize */
  if (RAW_BYTE_COLS.has(col) && typeof v === 'number') return v;
  if (RAW_TIME_COLS.has(col)) return v;
  /* 腾讯视图里 Usage/health 是 0..1 或枚举码：按语义翻译成百分数/健康词，不把 0.73 当计数展示。 */
  if (/Usage$/.test(col) && typeof v === 'number') return (v * 100).toFixed(1) + '%';
  if (col === 'health' && typeof v === 'number') return v === 0 ? 'green' : v === 1 ? 'yellow' : 'red';
  if (typeof v === 'object') return JSON.stringify(v).slice(0, 120);
  return typeof v === 'number' ? v : String(v);
}

const insightDgRows = computed<Array<Record<string, unknown>>>(() => {
  const a = activeInsight.value;
  if (!a) return [];
  const cols = insightColumns.value;
  return (a.rows as Array<Record<string, unknown>>).map(r => {
    const o: Record<string, unknown> = {};
    for (const c of cols) o[c.key] = insightCell(r, c.key);
    return o;
  });
});

function switchGroup(kind: string) {
  metricView.value = kind;
  void store.loadGroup(kind);
}
const expandedMetric = ref('');
const alarmHistoryShown = ref(false);
let timer: any = null;

const RANGES = [
  { h: 1, label: '1 小时' },
  { h: 3, label: '3 小时' },
  { h: 6, label: '6 小时' },
  { h: 12, label: '12 小时' },
  { h: 24, label: '1 天' },
  { h: 72, label: '3 天' },
  { h: 168, label: '7 天' },
  { h: 336, label: '14 天' },
];
const PERIOD_OPTIONS = [
  { label: '自动', value: 0 },
  { label: '30 秒', value: 30 },
  { label: '1 分钟', value: 60 },
  { label: '5 分钟', value: 300 },
  { label: '1 小时', value: 3600 },
];
const ALARM_HOURS = [
  { v: 24, label: '24 小时' },
  { v: 168, label: '7 天' },
];
const KINDS = [
  { v: 'all', label: '全部' },
  { v: 'cluster', label: '集群' },
  { v: 'node', label: '节点' },
  { v: 'index', label: '索引' },
  { v: 'app', label: '应用维度' },
  { v: 'other', label: '其他' },
];
/* E-Mon 官方 7 分组（厂商「高级监控报警」）：与 kind 正交的二级筛选，仅阿里云 E-Mon 指标携带 group。 */
const EMON_GROUPS = [
  { v: 'all', label: '全部' },
  { v: 'cluster', label: '集群' },
  { v: 'index', label: '索引' },
  { v: 'node-resource', label: '节点资源' },
  { v: 'node-network', label: '节点网络' },
  { v: 'node-disk', label: '节点磁盘' },
  { v: 'node-jvm', label: '节点JVM' },
  { v: 'thread-pool', label: '线程池' },
] as const;

const providers = computed(() => store.providers ?? []);
const shownProviders = computed(() => {
  const all = providers.value;
  const f = String(props.providerFilter || '').trim();
  return f ? all.filter(p => p.id === f) : all;
});
/* 左侧实例栏：按厂商页签过滤后的全部实例（已匹配连接的排前，便于直接观测） */
const railInstances = computed(() => {
  const rows = shownProviders.value.flatMap(p => p.instances ?? []);
  return [...rows].sort((a, b) => Number(!!b.link) - Number(!!a.link)
    || String(a.name || '').localeCompare(String(b.name || '')));
});
const selectedKey = computed(() => (store.selected ? keyOf(store.selected) : ''));
const selected = computed(() => store.selected);
const detail = computed(() => store.detail);
const detailLoading = computed(() => store.detailLoading);
const detailError = computed(() => store.detailError);
const loading = computed(() => store.loading);
const error = computed(() => store.error);
const inventory = computed(() => store.inventory);
const catalog = computed(() => store.catalog ?? []);
const catalogLoading = computed(() => store.catalogLoading);
/** 切换实例/首次进入：目录还在拉时给骨架；目录到位后图表自己带骨架，不能再拦着。 */
const chartsBooting = computed(() => catalogLoading.value);
const catalogError = computed(() => store.catalogError);
const charts = computed(() => store.charts ?? {});
const curatedGroups = computed(() => store.curatedGroups ?? []);
const activeGroups = computed(() => {
  const groups = curatedGroups.value;
  if (groups.length <= 1) return groups;
  const picked = groups.filter(g => g.key === metricView.value);
  return picked.length ? picked : groups.slice(0, 1);
});
const nodeOptions = computed(() => store.nodeOptions ?? []);
const rangeHours = computed(() => store.rangeHours);
const stat = computed(() => String(store.stat || 'avg'));
const period = computed(() => Number(store.period) || 0);
const statChoices = computed(() => (store.statOptions ?? []).map(v => ({ v, label: cloudStatLabel(v) })));
const alarms = computed(() => store.alarms);
const alarmsLoading = computed(() => store.alarmsLoading);
const alarmsError = computed(() => store.alarmsError);
const alarmHours = computed(() => Number(store.alarmHours) || 24);
const alarmUpdatedAt = computed(() => store.alarmUpdatedAt);
const alarmActiveCount = computed(() => (alarms.value?.active ?? []).length);
const alarmHistoryRows = computed(() =>
  (alarms.value?.history ?? []).filter(e => !e.active).slice(0, 20));
const alarmHref = computed(() => selected.value?.provider === 'aliyun'
  ? 'https://cms.console.aliyun.com/'
  : 'https://console.cloud.tencent.com/monitor');
const loadedAt = computed(() => store.loadedAt);

const loadedLabel = computed(() => {
  if (!loadedAt.value) return '';
  return '同步 ' + fmtTime(loadedAt.value);
});
const refreshTip = computed(() => {
  const stale = inventory.value?.providers?.some(p => p.stale);
  const base = '刷新云实例与云监控';
  if (!loadedLabel.value) return base;
  return base + '（' + (stale ? '上次同步失败，显示陈旧快照 · ' : '上次 ') + loadedLabel.value + '）';
});
const chartStamp = computed(() => {
  const at = store.chartUpdatedAt;
  return at ? '更新 ' + fmtTime(at) : '';
});
const consoleHref = computed(() => selected.value?.provider === 'aliyun'
  ? 'https://es.console.aliyun.com/'
  : 'https://console.cloud.tencent.com/es');
const kibanaHref = computed(() => {
  const u = selected.value?.kibanaUrl;
  if (!u) return '';
  return /^https?:\/\//i.test(u) ? u : 'https://' + u;
});
const localHitSet = computed(() => {
  const names = new Set<string>();
  for (const n of props.localNodes ?? []) {
    const k = String(n?.name || '').trim();
    if (k) names.add(k);
  }
  return names;
});
const localHitNodes = computed(() => nodeNames().filter(n => localHitSet.value.has(n)));
const nodeSelectOptions = computed(() => [
  { label: '全部节点', value: '' },
  ...nodeOptions.value.map(n => ({ label: n, value: n })),
]);
/* 官方控制台同款「分组」下拉：组名 + 指标数，切换即换整片图表区。 */
const groupSelectOptions = computed(() => curatedGroups.value.map(g => ({
  label: `${g.title}（${g.metrics.length}）`, value: g.key,
})));
const hasEmonGroups = computed(() => catalog.value.some(d => !!d.group));
/* 分组计数取目录里的 E-Mon 指标（kind/搜索不参与，保证切换前就能看到每组规模）。 */
const emonGroupOptions = computed(() => EMON_GROUPS.map(g => ({
  ...g,
  count: g.v === 'all'
    ? catalog.value.filter(d => !!d.group).length
    : catalog.value.filter(d => d.group === g.v).length,
})));
const filteredCatalog = computed(() => {
  const q = search.value.trim().toLowerCase();
  return catalog.value.filter(d => {
    if (kindFilter.value !== 'all' && d.kind !== kindFilter.value) return false;
    if (emonGroup.value !== 'all' && d.group !== emonGroup.value) return false;
    if (onlyScoped.value && !d.instanceScoped) return false;
    if (!q) return true;
    return (d.name + ' ' + d.label).toLowerCase().includes(q);
  });
});
watch([search, kindFilter, emonGroup, onlyScoped], () => { dimEditor.value = ''; });
watch(hasEmonGroups, v => { if (!v) emonGroup.value = 'all'; });

function keyOf(i: CloudInstance) { return i.provider + '/' + i.instanceId; }
function accentOf(provider: string) { return provider === 'aliyun' ? '#ff6a00' : '#2b7fff'; }
function statusTone(i: CloudInstance): 'g' | 'y' | 'r' | 'n' {
  const s = String(i.statusText || i.status || '').toLowerCase();
  if (/正常|运行|active|green/.test(s)) return 'g';
  if (/失败|不可用|销毁|inactive|error|red/.test(s)) return 'r';
  if (/中|处理|yellow|warn/.test(s)) return 'y';
  return 'n';
}
function healthTone(health?: string | null): 'g' | 'y' | 'r' | 'n' {
  const s = String(health || '').toUpperCase();
  if (s === 'GREEN' || s === '正常') return 'g';
  if (s === 'YELLOW') return 'y';
  if (s === 'RED') return 'r';
  return 'n';
}
function matchLabel(by?: string) {
  if (by === 'endpoint') return '端点精确匹配';
  if (by === 'instanceId') return '实例 ID 匹配';
  if (by === 'name') return '名称匹配';
  return by || '';
}
function nodeLabel(n: CloudNode) { return String(n.name || n.ip || ''); }
function nodeNames() { return (detail.value?.nodes ?? []).map(nodeLabel).filter(Boolean); }
function pct(v?: number | null) { return v == null ? '—' : (Math.round(v * 10) / 10) + '%'; }
/** 云指标值格式化：带 % 走一位小数；其余按量级选精度——负载 0.83 / 延迟 1.7ms 不被取整成 0。
 *  枚举/计数类指标（状态、快照、分片数）整份数据都是整数时输出整数，
 *  否则 0/1 会被画成 0.75、0.5 这种没有意义的刻度。 */
function fmtValue(v: number, unit?: string, series?: Array<{ points: Array<{ v: number }> }>): string {
  if (!Number.isFinite(v)) return '-';
  /* 整份数据都是整数 → 整数刻度（枚举 0/1、计数、分片数），避免 0.75/0.5 这种无意义刻度。 */
  const allInt = !!series?.length && series.every(s => s.points.every(p => Number.isInteger(p.v)));
  if (unit === '%') return (allInt ? String(Math.round(v)) : v.toFixed(1)) + '%';
  const abs = Math.abs(v);
  if (allInt || abs >= 1000) return String(Math.round(v));
  if (abs >= 10) return String(Math.round(v * 10) / 10);
  return String(Math.round(v * 100) / 100);
}
function pctThreshold(metric: string): number | undefined {
  return /cpu|heap|memory|disk|util/i.test(metric) ? 80 : undefined;
}
function gapMsFor(metric: string) {
  const period = charts.value[metric]?.result?.period || 60;
  return period * 1000 * 2.5;
}
function fmtPeriod(sec: number): string {
  if (!Number.isFinite(sec) || sec <= 0) return '—';
  if (sec >= 86400) return Math.round(sec / 86400) + '天';
  if (sec >= 3600) return Math.round(sec / 3600) + '小时';
  if (sec >= 60) return Math.round(sec / 60) + '分';
  return sec + '秒';
}
function caliberFor(chartKey: string): string {
  const meta = store.chartMeta(chartKey);
  return `${cloudStatLabel(meta.stat)} · ${fmtPeriod(meta.period)}`;
}

/* 官方控制台顶部的 KPI 数字条：两家目录里语义一致的「快照量」指标各取最新真实点。
   未加载/无数据时不出卡（不编造 0），点卡滚到该指标并保证它已加载。 */
const KPI_SPEC: Record<string, Array<{ metric: string; label: string; group: string; sub?: string }>> = {
  aliyun: [
    { metric: 'ClusterNodeCount', label: '节点数', group: 'cluster' },
    { metric: 'ClusterIndexCount', label: '索引数', group: 'cluster' },
    { metric: 'ClusterShardCount', label: '分片数', group: 'cluster' },
    { metric: 'ClusterPrimaryShardCount', label: '主分片数', group: 'cluster' },
    { metric: 'ClusterSearchableDocuments', label: '可搜索文档数', group: 'cluster' },
    { metric: 'ClusterDeletedDocuments', label: '待清理文档', group: 'cluster' },
    { metric: 'ClusterQueryQPS', label: '查询 QPS', group: 'cluster' },
    { metric: 'ClusterIndexQPS', label: '写入速率', group: 'cluster' },
    { metric: 'ClusterStatus', label: '集群状态', group: 'cluster' },
  ],
  /* 腾讯控制台顶部是「健康状态 / 在线节点 / 总分片 / 自动快照」，正文再接 HTTP 连接与待处理任务；
     轨迹沿用它的顺序，指标名取自 SDK 目录（Status / ShardNum / AutoSnapshotStatus）。 */
  tencent: [
    { metric: 'Status', label: '健康状态', group: 'cluster' },
    { metric: 'ShardNum', label: '分片数', group: 'cluster' },
    { metric: 'ShardNumLimitPercen', label: '分片使用率', group: 'cluster' },
    { metric: 'AutoSnapshotStatus', label: '自动快照', group: 'cluster' },
    { metric: 'ClusterHttpCurrentOpen', label: 'HTTP 连接数', group: 'cluster' },
    { metric: 'ClusterNumberOfPendingTasks', label: '待处理任务', group: 'cluster' },
    { metric: 'CpuUsageAvg', label: 'CPU', group: 'cluster' },
    { metric: 'JvmMemUsageAvg', label: 'JVM 内存', group: 'cluster' },
    { metric: 'DiskUsageAvg', label: '磁盘使用', group: 'cluster' },
    { metric: 'ClusterNodeSearchSpeedSum', label: '查询 QPS', group: 'node' },
    { metric: 'ClusterSlowSearchCount1min', label: '慢查询（1m）', group: 'cluster' },
    { metric: 'ClusterSlowIndexingCount1min', label: '慢索引（1m）', group: 'cluster' },
    { metric: 'IndexDocs', label: '文档数', group: 'index' },
    { metric: 'IndexSpeed', label: '写入速度', group: 'index' },
  ],
};
/* 健康/状态类指标按厂商控制台的色彩语言读，别把 0/1/2 原样丢给用户。 */
const KPI_TONE: Record<string, Record<string, { text: string; tone: string }>> = {
  Status: {
    '0': { text: '绿色', tone: 'ok' },
    '1': { text: '黄色', tone: 'warn' },
    '2': { text: '红色', tone: 'err' },
  },
};
/** KPI 副标签只放有信息量的单位：`Count`/`%`/空值与「分片数 1136」重复，不再占一行。 */
const KPI_QUIET_UNITS = /^(count|%|percent|none|null|-|)$/i;
function kpiSub(unit?: string | null): string {
  const u = String(unit || '').trim();
  return KPI_QUIET_UNITS.test(u) ? '' : u;
}
const kpiCards = computed(() => {
  const provider = selected.value?.provider || '';
  const spec = KPI_SPEC[provider] ?? [];
  const out: Array<{ key: string; metric: string; label: string; group: string; text: string; sub: string; at: number; tone: string; spark: string }> = [];
  for (const s of spec) {
    const state = charts.value[s.metric];
    const points = state?.result?.series?.[0]?.points ?? [];
    if (!state || !points.length) continue;
    const last = points[points.length - 1]!;
    const unit = store.chartMeta(s.metric).unit;
    const mapped = KPI_TONE[s.metric]?.[String(last.value)];
    out.push({
      key: provider + ':' + s.metric, metric: s.metric, label: s.label, group: s.group,
      text: mapped ? mapped.text : fmtValue(last.value, unit),
      sub: mapped ? '' : kpiSub(unit),
      at: last.ts,
      tone: mapped?.tone ?? '',
      spark: sparkPath(points.map(p => p.value), 84, 18),
    });
  }
  return out;
});

/* KPI 卡尾部迷你走势：数据已随图表入 store，这里只做几何（零额外请求）。
   正负域各留 1px 内衬，全零/单点不画（无形状可看，画一条直线反而误导）。 */
function sparkPath(vals: number[], w: number, h: number): string {
  const nums = vals.filter(v => Number.isFinite(v));
  if (nums.length < 3) return '';
  const min = Math.min(...nums), max = Math.max(...nums);
  if (max === min) return '';
  const pad = 1;
  const span = h - pad * 2;
  const stepX = w / (nums.length - 1);
  let d = '';
  nums.forEach((v, i) => {
    const x = (i * stepX).toFixed(2);
    const y = (pad + (1 - (v - min) / (max - min)) * span).toFixed(2);
    d += (i === 0 ? 'M' : 'L') + x + ' ' + y;
  });
  return d;
}

function focusKpi(kpi: { metric: string; group: string }) {
  switchGroup(kpi.group);
  ensureChartLoaded(kpi.metric, kpi.group);
  void nextTick(() => {
    const el = [...document.querySelectorAll('.cm-chart')]
      .find(n => (n.querySelector('.hc-tt')?.textContent || n.textContent || '').includes(store.chartMeta(kpi.metric).title));
    el?.scrollIntoView({ block: 'center', behavior: 'smooth' });
  });
}

/* 空图提示必须回答「为什么空、下一步做什么」。
   厂商目录里有一批指标的维度是账号侧枚举值（阿里 appId/indexName、腾讯 datastream/hotwarm），
   实例信息推不出来——只说「该时间窗无数据」会让用户以为监控坏了。这里按声明的维度给出
   缺口清单，并指明补齐入口（指标行的维度编辑器）。 */
/* Serverless 应用维度族（官方文档：应用、索引、URI 三维度）按前缀识别。 */
const SERVERLESS_FAMILY_RE = new RegExp('^(App|Index(Query|Write|Primary|Storage|Replication)|TimeIndex|Uri|Agentices|Action)');

function emptyHintOf(metric: string, fallback?: string): string {
  const def = store.metricDefs?.get?.(metric);
  const declared = (def?.dimensions ?? []).filter(Boolean);
  /* 厂商台账已经给出结论的先说结论：这比「缺维度」更准，也免得用户白填。
     · 腾讯 hotwarm 族 → 实例 EnableHotWarmMode=false / ColdNodeNum=0（冷热分离未开启）
     · 阿里 App / Index / Uri 前缀族 → Serverless 应用维度，账号下 serverlessApps=0 */
  const caps = store.capabilities ?? {};
  const hasHotwarm = declared.some(d => /^hotwarm$/i.test(d));
  if (hasHotwarm && caps.enableHotWarmMode === false) {
    return '该实例未开启冷热分离（厂商台账：EnableHotWarmMode=false、冷节点 0 个），' +
      '这一类指标在厂商侧本就不会产生数据';
  }
  if (SERVERLESS_FAMILY_RE.test(metric) && typeof caps.serverlessApps === 'number') {
    return caps.serverlessApps === 0
      ? '该指标属于 Elasticsearch Serverless 应用的「应用/索引/URI」维度（官方文档口径），' +
        '当前账号没有 Serverless 应用，传统集群实例不存在这些维度'
      : `当前账号有 ${caps.serverlessApps} 个 Serverless 应用，请在对应应用中查看该指标`;
  }
  /* 阿里云引擎指标的 index 维度是可选过滤（不填即账号级汇总）；
     填了才是逐索引。这类指标不填也能出图，所以不走「先选索引」文案。 */
  const emonEngine = /^emon:elasticsearch-server\./.test(metric);
  if (!emonEngine && declared.some(d => /^index$/i.test(d))) {
    return '该指标可按索引拆解：打开「添加指标」→ 维度里选择 index（候选来自连接采集的真实索引名），即可看单个索引的真值';
  }
  /* 腾讯逐索引指标：index_name 可枚举，缺的只是「先选索引」这一步。 */
  if (declared.some(d => /^index_name$/i.test(d))) {
    return '按索引采集：打开「添加指标」找到该指标，在维度里选择 index_name（可搜索全部索引），再添加图表';
  }
  /* 腾讯自治索引（datastream_name）：维度值依赖数据流，实例侧不可枚举。 */
  if (declared.some(d => /^datastream_name$/i.test(d)) && typeof caps.indexLevelSeries === 'string') {
    return String(caps.indexLevelSeries);
  }
  const missing = declared.filter(d => !hasDimValue(metric, d));
  if (missing.length) {
    return `该指标需要维度 ${missing.join('、')}——厂商仅在账号侧提供这些取值，` +
      '可在指标行的维度编辑器补齐后查询';
  }
  return fallback || '该时间窗无数据（指标可能存在额外维度要求或采集延迟）';
}
/** 指标是否已有某维度的取值来源（序列标签 / 探测值 / 实例信息 / 当前图配置）。 */
function hasDimValue(metric: string, dim: string): boolean {
  const key = dim.trim();
  if (!key) return false;
  if (charts.value[metric]?.dimensions?.[key]) return true;
  for (const c of Object.values(charts.value)) {
    for (const s of c.result?.series ?? []) if (s.tags?.[key]) return true;
  }
  const inst = selected.value;
  if (inst) {
    if (/^(clusterId|uInstanceId)$/i.test(key) && inst.instanceId) return true;
    if (/^appid$/i.test(key) && inst.appId) return true;
    if (/^region$/i.test(key) && inst.region) return true;
    if (/^(vip)$/i.test(key) && inst.vip) return true;
  }
  if (/^(nodeIP|nodeId|ip)$/i.test(key) && (detail.value?.nodes ?? []).some(n => n.name || n.ip)) return true;
  return false;
}

/** 让某指标进入可见窗口并触发生效（KPI 卡跳转用；已加载的直接跳过）。 */function ensureChartLoaded(metric: string, group: string) {
  const g = curatedGroups.value.find(x => x.key === group);
  if (!g) return;
  const idx = g.metrics.indexOf(metric);
  if (idx < 0) return;
  while (store.chartLimit(group) < idx + 1) store.moreCharts(group);
  if (!charts.value[metric]) void store.loadMetric(metric);
}

/* KPI 数字条要跟厂商控制台一样「一进来就有数」，不能等用户把那张图翻到可见窗口。
   切实例/切时间窗/切统计口径后按需补齐（已加载或正在加载的都跳过）。 */
function prefetchKpis() {
  if (store.serverOnly) return;
  const provider = selected.value?.provider || '';
  /* KPI 与首屏图表共用同一批并发预算：KPI 一次放 14 个请求会把图表挤到后面，
     所以按 4 路推进（首屏渲染优先，KPI 数字稍后补齐）。 */
  const missing = (KPI_SPEC[provider] ?? [])
    .filter(s => { const st = charts.value[s.metric]; return !st || (!st.result && !st.loading && !st.error); })
    .map(s => s.metric);
  let cursor = 0;
  const worker = async () => {
    while (cursor < missing.length) {
      const metric = missing[cursor++];
      if (!charts.value[metric] || (!charts.value[metric].result && !charts.value[metric].loading)) {
        await store.loadMetric(metric).catch(() => {});
      }
    }
  };
  void Promise.all(Array.from({ length: Math.min(4, missing.length) }, worker));
}
watch([selectedKey, rangeHours, stat, period, () => catalog.value.length],
  () => prefetchKpis(), { immediate: true });
/* 索引级时序随实例/时间窗变化重拉（服务端已做权限与范围校验）。 */
watch([selectedKey, rangeHours], () => { void store.loadIndexSeries(); }, { immediate: true });
function chartEvents(metric: string): { t: number; label: string; level: string }[] {
  const snap = alarms.value;
  if (!snap) return [];
  const seen = new Set<string>();
  const out: { t: number; label: string; level: string }[] = [];
  const all: CloudAlarmEvent[] = [...(snap.active ?? []), ...(snap.history ?? [])];
  for (const e of all) {
    if (e.metric && e.metric !== metric) continue;
    const t = Number(e.lastMs || e.startMs || 0);
    if (!t) continue;
    const key = String(e.id || `${e.ruleId || ''}|${t}`);
    if (seen.has(key)) continue;
    seen.add(key);
    const levelText = String(e.level || '').toLowerCase();
    out.push({
      t,
      level: levelText.includes('crit') ? 'CRIT' : 'WARN',
      label: `${e.ruleName || e.metricLabel || '云告警'}${e.content ? ' · ' + e.content : ''}`,
    });
  }
  return out;
}
function alarmTone(level?: string | null): 'r' | 'y' | 'n' {
  const s = String(level || '').toLowerCase();
  if (s.includes('crit') || s === 'r' || s === 'alarm') return 'r';
  if (s.includes('warn') || s === 'y') return 'y';
  return 'n';
}
function ruleCondition(r: CloudAlarmRule): string {
  const values = Object.values(r.thresholds || {});
  if (values.length) return String(values[0]);
  if (r.metric) return `${r.metric} ${r.operator || ''} ${r.threshold || ''}`.trim();
  return '';
}
function ruleTip(r: CloudAlarmRule): string {
  const parts: string[] = [];
  if (r.scope === 'namespace') parts.push('作用于整个 acs_elasticsearch 命名空间');
  else if (r.scope === 'default-policy') parts.push('云厂商默认策略（覆盖符合条件实例）');
  else if (r.scope) parts.push('作用域 ' + r.scope);
  if (r.enabled === false) parts.push('已停用');
  if (r.state) parts.push('状态 ' + r.state);
  for (const [level, text] of Object.entries(r.thresholds || {})) {
    parts.push(`${cloudAlarmLevelText(level)}：${text}`);
  }
  if (r.dimensions) parts.push('维度 ' + r.dimensions);
  return parts.join('；') || '云告警规则';
}
function cloudAlarmLevelText(level: string): string {
  if (level === 'critical') return '严重';
  if (level === 'warn') return '警告';
  if (level === 'info') return '提示';
  if (level === 'condition') return '条件';
  return level;
}
function dimGroups(d: CloudMetricDef): string[][] {
  const groups = d.dimensionGroups?.length ? d.dimensionGroups
    : (d.dimensions?.length ? [d.dimensions] : []);
  return groups.filter(g => g && g.length);
}
/** 目录行的类型徽标：显示中文，技术值只留在 title 里（用户读不懂 `app`/`other`）。 */
function kindLabel(kind?: string): string {
  switch (String(kind || '')) {
    case 'cluster': return '集群';
    case 'node': return '节点';
    case 'index': return '索引';
    case 'app': return '应用维度';
    case 'other': return '其他';
    default: return String(kind || '—');
  }
}
/** 服务端可自动补全的维度（阿里 clusterId、腾讯 uInstanceId/appid/vip/vport）。 */
function autoDimOf(dim: string): boolean {
  return /^(clusterId|uInstanceId|appid|vip|vport)$/i.test(dim);
}
function metricTip(d: CloudMetricDef): string {
  const parts = ['维度：' + ((d.dimensions || []).join('+') || '无')];
  if (d.periods) parts.push('周期：' + d.periods + 's');
  if (d.stats?.length) parts.push('口径：' + d.stats.map(cloudStatLabel).join('/'));
  const groups = dimGroups(d);
  if (groups.length > 1 || (groups[0] && groups[0].length > 1)) {
    parts.push('维度组合：' + groups.map(g => g.join('+')).join(' / '));
  }
  const auto = (d.dimensions || []).filter(autoDimOf);
  if (auto.length) parts.push('自动补全：' + auto.join('、'));
  const manual = (d.dimensions || []).filter(x => !autoDimOf(x));
  if (manual.length) parts.push('需手填：' + manual.join('、') + '（厂商仅在账号侧提供）');
  else if (!d.instanceScoped) parts.push('不按实例维度采集，需要手动填维度');
  return parts.join('；');
}
function chartMetric(chartKey: string) { return store.charts[chartKey]?.metric || chartKey; }
function seriesOf(chartKey: string) {
  const metric = chartMetric(chartKey);
  return [...store.seriesFor(chartKey), ...store.localSeriesFor(metric)];
}
const compareStateText = computed(() => {
  if (!selected.value?.link || !store.compareLocal) return '';
  if (store.localLoading) return '本地对照加载中';
  if (store.localError) return '本地对照失败';
  if (!store.localPointCount) return '本地无采样';
  return `本地 ${store.localPointCount} 点`;
});
const compareTip = computed(() => {
  const conn = selected.value?.link?.connName || '';
  const base = `与连接 ${conn} 的服务端历史采样做同窗近似对照；本地为虚线`;
  return store.localError ? `${base}。${store.localError}` : base;
});
function copyEndpoint(endpoint: string) { void copyText(endpoint); }
function clearExtra() {
  for (const m of extraMetrics.value) {
    store.dropChart(m.key);
    if (expandedMetric.value === m.key) expandedMetric.value = '';
  }
  extraMetrics.value = [];
}
function removeExtra(key: string) {
  store.dropChart(key);
  if (expandedMetric.value === key) expandedMetric.value = '';
  extraMetrics.value = extraMetrics.value.filter(m => m.key !== key);
}
function parseDims(): Record<string, string> | undefined {
  dimsError.value = '';
  const text = dimsText.value.trim();
  if (!text) return undefined;
  try {
    const parsed = JSON.parse(text);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) throw new Error('必须是 JSON 对象');
    const out: Record<string, string> = {};
    for (const [k, v] of Object.entries(parsed)) out[k] = String(v);
    return out;
  } catch (e: any) {
    dimsError.value = '维度 JSON 不合法：' + String(e?.message || e);
    return undefined;
  }
}
function editableDims(d: CloudMetricDef): string[] {
  return (d.dimensions || []).filter(dim => !isAutoCloudDimension(dim));
}
function needsDimensionChoice(d: CloudMetricDef): boolean {
  return editableDims(d).length > 0;
}
function dimensionOptions(dim: string, metric?: string) {
  return store.dimensionValues(dim, metric).map(v => ({ label: v, value: v }));
}
function dimsLabel(dims?: Record<string, string>): string {
  if (!dims) return '';
  return Object.entries(dims).map(([k, v]) => `${k}=${v}`).join(' · ');
}
function chartKeyFor(metric: string, dims?: Record<string, string>): string {
  if (!dims || !Object.keys(dims).length) return metric;
  const tail = Object.entries(dims).sort(([a], [b]) => a.localeCompare(b)).map(([k, v]) => `${k}=${v}`).join('&');
  return `${metric}|${tail}`;
}
function isMetricAdded(metric: string): boolean {
  return Object.values(charts.value).some(s => s.metric === metric);
}
async function openDimensions(d: CloudMetricDef) {
  if (dimEditor.value === d.name) { dimEditor.value = ''; return; }
  dimEditor.value = d.name;
  dimDraft.value = { ...(dimHistory.value[d.name] || {}) };
  await nextTick();
  document.querySelector('.cm-dim-editor')?.scrollIntoView({ block: 'nearest' });
  void store.probeDimensionValues(d.name, editableDims(d));
}
function setDim(dim: string, value: any) {
  dimDraft.value = { ...dimDraft.value, [dim]: String(value || '') };
}
function pickMetric(d: CloudMetricDef) {
  if (needsDimensionChoice(d)) openDimensions(d);
  else addMetric(d);
}
function addMetric(d: CloudMetricDef, dimsOverride?: Record<string, string>) {
  const jsonDims = parseDims();
  if (dimsError.value) return;
  const merged: Record<string, string> = {};
  for (const [k, v] of Object.entries(dimsOverride || {})) {
    if (String(v || '').trim()) merged[k] = String(v).trim();
  }
  Object.assign(merged, jsonDims || {});
  const key = chartKeyFor(d.name, merged);
  const hasDims = Object.keys(merged).length > 0;
  /* 无附加维度且该指标已在某个分组里：切到那一组并把它滚进视野（全量目录下不能静默无反应）。 */
  if (!hasDims) {
    const group = store.curatedGroups.find(g => g.metrics.includes(d.name));
    if (group) {
      switchGroup(group.key);
      const need = group.metrics.indexOf(d.name) + 1;
      while (store.chartLimit(group.key) < need) store.moreCharts(group.key);
      void nextTick(() => {
        const el = [...document.querySelectorAll('.cm-chart')]
          .find(n => (n.querySelector('.hc-tt')?.textContent || '').includes(store.chartMeta(d.name).title));
        el?.scrollIntoView({ behavior: 'smooth', block: 'center' });
      });
      return;
    }
  }
  if (!hasDims && charts.value[key]) return;
  if (!extraMetrics.value.some(m => m.key === key)
    && !(key === d.name && !!Object.values(charts.value).find(s => s.metric === d.name && !s.dimensions))) {
    extraMetrics.value = [...extraMetrics.value, {
      key, metric: d.name, dimensions: hasDims ? merged : undefined,
    }];
  }
  void store.loadMetric(d.name, hasDims ? merged : undefined, key);
}
function confirmDimensions(d: CloudMetricDef) {
  const dims: Record<string, string> = {};
  for (const [k, v] of Object.entries(dimDraft.value)) {
    if (String(v || '').trim()) dims[k] = String(v).trim();
  }
  dimHistory.value = { ...dimHistory.value, [d.name]: dims };
  addMetric(d, dims);
  dimEditor.value = '';
}
function toggleNodeFilter() {
  emit('filter-nodes', props.filterActive ? null : [...localHitNodes.value]);
}
function focusNode(n: CloudNode) {
  const name = nodeLabel(n);
  if (!name) return;
  store.selectedNode = name;
  emit('focus-node', name);
}
/* 云 → 连接：切到这条连接（父级负责切目标与导航，口径与「切到此连接」一致）。 */
function openLive(connId: string, connName: string) {
  emit('switch-conn', connId, connName);
  emit('open-live', connId);
}
function refresh() {
  void store.loadInventory(true);
  if (selected.value) void store.reloadCharts();
}
function syncToActive() {
  const id = props.activeTarget || '';
  if (!id) return;
  for (const p of providers.value) {
    for (const i of p.instances ?? []) {
      if (i.link?.connId === id) {
        if (keyOf(i) !== selectedKey.value) void store.select(i);
        return;
      }
    }
  }
}

function closeExpanded(e?: KeyboardEvent) {
  if (!e || e.key === 'Escape') expandedMetric.value = '';
}

onMounted(async () => {
  if (store.serverOnly) return;
  window.addEventListener('keydown', closeExpanded, true);
  /* 清单加载前的身份等待下沉到 store（loadInventory 内部），这里不再重复计时。 */
  await store.loadInventory();
  syncToActive();
  timer = setInterval(() => {
    if (document.hidden || !open.value || !auto.value) return;
    void store.loadInventory(false);
    if (selected.value) void store.reloadCharts();
  }, 60_000);
});
onBeforeUnmount(() => {
  if (timer) clearInterval(timer);
  timer = null;
  metricView.value = 'cluster';
  expandedMetric.value = '';
  expandedMetric.value = '';
  window.removeEventListener('keydown', closeExpanded, true);
  emit('filter-nodes', null);
});
watch(() => props.activeTarget, syncToActive);
watch(() => store.selectedKey, () => {
  extraMetrics.value = [];
  showCatalog.value = false;
  metricView.value = 'cluster';
  expandedMetric.value = '';
  dimEditor.value = '';
  emit('filter-nodes', null);
});
</script>

<style scoped>
.cm-expand-mask { position: fixed; inset: 0; z-index: calc(var(--z-ctx) - 1); background: var(--mask); }
.cm {
  border: 0;
  border-top: 1px solid var(--line);
  background: transparent;
  overflow: visible;
}
.cm-hd {
  display: flex; align-items: center; justify-content: space-between; gap: var(--sp-3);
  padding: var(--sp-2h) 0;
  border-bottom: 1px solid var(--line);
  background: transparent;
}
.cm-closed .cm-hd { border-bottom: 0; }
.cm-tt { display: flex; align-items: center; gap: var(--sp-2h); min-width: 0; }
.cm-ic {
  width: 26px; height: 26px; border-radius: var(--r-m);
  display: inline-flex; align-items: center; justify-content: center;
  color: var(--dv-cyan); background: color-mix(in srgb, var(--dv-cyan) 12%, transparent);
  border: 1px solid color-mix(in srgb, var(--dv-cyan) 24%, transparent);
}
.cm-tt-tx { display: flex; align-items: baseline; gap: var(--sp-2); min-width: 0; }
.cm-tt-tx b { font-size: var(--fs-md); color: var(--tx0); }
.cm-sub { font-size: var(--fs-xs); color: var(--tx2); white-space: nowrap; }
.cm-sum { font-size: var(--fs-xs); color: var(--tx2); margin-left: var(--sp-2); white-space: nowrap; }
.cm-sum b { color: var(--tx1); font-weight: 600; }
.cm-sum .cm-linked { color: var(--ok); }
.cm-acts { display: flex; align-items: center; gap: var(--sp-1h); flex: none; }

.cm-live-stamp {
  display: inline-flex; align-items: center; gap: 4px;
  font-size: var(--fs-2xs); color: var(--ok);
  padding: 1px 7px; border-radius: 999px;
  background: var(--ok-soft); border: 1px solid var(--ok-line);
  white-space: nowrap;
}
.cm-live-stamp.paused { color: var(--tx2); background: var(--bg2); border-color: var(--line); }
.cm-live-stamp .pulse { animation: cm-pulse 1.8s ease-in-out infinite; }
.cm-icon-btn { width: 28px; height: 28px; padding: 0; justify-content: center; }
.cm-chev { transition: transform .16s ease; }
.cm-chev.open { transform: rotate(180deg); }
.spin { animation: cm-spin 1s linear infinite; }
@keyframes cm-spin { to { transform: rotate(360deg); } }

.cm-body { padding: var(--sp-2h) 0 0; display: flex; flex-direction: column; gap: var(--sp-2h); }

/* 专属页面正式布局：左实例栏 + 右观测工作区（不再把实例卡铺满整页） */
.cm-split .cm-body { padding: 0; }
.cm-g-n { font-style: normal; margin-left: 5px; font-size: var(--fs-2xs); color: var(--tx2); font-family: var(--mono); }
.cm-seg button.on .cm-g-n { color: var(--ac-hi); }
.cm-chart-more { display: flex; justify-content: center; gap: var(--sp-2); flex-wrap: wrap; padding: var(--sp-2) 0 0; }
.cm-chart-boot-hd { display: flex; align-items: center; gap: 5px; font-size: var(--fs-2xs); color: var(--tx2); padding: 2px 0 6px; }
.cm-boot-pulse { color: var(--info); animation: cmBootPulse 1.2s ease-in-out infinite; }
@keyframes cmBootPulse { 0%, 100% { opacity: .35; } 50% { opacity: 1; } }
.cm-split .cm-hd { border-bottom: 1px solid var(--line); padding-bottom: var(--sp-2); margin-bottom: var(--sp-2); }
/* 页面形态：实例横条 + 全宽主区（官方控制台同构：实例切换在顶部，下面是 KPI 与图表栅格） */
.cm-split-body.split { display: flex; flex-direction: column; gap: var(--sp-2h); align-items: stretch; }
.cm-rail-strip {
  display: flex; align-items: center; gap: var(--sp-1h); flex-wrap: wrap;
  padding: 6px 8px; border: 1px solid var(--line); border-radius: var(--r-m); background: var(--bg1);
}
.cm-rail-chip {
  display: inline-flex; align-items: center; gap: 6px; max-width: 260px;
  height: 28px; padding: 0 9px; border: 1px solid var(--line); border-radius: var(--r-s);
  background: var(--bg2); color: var(--tx1); cursor: pointer;
  transition: border-color .12s ease, background .12s ease;
}
.cm-rail-chip:hover { border-color: var(--line-hover); background: var(--bg3); }
.cm-rail-chip.sel { background: var(--dv-blue-soft); border-color: color-mix(in srgb, var(--dv-blue) 48%, var(--line)); color: var(--tx0); }
.cm-rail-chip.active { border-color: var(--ok-line); }
.cm-rail-nm { font-size: var(--fs-xs); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cm-rail-pv { font-size: var(--fs-2xs); color: var(--tx2); border: 1px solid var(--line); border-radius: var(--r-s); padding: 0 3px; line-height: 14px; flex: 0 0 auto; }
.cm-rail-link { display: inline-flex; color: var(--dv-blue); }
.cm-rail-link.live { color: var(--ok); }
.cm-rail-empty { padding: 4px 8px; font-size: var(--fs-2xs); color: var(--tx2); }
.cm-main { min-width: 0; display: flex; flex-direction: column; gap: var(--sp-2h); }
.cm-split .cm-provider-rail > .cm-provider-hd { padding-top: 0; }
/* 官方同款 KPI 数字条：数字大、标签小、可点跳到对应图表 */
/* KPI 条:按「整行放得下」定列数,14 卡在桌面宽档排 7×2,逐档降到 7/6/5/4/3/2 列,
   不留 1~2 卡的残行;数字是整体的,列太窄会折行(曾出现 113/6、0./7%)。 */
.cm-kpis { display: grid; grid-template-columns: repeat(7, minmax(0, 1fr)); gap: var(--sp-1h); align-content: start; }
@media (max-width: 1500px) { .cm-kpis { grid-template-columns: repeat(6, minmax(0, 1fr)); } }
@media (max-width: 1280px) { .cm-kpis { grid-template-columns: repeat(5, minmax(0, 1fr)); } }
@media (max-width: 1100px) { .cm-kpis { grid-template-columns: repeat(4, minmax(0, 1fr)); } }
@media (max-width: 900px)  { .cm-kpis { grid-template-columns: repeat(3, minmax(0, 1fr)); } }
@media (max-width: 660px)  { .cm-kpis { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 420px)  { .cm-kpis { grid-template-columns: 1fr; } }
.cm-kpi {
  min-width: 0; display: flex; flex-direction: column; gap: 1px; align-items: flex-start;
  padding: 7px 10px; border: 1px solid var(--line); border-radius: var(--r-m);
  background: var(--bg1); cursor: pointer; text-align: left;
  transition: border-color .12s ease, background .12s ease;
}
.cm-kpi:hover { border-color: var(--line-hover); background: var(--bg3); }
.cm-kpi.active { border-color: color-mix(in srgb, var(--dv-blue) 45%, var(--line)); background: var(--dv-blue-soft); }
.cm-kpi-k { font-size: var(--fs-2xs); color: var(--tx2); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 100%; }
.cm-kpi-v { max-width: 100%; font-size: var(--fs-num); line-height: 1.15; color: var(--tx0); font-variant-numeric: tabular-nums;
  white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.cm-kpi-v.ok { color: var(--ok); }
.cm-kpi-v.warn { color: var(--warn); }
.cm-kpi-v.err { color: var(--err); }
.cm-kpi-s { font-size: var(--fs-2xs); color: var(--tx2); }
/* KPI 迷你走势：贴卡底整宽，作为数字的形（值色不动，线用弱色以免和状态色打架）。
   卡片 padding 7/10 → 负外边距抵到圆角内边界；1px 净高余量防溢出撑高卡片。 */
.cm-kpi-spark {
  display: block; width: calc(100% + 20px); height: 16px; margin: 1px -10px -7px;
  color: color-mix(in srgb, var(--tx2) 70%, transparent); overflow: visible;
}
.cm-kpi-spark path { fill: none; stroke: currentColor; stroke-width: 1.25; stroke-linejoin: round; stroke-linecap: round; vector-effect: non-scaling-stroke; }
.cm-kpi.active .cm-kpi-spark { color: color-mix(in srgb, var(--dv-blue) 70%, transparent); }
@media (max-width: 1100px) {
  .cm-rail-strip { max-height: 148px; overflow: auto; }
}
.cm-boundary {
  display: flex; gap: var(--sp-2h); align-items: flex-start;
  padding: 12px; border-radius: var(--r-m);
  background: var(--bg2); border: 1px dashed var(--line-strong); color: var(--tx1);
}
.cm-boundary b { display: block; color: var(--tx0); font-size: var(--fs-sm); }
.cm-boundary p { margin: 2px 0 0; font-size: var(--fs-xs); color: var(--tx2); }
.cm-skeleton { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: var(--sp-2h); }

.cm-provider { border: 0; background: transparent; }
.cm-provider + .cm-provider { margin-top: var(--sp-3); }
.cm-provider-hd {
  display: flex; align-items: center; gap: var(--sp-2); padding: var(--sp-1h) 0;
  background: transparent;
  border-bottom: 1px solid var(--line);
}
.cm-provider-mark {
  width: 20px; height: 20px; border-radius: var(--r-s);
  display: inline-flex; align-items: center; justify-content: center;
  font-size: var(--fs-2xs); font-weight: 650; color: var(--cm-accent);
  border: 1px solid color-mix(in srgb, var(--cm-accent) 40%, transparent);
  background: color-mix(in srgb, var(--cm-accent) 10%, transparent);
}
.cm-provider-hd b { font-size: var(--fs-sm); color: var(--tx0); }
.cm-provider-regions { font-size: var(--fs-2xs); color: var(--tx2); }
.cm-provider-count { margin-left: auto; font-size: var(--fs-2xs); color: var(--tx2); }
.cm-unconfigured {
  display: flex; align-items: center; gap: var(--sp-2); padding: var(--sp-2h);
  font-size: var(--fs-xs); color: var(--tx2); background: var(--bg1);
  border: 1px dashed var(--line-strong); border-radius: var(--r-m); margin-top: var(--sp-2);
}
.cm-unconfigured.err { color: var(--err); }
.cm-warn-line { display: flex; align-items: center; gap: var(--sp-1h); padding: var(--sp-1) 0; color: var(--warn); font-size: var(--fs-2xs); }

.cm-inst-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(300px, 1fr)); gap: var(--sp-2h); padding: var(--sp-2) 0 0; }
.cm-inst {
  border: 1px solid var(--line); border-radius: var(--r-m); padding: 9px 10px;
  background: var(--bg1); cursor: pointer; min-width: 0;
  transition: border-color .14s ease, background .14s ease, transform .14s ease, box-shadow .14s ease;
}
.cm-inst:hover { border-color: var(--line-strong); background: var(--bg2); transform: translateY(-1px); }
.cm-inst.sel { border-color: color-mix(in srgb, var(--dv-blue) 55%, var(--line)); background: color-mix(in srgb, var(--dv-blue) 7%, var(--bg1)); }
.cm-inst.active { border-color: var(--ok-line); background: var(--ok-soft); }
.cm-inst-top { display: flex; align-items: center; gap: var(--sp-1h); min-width: 0; }
.cm-dot { width: 7px; height: 7px; border-radius: 50%; flex: none; background: var(--tx2); }
.cm-dot.g { background: var(--ok); }
.cm-dot.y { background: var(--warn); }
.cm-dot.r { background: var(--err); }
.cm-inst-name { font-size: var(--fs-sm); color: var(--tx0); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cm-inst-ver { margin-left: auto; font-size: var(--fs-2xs); color: var(--tx2); font-family: var(--mono); flex: none; }
.cm-inst-meta { display: flex; gap: var(--sp-2); margin-top: 4px; font-size: var(--fs-2xs); color: var(--tx2); }
.cm-inst-status { color: var(--tx1); }
.cm-inst-link { display: flex; align-items: center; gap: var(--sp-1h); margin-top: 7px; min-height: 20px; }
.cm-link-chip {
  display: inline-flex; align-items: center; gap: 3px; max-width: 190px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
  font-size: var(--fs-2xs); color: var(--dv-blue); background: var(--dv-blue-soft);
  border: 1px solid var(--info-line);
  border-radius: 999px; padding: 1px 7px;
}
.cm-link-chip.live { color: var(--ok); border-color: var(--ok-line); background: var(--ok-soft); }
.cm-link-chip.live::before { content: ''; width: 5px; height: 5px; border-radius: 50%; background: var(--ok); animation: cm-pulse 1.6s ease-in-out infinite; }
@keyframes cm-pulse { 50% { opacity: .25; } }
.cm-link-by { font-size: var(--fs-2xs); color: var(--tx2); white-space: nowrap; }
.cm-link-none { display: inline-flex; align-items: center; gap: 3px; font-size: var(--fs-2xs); color: var(--tx2); }
.cm-mini-btn { padding: 1px 7px; height: 20px; font-size: var(--fs-2xs); margin-left: auto; }

.cm-detail { border: 0; border-top: 1px solid var(--line); margin-top: var(--sp-3); background: transparent; }
.cm-detail-hd { display: flex; align-items: center; justify-content: space-between; gap: var(--sp-2); flex-wrap: wrap; padding: var(--sp-2) 0; border-bottom: 1px solid var(--line); }
.cm-detail-tt { display: flex; align-items: center; gap: var(--sp-2); min-width: 0; flex-wrap: wrap; }
.cm-detail-mark {
  width: 22px; height: 22px; border-radius: var(--r-s); display: inline-flex; align-items: center; justify-content: center;
  font-size: var(--fs-2xs); font-weight: 650; color: var(--cm-accent);
  background: color-mix(in srgb, var(--cm-accent) 10%, transparent);
  border: 1px solid color-mix(in srgb, var(--cm-accent) 38%, transparent);
}
.cm-detail-tt b { font-size: var(--fs-md); color: var(--tx0); }
.cm-detail-id { font-size: var(--fs-2xs); color: var(--tx2); overflow-wrap: anywhere; max-width: 100%; }
.cm-detail-acts { display: flex; align-items: center; gap: var(--sp-1h); flex-wrap: wrap; }
.cm-link-strong { display: inline-flex; align-items: center; gap: 4px; font-size: var(--fs-xs); color: var(--ok); }
.cm-detail-meta { display: flex; align-items: center; gap: var(--sp-3); flex-wrap: wrap; padding: var(--sp-1) 0 var(--sp-1h); border-bottom: 1px solid var(--line); font-size: var(--fs-2xs); color: var(--tx2); }
.cm-detail-meta > span { display: inline-flex; align-items: center; gap: 4px; }
.cm-detail-note { color: var(--warn); }

.cm-alarms {
  display: flex; flex-direction: column; gap: 5px;
  margin: var(--sp-2) 0 0; padding: 8px 10px;
  border: 1px solid var(--line); border-radius: var(--r-m); background: var(--bg1);
}
.cm-alarms.alert { border-color: color-mix(in srgb, var(--err) 38%, var(--line)); }
.cm-alarms-hd { display: flex; align-items: center; gap: var(--sp-2); flex-wrap: wrap; }
.cm-alarms-title { display: inline-flex; align-items: center; gap: 4px; font-size: var(--fs-xs); font-weight: 600; color: var(--tx0); }
.cm-alarms-sum { display: inline-flex; align-items: center; gap: var(--sp-1h); font-size: var(--fs-2xs); color: var(--tx2); }
.cm-alarms-sum em { font-style: normal; }
.cm-alarms-active { color: var(--err); }
.cm-alarms-ok { color: var(--ok); }
.cm-alarms-stamp { font-size: var(--fs-2xs); color: var(--tx2); white-space: nowrap; }
.cm-alarms-spacer { flex: 1; }
.cm-alarms-range button { padding: 1px 7px; }
.cm-alarms-load { padding: 2px 0; }
.cm-alarms-err { display: flex; align-items: center; gap: 4px; color: var(--err); font-size: var(--fs-2xs); }
.cm-alarms-empty { font-size: var(--fs-2xs); color: var(--tx2); padding: 1px 0; }
.cm-alarms-note { color: var(--warn); }
.cm-alarms-active-list { display: flex; flex-direction: column; gap: 1px; }
.cm-alarm-row { display: flex; align-items: center; gap: var(--sp-2); min-width: 0; padding: 1px 0; font-size: var(--fs-2xs); }
.cm-alarm-dot { width: 6px; height: 6px; border-radius: 50%; flex: none; background: var(--tx2); }
.cm-alarm-dot.r { background: var(--err); }
.cm-alarm-dot.y { background: var(--warn); }
.cm-alarm-dot.n { background: var(--tx2); }
.cm-alarm-name { color: var(--tx0); font-weight: 600; white-space: nowrap; }
.cm-alarm-meta { color: var(--tx2); min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cm-alarm-time { margin-left: auto; flex: none; color: var(--tx2); font-family: var(--mono); }
.cm-alarm-rules { display: flex; flex-wrap: wrap; gap: 4px 6px; }
.cm-alarm-rule {
  display: inline-flex; align-items: center; gap: 4px; max-width: 100%;
  padding: 1px 6px; border: 1px solid var(--line); border-radius: var(--r-s);
  background: var(--bg2); font-size: var(--fs-2xs); color: var(--tx1);
}
.cm-alarm-rule.off { opacity: .55; }
.cm-alarm-rule-name { max-width: 180px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cm-alarm-cond { max-width: 280px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-style: normal; color: var(--tx2); }
.cm-alarm-hist { display: flex; flex-direction: column; gap: 2px; }
.cm-alarm-hist-hd {
  display: flex; align-items: center; justify-content: space-between;
  padding-top: 3px; border-top: 1px dashed var(--line); font-size: var(--fs-2xs); color: var(--tx2);
}
.cm-dim-groups { margin: -2px 0 var(--sp-2); font-size: var(--fs-2xs); color: var(--tx2); }
.cm-period-sel { width: 92px; }

.cm-nodes { padding: var(--sp-2) 0 0; }
.cm-nodes-hd { display: flex; align-items: baseline; justify-content: space-between; gap: var(--sp-2); }
.cm-nodes-sum { font-size: var(--fs-2xs); color: var(--tx2); }
.cm-node-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(230px, 1fr)); gap: var(--sp-1h); margin-top: 6px; }
.cm-node {
  display: grid; grid-template-columns: 1fr auto; gap: 2px 8px; text-align: left;
  padding: 6px 8px; border-radius: var(--r-s); border: 1px solid var(--line); background: var(--bg1);
  cursor: pointer; transition: border-color .14s ease, background .14s ease;
}
.cm-node:hover:not(:disabled) { border-color: var(--line-strong); background: var(--bg2); }
.cm-node:disabled { cursor: default; opacity: .72; }
.cm-node.hit { border-color: color-mix(in srgb, var(--dv-cyan) 30%, var(--line)); }
.cm-node.focused { border-color: var(--dv-cyan); background: color-mix(in srgb, var(--dv-cyan) 8%, var(--bg1)); }
.cm-node-name { font-size: var(--fs-xs); color: var(--tx0); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-family: var(--mono); }
.cm-node-role { grid-column: 1 / -1; font-size: var(--fs-2xs); color: var(--tx2); }
.cm-node-metrics { grid-column: 1 / -1; display: flex; flex-wrap: wrap; gap: var(--sp-1) var(--sp-2); font-size: var(--fs-2xs); color: var(--tx1); }
.cm-node-metrics em { font-style: normal; }
.cm-node .pill { justify-self: end; grid-row: 1; }

/* 扩展观测（索引/分片/事件/日志/诊断/E-Mon）：面页签 + 紧凑表格；状态词与配色同全站 pill 语言。 */
.cm-insights { border: 1px solid var(--line); border-radius: var(--r-m); background: var(--bg1); padding: var(--sp-2) var(--sp-2h); }
.cm-insights-hd { display: flex; align-items: center; gap: var(--sp-2); flex-wrap: wrap; }
.cm-insights-title { display: inline-flex; align-items: center; gap: 5px; font-size: var(--fs-xs); color: var(--tx0); font-weight: 600; }
/* 折叠触发：标题本身即按钮（整块可点，箭头与标题同一行），折叠后只留一行状态摘要。 */
.cm-insights-toggle {
  display: inline-flex; align-items: center; gap: 5px; padding: 0; border: 0; background: transparent;
  font-size: var(--fs-xs); color: var(--tx0); font-weight: 600; cursor: pointer; white-space: nowrap;
}
.cm-insights-toggle:hover { color: var(--dv-blue); }
.cm-insights-toggle:focus-visible { outline: 2px solid var(--dv-blue); outline-offset: 2px; border-radius: var(--r-s); }
.cm-insights-folded { display: flex; flex-wrap: wrap; gap: var(--sp-1); padding-top: 6px; }
.cm-insights-folded-chip {
  font-size: var(--fs-2xs); color: var(--tx2); background: var(--bg2);
  border: 1px solid var(--line); border-radius: var(--r-s); padding: 1px 6px;
}
.cm-insights-sum { font-size: var(--fs-2xs); color: var(--tx2); }
.cm-insights-load { padding: 6px 0; }
.cm-insight-tabs { display: flex; align-items: center; gap: var(--sp-1); flex-wrap: wrap; margin-top: 6px; }
.cm-insight-tab {
  display: inline-flex; align-items: center; gap: 5px; height: 26px; padding: 0 9px;
  border: 1px solid var(--line); border-radius: var(--r-s); background: var(--bg2);
  color: var(--tx1); font-size: var(--fs-2xs); cursor: pointer;
}
.cm-insight-tab:hover { border-color: var(--line-hover); background: var(--bg3); }
.cm-insight-tab.on { border-color: var(--info-line); background: var(--dv-blue-soft); color: var(--tx0); }
.cm-insight-n { font-style: normal; font-size: var(--fs-2xs); color: var(--tx2); font-variant-numeric: tabular-nums; }
.cm-insight-n.st-data { color: var(--ok); }
.cm-insight-n.st-unavailable { color: var(--wn); }
.cm-insight-n.st-empty { color: var(--tx2); }
.cm-insight-body { margin-top: 6px; }
.cm-insight-note { margin: 0 0 6px; font-size: var(--fs-2xs); color: var(--tx2); }
.cm-insight-note.warn { color: var(--wn); }
.cm-insight-more { display: flex; align-items: center; justify-content: space-between; gap: var(--sp-2); padding-top: 6px; font-size: var(--fs-2xs); color: var(--tx2); }
.cm-chart-bar { display: flex; align-items: center; gap: var(--sp-2); flex-wrap: wrap; padding: var(--sp-2) 0 0; }
.cm-seg button { padding: 2px 8px; font-size: var(--fs-2xs); }
.cm-node-sel { width: 190px; }
/* 分组选择器是一个整体:标签与下拉必须同行,且整体不被换行拆开
   (曾出现「分组」掉到下一行单独悬挂、与时间窗视觉割裂)。 */
.cm-group-pick { display: inline-flex; align-items: center; gap: var(--sp-1); flex: 0 0 auto; white-space: nowrap; }
.cm-group-pick .cm-filter-label { margin-left: 0; }
.cm-group-sel { width: 148px; flex: 0 0 auto; }
.cm-filter-label { font-size: var(--fs-2xs); color: var(--tx2); margin-left: var(--sp-1); }
.cm-compare { font-size: var(--fs-2xs); }
.cm-compare-state { font-size: var(--fs-2xs); color: var(--tx2); white-space: nowrap; }
.cm-compare-state.err { color: var(--err); }
.cm-compare-state.loading { color: var(--ac-hi); }
.cm-catalog-toggle { margin-left: auto; }
.cm-count { font-style: normal; color: var(--tx2); font-size: var(--fs-2xs); }
.cm-note-line { padding: 4px 12px; font-size: var(--fs-2xs); color: var(--tx2); display: flex; align-items: center; gap: 4px; }
.cm-note-line.err { color: var(--err); }

.cm-catalog { margin: var(--sp-2) 0 0; border: 1px solid var(--line); border-radius: var(--r-m); background: var(--bg1); }
.cm-catalog-hd { display: flex; align-items: center; gap: var(--sp-2); padding: 7px 8px; border-bottom: 1px solid var(--line); flex-wrap: wrap; }
.cm-search { width: 260px; }
.cm-kind-seg button { padding: 1px 7px; font-size: var(--fs-2xs); }
.cm-emon-seg { flex-wrap: wrap; }
.cm-emon-seg button .cm-count { margin-left: var(--sp-1); }
.cm-scoped { font-size: var(--fs-2xs); }
.cm-catalog-total { margin-left: auto; font-size: var(--fs-2xs); color: var(--tx2); }
.cm-dims { display: flex; align-items: center; gap: var(--sp-2); padding: 6px 8px; border-bottom: 1px solid var(--line); }
.cm-dims-input { max-width: 520px; }
.cm-dims-err { font-size: var(--fs-2xs); color: var(--err); }
.cm-metric-tr { cursor: pointer; font-size: var(--fs-2xs); }
.cm-metric-tr.added { opacity: .62; }
.cm-metric-act { text-align: center; }
.cm-dim-editor-tr > td { padding: 0; }
.cm-dim-need { color: var(--ac-hi); border: 1px solid var(--info-line); background: var(--dv-blue-soft); border-radius: var(--r-s); padding: 0 4px; line-height: 16px; white-space: nowrap; }
.cm-dim-editor { padding: var(--sp-2) 10px; background: var(--bg2); }
.cm-dim-edit-hd { display: flex; align-items: center; justify-content: space-between; gap: var(--sp-2); margin-bottom: var(--sp-2); }
.cm-dim-auto { font-size: var(--fs-2xs); color: var(--tx2); }
/* 维度名后的「自动」角标：标出服务端会按实例事实补全的维度，避免用户以为必须手填。 */
.cm-dim-auto-tag {
  font-style: normal; margin-left: 4px; padding: 0 3px; border-radius: var(--r-s);
  font-size: var(--fs-2xs); line-height: 13px; color: var(--tx2);
  background: var(--bg3); border: 1px solid var(--line);
}
.cm-dim-edit-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(190px, 1fr)); gap: var(--sp-2); }
.cm-dim-field { display: flex; flex-direction: column; gap: 3px; min-width: 0; font-size: var(--fs-2xs); color: var(--tx2); }
.cm-dim-field > span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cm-dim-none { font-size: var(--fs-2xs); color: var(--tx2); }
.cm-dim-actions { display: flex; align-items: center; justify-content: flex-end; gap: var(--sp-2); margin-top: var(--sp-2); flex-wrap: wrap; }
.cm-dim-note { margin-right: auto; font-size: var(--fs-2xs); color: var(--tx2); }
.cm-dim-chip { max-width: 58%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--ac-hi); font-size: var(--fs-2xs); }
.cm-metric-name { color: var(--tx0); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cm-metric-label { color: var(--tx2); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cm-metric-unit { color: var(--tx2); }
.cm-added-ic { color: var(--ok); }
.cm-catalog-more { padding: 6px 8px; font-size: var(--fs-2xs); color: var(--tx2); text-align: center; }
.cm-charts { padding: 0; }
.cm-group-hd { display: flex; align-items: center; justify-content: space-between; margin: 9px 0 4px; }
/* 三列紧凑栅格（官方控制台同款密度）：auto-fit 让窄档自动减列，不写死列数。 */
/* 固定列数,按断点 4/3/2/1:默认 12 张图恰好 3×4,不出现 1920 下 5+5+2 那种末行只剩两张的残缺排布。
   宽屏也不再继续加列——卡片变宽比多出一列更易读。 */
.cm-chart-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: var(--sp-2h); align-items: stretch; }
.cm-chart {
  min-width: 0; height: 100%; display: flex; flex-direction: column; justify-content: space-between;
  border: 1px solid var(--line-strong); border-radius: var(--r-m);
  background: var(--bg1); padding: var(--sp-2) var(--sp-2h) var(--sp-1);
  transition: border-color .14s ease, background .14s ease, box-shadow .14s ease;
}
.cm-chart > :deep(.hc) { flex: 1 1 auto; }
.cm-chart:hover { border-color: var(--line-hover); background: var(--bg2); box-shadow: 0 2px 10px rgba(0,0,0,.12); }
.cm-chart-empty {
  display: flex; flex-direction: column; flex: 1 1 auto; min-height: 158px;
}
.cm-chart-empty-hd {
  display: flex; align-items: center; justify-content: space-between; gap: var(--sp-1h);
  padding-bottom: var(--sp-1);
}
.cm-chart-empty-tt { font-size: var(--fs-xs); color: var(--muted); font-weight: 500; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cm-chart-empty-tag {
  font-size: var(--fs-2xs); color: var(--tx2); background: var(--bg2);
  border: 1px solid var(--line); border-radius: var(--r-s); padding: 0 6px; white-space: nowrap;
}
.cm-idx-link { color: var(--ac-hi); text-decoration: none; }
.cm-idx-link:hover { text-decoration: underline; }
.cm-chart-load { display: flex; flex-direction: column; gap: 6px; padding: 10px; border: 1px solid var(--line); border-radius: var(--r-m); }
.cm-chart-hd-extra { display: flex; align-items: center; justify-content: space-between; gap: var(--sp-2); padding: 2px 4px; font-size: var(--fs-2xs); color: var(--tx2); }
/* 索引级时序：卡片网格，每卡「索引名 + 四个 KPI + 迷你曲线」。 */
.cm-idx { border: 1px solid var(--line); border-radius: var(--r-m); background: var(--bg1); padding: var(--sp-2) var(--sp-2h); }
.cm-idx-hd { display: flex; align-items: center; gap: var(--sp-2); flex-wrap: wrap; }
.cm-idx-sum { font-size: var(--fs-2xs); color: var(--tx2); }
.cm-idx-body { padding-top: var(--sp-2); }
.cm-idx-degraded { margin: 0 0 var(--sp-2); font-size: var(--fs-2xs); color: var(--tx2); }
.cm-idx-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: var(--sp-2); }
@media (max-width: 1100px) { .cm-idx-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 720px) { .cm-idx-grid { grid-template-columns: 1fr; } }
.cm-idx-card { min-width: 0; border: 1px solid var(--line); border-radius: var(--r-s); background: var(--bg2); padding: 8px 10px; }
.cm-idx-name { font-family: var(--mono); font-size: var(--fs-2xs); color: var(--tx0); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cm-idx-src { margin-left: 5px; padding: 0 4px; border-radius: var(--r-xs); font-style: normal;
  font-size: var(--fs-2xs); line-height: 15px; color: var(--info); border: 1px solid var(--info-line);
  background: var(--info-soft); vertical-align: 1px; }
.cm-idx-toggle { display: inline-flex; align-items: center; gap: 4px; height: 22px; padding: 0 8px;  border-radius: var(--r-xs); font-size: var(--fs-2xs); color: var(--tx2); border: 1px solid var(--line);
  background: transparent; cursor: pointer; }
.cm-idx-toggle:hover { color: var(--tx0); border-color: var(--line2, var(--line)); }
.cm-idx-toggle.on { color: var(--info); border-color: var(--info-line); background: var(--info-soft); }
.cm-idx-views { display: inline-flex; border: 1px solid var(--line); border-radius: var(--r-xs); overflow: hidden; }
.cm-ov-top button { padding: 1px 7px; font-size: var(--fs-2xs); }
.cm-idx-view { height: 22px; padding: 0 9px; border: 0; background: transparent; color: var(--tx2);
  font-size: var(--fs-2xs); cursor: pointer; }
.cm-idx-view + .cm-idx-view { border-left: 1px solid var(--line); }
.cm-idx-view.on { color: var(--tx0); background: var(--bg2); }
.cm-ov { display: grid; grid-template-columns: 1fr 1fr; gap: var(--sp-3); }
@media (max-width: 1100px) { .cm-ov { grid-template-columns: 1fr; } }
.cm-ov-card {
  display: flex; flex-direction: column; gap: var(--sp-1h); min-width: 0;
  border: 1px solid var(--line); border-radius: var(--r-m); background: var(--bg1); padding: var(--sp-2);
}
.cm-ov-hd { display: flex; align-items: baseline; gap: var(--sp-2); margin-bottom: 4px; }
.cm-ov-title { font-size: var(--fs-sm); color: var(--tx0); font-weight: 600; }
.cm-ov-meta { font-style: normal; font-size: var(--fs-2xs); color: var(--tx2); }
.cm-ov-empty { padding: var(--sp-4) 0; text-align: center; font-size: var(--fs-xs); color: var(--tx2); }
.cm-ov-legend { width: 100%; margin-top: 6px; border-collapse: collapse; table-layout: fixed;
  font-size: var(--fs-2xs); font-variant-numeric: tabular-nums; }
.cm-ov-legend th { text-align: right; font-weight: 500; color: var(--tx2); padding: 3px 6px; border-bottom: 1px solid var(--line); }
.cm-ov-legend th:first-child { width: 44%; }
.cm-ov-legend td { text-align: right; color: var(--tx1); padding: 2px 6px; }
.cm-ov-legend th:first-child, .cm-ov-legend td:first-child { text-align: left; }
.cm-ov-nm { display: flex; align-items: center; gap: 6px; min-width: 0; color: var(--tx0); }
.cm-ov-nm i { width: 8px; height: 3px; border-radius: var(--r-xs); flex: 0 0 auto; }
.cm-ov-nm-t { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cm-idx-kpis { display: flex; gap: var(--sp-2); flex-wrap: wrap; margin: 4px 0 2px; }
.cm-idx-kpi { display: inline-flex; align-items: baseline; gap: 3px; font-size: var(--fs-2xs); color: var(--tx2); white-space: nowrap; }
.cm-idx-kpi em { font-style: normal; color: var(--tx2); }
.cm-idx-kpi b { font-size: var(--fs-sm); color: var(--tx0); font-variant-numeric: tabular-nums; }
.cm-idx-kpi i { font-style: normal; color: var(--tx2); }
.cm-idx-flat { font-size: var(--fs-2xs); color: var(--tx2); padding: 6px 0; }
.cm-idx-search { width: 180px; }
.cm-idx-more { display: flex; justify-content: center; padding-top: var(--sp-2); }
.cm-cov-sum { font-size: var(--fs-2xs); color: var(--tx2); white-space: nowrap; }
.cm-cov-err { font-size: var(--fs-2xs); color: var(--err); }
.cm-index-callout { display: flex; align-items: flex-start; gap: 6px; margin: var(--sp-2) 0 0; padding: 8px 10px;
  border: 1px dashed var(--line); border-radius: var(--r-s); background: var(--bg1); font-size: var(--fs-2xs); color: var(--tx2); }
.cm-foot { display: flex; justify-content: space-between; gap: var(--sp-2); flex-wrap: wrap; padding: var(--sp-2) 0 0; font-size: var(--fs-2xs); color: var(--tx2); border-top: 1px solid var(--line); margin-top: var(--sp-2); }

/* 图表列数断点:4 / 3 / 2 / 1。默认 12 张图在桌面上正好 3×4,任何档位都不留残缺末行。 */
@media (max-width: 1280px) { .cm-chart-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); } }
@media (max-width: 960px)  { .cm-chart-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 620px)  { .cm-chart-grid { grid-template-columns: 1fr; } }

@media (max-width: 1100px) {
  .cm-skeleton { grid-template-columns: 1fr; }
  .cm-inst-grid { grid-template-columns: 1fr; }
}
@media (max-width: 720px) {
  .cm-hd { flex-wrap: wrap; row-gap: var(--sp-1h); }
  .cm-tt { flex: 1 1 100%; }
  .cm-tt-tx b { white-space: nowrap; }
  .cm-acts { width: 100%; justify-content: flex-end; }
  .cm-sum, .cm-sub, .cm-provider-regions { display: none; }
  .cm-node-name { white-space: normal; overflow-wrap: anywhere; line-height: 1.3; }
  .cm-node { grid-template-columns: 1fr; }
  .cm-node .pill { justify-self: start; grid-row: auto; }
  .cm-icon-btn { width: 30px; height: 30px; }
  .cm-mini-btn { height: 26px; padding: 0 9px; font-size: var(--fs-xs); }
  .cm-seg button { min-height: 26px; padding: 3px 9px; }
  .cm-search { width: 100%; }
  .cm-metric-unit, .cm-dim-need { display: none; }
  .cm-dim-editor { padding: 8px; }
  .cm-alarms-stamp, .cm-alarm-cond { display: none; }
  .cm-alarms-range button { min-height: 24px; }
  .cm-dim-edit-grid { grid-template-columns: 1fr; }
}
</style>
