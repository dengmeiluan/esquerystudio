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

package io.github.dengmeiluan.esquerystudio.console.cloud;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.dengmeiluan.esquerystudio.console.auth.ConsoleAuthInterceptor;
import io.github.dengmeiluan.esquerystudio.console.auth.ConsoleConnVisibility;
import io.github.dengmeiluan.esquerystudio.console.auth.ConsolePrincipal;
import io.github.dengmeiluan.esquerystudio.console.auth.ConsoleRole;
import io.github.dengmeiluan.esquerystudio.console.multicluster.ConnStore;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import javax.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 云 ES 资产与云监控端点（{@code /internal/es/index/cloud}）。
 *
 * <p>只读：VIEWER 经 live 页面读键可见实例/指标；账户配置面（是否配置、地域）仅 ADMIN。
 * AK/SK 只在服务端属性/环境变量中，响应永不含密钥。观测仍以连接为准，云监控是
 * 匹配后的补充数据面。</p>
 */
@RestController
@RequestMapping("internal/es/index/cloud")
public class CloudMonitorController {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final CloudMonitorService service;
    private final ConnStore connStore;

    public CloudMonitorController(CloudMonitorService service, ConnStore connStore) {
        this.service = service;
        this.connStore = connStore;
    }

    @GetMapping("accounts")
    public Map<String, Object> accounts(HttpServletRequest request) {
        requireAdmin(request);
        return service.accounts();
    }

    @GetMapping("instances")
    public Map<String, Object> instances(@RequestParam(required = false, defaultValue = "false") boolean refresh,
                                         HttpServletRequest request) {
        return service.overview(refresh, visibleConns(request));
    }

    @GetMapping("instances/{provider}/{instanceId}")
    public Map<String, Object> detail(@PathVariable String provider, @PathVariable String instanceId,
                                      HttpServletRequest request) {
        return invoke(new Callable() {
            @Override public Map<String, Object> call() throws CloudProviderException {
                return service.detail(provider, instanceId, visibleConns(request));
            }
        });
    }

    @GetMapping("instances/{provider}/{instanceId}/metrics/catalog")
    public Map<String, Object> catalog(@PathVariable String provider, @PathVariable String instanceId) {
        return invoke(new Callable() {
            @Override public Map<String, Object> call() throws CloudProviderException {
                return service.metricCatalog(provider, instanceId);
            }
        });
    }

