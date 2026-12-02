/*
 * Copyright 2026 Meiluan Deng
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.dengmeiluan.esquerystudio.console.multicluster;

import io.github.dengmeiluan.esquerystudio.console.auth.ConsoleConnVisibility;
import io.github.dengmeiluan.esquerystudio.console.auth.ConsolePrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import javax.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 多集群监控历史端点（20260922 批④前端配套）：只读查询服务端定时任务落库的
 * 连接探活快照（{@code esquerystudio_monitor-yyyy.MM.dd}）。
 *
 * <p>路径刻意挂在 {@code /api/monitor-history}（避开 {@code /clusters/}
 * ADMIN 关键字与 {@code /cluster/} 透传白名单），并登记进 overview 页 apiPrefixes——
 * 看得见概览的角色即看得见监控历史，授权随页面走。GET 对 VIEWER 开放（纯只读观测）。</p>
 *
 * @author aicoding
 */
@RestController
@RequestMapping("api/monitor-history")
public class MonitorHistoryController {

    private final MonitorHistoryStore store;
    private final ConnStore connStore;

    public MonitorHistoryController(MonitorHistoryStore store, ConnStore connStore) {
        this.store = store;
        this.connStore = connStore;
    }

    /** 监控历史（timestamp 倒序）。线缆 {records:[...],total:N}，与 ops-audit 同款单点组装 +
     *  {@code total} 供页面分页器算页数（此前固定取最新 200 条、无总数，翻不了页）。 */
    @GetMapping
    public Map<String, Object> history(@RequestParam(required = false) String connId,
                                       @RequestParam(required = false) String status,
                                       @RequestParam(required = false, defaultValue = "200") int size,
                                       @RequestParam(required = false, defaultValue = "0") int from,
                                       @RequestParam(required = false) Long fromMs,
                                       @RequestParam(required = false) Long toMs,
                                       HttpServletRequest request) {
        ConsolePrincipal principal = MonitorRecordVisibility.principal(request);
        ConsoleConnVisibility.Snapshot snap = ConsoleConnVisibility.snapshot(principal, connStore);
        if (connId != null && !connId.trim().isEmpty() && !snap.seesId(connId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "暂无该连接监控历史的访问权限");
        }
        MonitorHistoryStore.Page page = store.page(connId, status, size, from, fromMs, toMs);
        Map<String, Object> out = new LinkedHashMap<>();
        /* 存量文档 connName 是采集当时的旧名/dataId：读时按当前连接目录解析成显示名，
           历史表格/导出与实时表同口径（用户实报「没有按显示名字显示」）。 */
        MonitorConnNames.decorate(page.getRecords(), MonitorConnNames.of(connStore));
        out.put("records", MonitorRecordVisibility.filterByIdentity(page.getRecords(), snap));
        /* total 在行级收口之前由 ES 统计，受限身份会看到自己看不到的连接的条数——
           只对全量可见身份下发精确总数，受限身份省略（前端按「本页满即还有更多」推断）。 */
        if (snap.visibleIds == null) {
            out.put("total", page.getTotal());
        }
        return Collections.unmodifiableMap(out);
    }
}