    @GetMapping("instances/{provider}/{instanceId}/alarms")
    public CloudAlarmSnapshot alarms(@PathVariable String provider, @PathVariable String instanceId,
                                     @RequestParam(required = false, defaultValue = "24") int hours) {
        try {
            return service.alarms(provider, instanceId, hours);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        } catch (CloudProviderException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, e.getMessage());
        }
    }

    /** 实例侧扩展观测面：索引/分片恢复/事件/日志/诊断/动态配置/E-Mon 大盘，逐面如实报告状态。 */
    @GetMapping("instances/{provider}/{instanceId}/insights")
    public CloudInsightSnapshot insights(@PathVariable String provider, @PathVariable String instanceId) {
        try {
            return service.insights(provider, instanceId);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        } catch (CloudProviderException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, e.getMessage());
        }
    }

    /** 扩展观测面分页（列表类面）：offset/limit 直接下发厂商翻页参数。 */
    @GetMapping("instances/{provider}/{instanceId}/insights/{section}")
    public CloudInsightSnapshot.Section insightsPage(@PathVariable String provider,
                                                     @PathVariable String instanceId,
                                                     @PathVariable String section,
                                                     @RequestParam(required = false, defaultValue = "0") int offset,
                                                     @RequestParam(required = false, defaultValue = "100") int limit) {
        try {
            return service.insightsPage(provider, instanceId, section, offset, limit);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        } catch (CloudProviderException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, e.getMessage());
        }
    }

    /** 阿里云 E-Mon 大盘列表（控制台「高级监控报警」分组）。 */
    @GetMapping("instances/{provider}/{instanceId}/emon/dashboards")
    public Object emonDashboards(@PathVariable String provider, @PathVariable String instanceId) {
        try {
            return service.emonDashboards(provider, instanceId);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        } catch (CloudProviderException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, e.getMessage());
        }
    }

    /** 单个 E-Mon 大盘 JSON（panels/targets/expr，用于枚举全部指标名）。 */
    @GetMapping("instances/{provider}/{instanceId}/emon/dashboards/{uid}")
    public Object emonDashboard(@PathVariable String provider, @PathVariable String instanceId,
                                @PathVariable String uid) {
        try {
            return service.emonDashboard(provider, instanceId, uid);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        } catch (CloudProviderException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, e.getMessage());
        }
    }

    /** 全量指标覆盖审计（按需）：逐个指标真实查询一次，盘点有数据/需维度/厂商无样本。 */
    @GetMapping("instances/{provider}/{instanceId}/metrics/coverage")
    public Map<String, Object> coverage(@PathVariable String provider, @PathVariable String instanceId,
                                        @RequestParam(required = false, defaultValue = "1") int hours) {
        try {
            return service.coverage(provider, instanceId, hours);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        } catch (CloudProviderException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, e.getMessage());
        }
    }

    @GetMapping("instances/{provider}/{instanceId}/metrics")
    public Object metric(@PathVariable String provider, @PathVariable String instanceId,
                         @RequestParam String metric,
                         @RequestParam(required = false) Long fromMs,
                         @RequestParam(required = false) Long toMs,
                         @RequestParam(required = false, defaultValue = "60") int period,
                         @RequestParam(required = false, defaultValue = "avg") String stat,
                         @RequestParam(required = false) String dimensions,
                         @RequestParam(required = false, defaultValue = "false") boolean fresh) {
        Map<String, String> dims = parseDimensions(dimensions);
        try {
            long to = toMs == null ? System.currentTimeMillis() : toMs;
            long from = fromMs == null ? to - 3600_000L : fromMs;
            return service.metric(provider, instanceId, metric, from, to, period, stat, dims, fresh);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        } catch (CloudProviderException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, e.getMessage());
        }
    }

    private interface Callable {
        Map<String, Object> call() throws CloudProviderException;
    }

    private Map<String, Object> invoke(Callable call) {
        try {
            return call.call();
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        } catch (CloudProviderException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, e.getMessage());
        }
    }

    private Map<String, String> parseDimensions(String raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null || raw.trim().isEmpty()) return out;
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> parsed = MAPPER.readValue(raw, Map.class);
            for (Map.Entry<String, Object> e : parsed.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) continue;
                String k = String.valueOf(e.getKey()).trim();
                String v = String.valueOf(e.getValue()).trim();
                if (!k.isEmpty() && !v.isEmpty()) out.put(k, v);
            }
            return out;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "dimensions 必须是 JSON 对象");
        }
    }

    private void requireAdmin(HttpServletRequest request) {
        Object p = request.getAttribute(ConsoleAuthInterceptor.ATTR_PRINCIPAL);
        if (p instanceof ConsolePrincipal
                && !((ConsolePrincipal) p).getRole().atLeast(ConsoleRole.ADMIN)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "云账户配置面仅管理员可见");
        }
    }

    /**
     * 只把当前用户可见的连接交给匹配器：不可见连接不能借云实例行泄露名称/地址。
     * 与连接列表同一口径（快照 + minRole + minRole 过滤）。
     */
    private List<Map<String, Object>> visibleConns(HttpServletRequest request) {
        Object p = request.getAttribute(ConsoleAuthInterceptor.ATTR_PRINCIPAL);
        ConsolePrincipal principal = p instanceof ConsolePrincipal ? (ConsolePrincipal) p : null;
        ConsoleConnVisibility.Snapshot snap = ConsoleConnVisibility.snapshot(principal, connStore);
        List<Map<String, Object>> rows;
        try {
            /* ADMIN/无鉴权快照的 visibleIds=null 且 rows 为空（不受限，无需预取）；
               必须回读目录，否则管理员永远匹配不到任何云实例。 */
            rows = snap.visibleIds == null
                    ? (connStore == null ? null : connStore.list())
                    : (snap.rows == null ? (connStore == null ? null : connStore.list()) : snap.rows);
        } catch (Exception e) {
            rows = null;
        }
        List<Map<String, Object>> out = new ArrayList<>();
        if (rows == null) return out;
        ConsoleRole actual = principal == null ? null : principal.getRole();
        for (Map<String, Object> c : rows) {
            if (c == null) continue;
            if (!snap.seesId(String.valueOf(c.get("id")))) continue;
            if (actual != null) {
                ConsoleRole required = ConsoleRole.parse(c.get("minRole") == null ? null : String.valueOf(c.get("minRole")));
                if (!actual.atLeast(required)) continue;
            }
            out.add(c);
        }
        return out;
    }
}
