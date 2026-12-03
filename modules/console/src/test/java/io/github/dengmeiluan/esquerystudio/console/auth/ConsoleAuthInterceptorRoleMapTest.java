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

package io.github.dengmeiluan.esquerystudio.console.auth;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * requiredRole 映射锚点——自助流水 {@code /auth/ops-audit/mine} 全角色可看（VIEWER），
 * 全量审计 {@code /auth/ops-audit} 保持 rank3（AUDIT_OP/CLUSTER_OP/REBUILD_OP/ADMIN），
 * 防自助通道把全量审计门槛拉低；顺手锚住点名的两档高危映射（删索引/用户管理）。
 */
public class ConsoleAuthInterceptorRoleMapTest {

    @Test
    public void 自助流水_mine_任何已认证身份可看() {
        assertEquals(ConsoleRole.VIEWER,
                ConsoleAuthInterceptor.requiredRole("GET", "/api/auth/ops-audit/mine"));
    }

    @Test
    public void 全量审计_opsAudit_仍需rank3() {
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("GET", "/api/auth/ops-audit"));
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("GET", "/api/auth/ops-audit?username=a"));
    }

    @Test
    public void mine特例不被AUDIT前缀吞_判定顺序锚() {
        /* containsAny(AUDIT_KEYWORDS) 用 contains("/auth/ops-audit")——/mine 同前缀，
           特例必须先于关键词块命中（防回归：把特例挪到块后立刻 rank3） */
        assertEquals(ConsoleRole.VIEWER,
                ConsoleAuthInterceptor.requiredRole("GET", "/api/auth/ops-audit/mine"));
    }

    @Test
    public void 删索引删文档保持rank3_用户管理保持ADMIN() {
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/cluster/delete-index"));
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/cluster/delete-by-id"));
        assertEquals(ConsoleRole.ADMIN,
                ConsoleAuthInterceptor.requiredRole("GET", "/api/auth/users"));
    }

    @Test
    public void GET读端点不因写关键词提档() {
        /* /cluster/ilm/policies 含 /cluster/ilm/policy 子串，但 GET 是观测读，不能提 rank3。 */
        assertEquals(ConsoleRole.VIEWER,
                ConsoleAuthInterceptor.requiredRole("GET", "/api/cluster/ilm/policies"));
        assertEquals(ConsoleRole.VIEWER,
                ConsoleAuthInterceptor.requiredRole("GET", "/api/cluster/ilm/explain"));
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/cluster/ilm/start"));
    }

    @Test
    public void 危险级重划_观测读降档与漏网写升档() {
        /* adhoc 的 GET（任务列表/就绪检查）是观测面：裸词 "/adhoc-rebuild" 退役后 VIEWER 可读 */
        assertEquals(ConsoleRole.VIEWER,
                ConsoleAuthInterceptor.requiredRole("GET", "/api/adhoc-rebuild/jobs"));
        assertEquals(ConsoleRole.VIEWER,
                ConsoleAuthInterceptor.requiredRole("GET", "/api/adhoc-rebuild/prepare"));
        /* adhoc 写动词逐一列出，rank3 不变（abort 已由首行 "/abort" contains 覆盖） */
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/adhoc-rebuild/start"));
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/adhoc-rebuild/abort"));
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/adhoc-rebuild/retry"));
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/adhoc-rebuild/confirm-switch"));
        /* 漏网写升 rank3：删备份 / ILM 策略变更 / SLM 执行（原先落缺省 OPERATOR） */
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("DELETE", "/api/cluster/snapshot/delete"));
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("PUT", "/api/cluster/ilm/policy"));
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("DELETE", "/api/cluster/ilm/policy"));
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/cluster/slm/execute"));
    }

    @Test
    public void adhoc限速_按段边界归rank3_裸词throttle不误伤无关路径() {
        /* 真实端点 /adhoc-rebuild/jobs/{jobId}/throttle 的 jobId 段在路径中间：
           子串 "adhoc-rebuild/throttle" 拼不出该路径，裸词 contains("/throttle") 又过宽，
           按段前缀 + 尾缀双约束收窄后仍必须命中归 rank3 */
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("POST",
                        "/api/adhoc-rebuild/jobs/adhoc-0123456789abcdef/throttle"));
        /* 含 /throttle 子串但不属于 adhoc 限速端点的路径不吃 rank3 提档（缺省写档） */
        assertEquals(ConsoleRole.OPERATOR,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/cluster/throttle-config"));
        assertEquals(ConsoleRole.OPERATOR,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/foo/throttle"));
        /* GET 读形态不因该判定提档（与写关键词清单同一读/写口径） */
        assertEquals(ConsoleRole.VIEWER,
                ConsoleAuthInterceptor.requiredRole("GET",
                        "/api/adhoc-rebuild/jobs/adhoc-0123456789abcdef/throttle"));
    }

    @Test
    public void reindexAdvanced写端点升rank3() {
        /* reindex-advanced（@PostMapping cluster/reindex-advanced）是与 /rebuild 同族的重建写端点，
           原先落缺省 OPERATOR；升 rank3（该端点无 GET 形态，裸词不误伤观测面） */
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/cluster/reindex-advanced"));
    }

    @Test
    public void 文档编辑保持OPERATOR_查询类POST保持VIEWER() {
        assertEquals(ConsoleRole.OPERATOR,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/cluster/update-document"));
        assertEquals(ConsoleRole.VIEWER,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/cluster/query"));
    }

    @Test
    public void 迁移探测面与迁移写同档rank3_防VIEWER_SSRF与环境变量读取() {
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/xmigrate/connect-check"));
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/xmigrate/fetch-config"));
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/xmigrate/resolve-preview"));
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/xmigrate/preflight"));
        /* 结构同步在目标集群建索引并剔除源侧配置，与 start 同属迁移写面。 */
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/xmigrate/sync-structure"));
        /* smart_sync 一步式结构同步（apply=true 落盘建索引）与 plans/apply 按已存计划重跑执行
           形态，同属结构同步写面，与 sync-structure 同档 rank3；GET /plans 列表是观测读保持 VIEWER。 */
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/xmigrate/smart-sync"));
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/xmigrate/plans/apply"));
        assertEquals(ConsoleRole.VIEWER,
                ConsoleAuthInterceptor.requiredRole("GET", "/api/xmigrate/plans"));
        /* 作业记录删除（批量 DELETE /jobs 与单条 DELETE /jobs/{id}）只清控制面记录，
           但属治理面写，与 abort 同档 rank3；GET /jobs 列表是观测读，readMethod 豁免保持 VIEWER。 */
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("DELETE", "/api/xmigrate/jobs"));
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("DELETE", "/api/xmigrate/jobs/xm-0123456789abcdef"));
        assertEquals(ConsoleRole.VIEWER,
                ConsoleAuthInterceptor.requiredRole("GET", "/api/xmigrate/jobs"));
    }

    @Test
    public void SQL控制台与索引settings影响分析_只读POST归VIEWER() {
        /* /cluster/sql 裸路径（纯文本 SQL，零写入）此前只列了 /cluster/sql/ 带尾斜杠，
           VIEWER 用 SQL 控制台直接 403；contains 前缀同时覆盖 sql/query 等子路径 */
        assertEquals(ConsoleRole.VIEWER,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/cluster/sql"));
        assertEquals(ConsoleRole.VIEWER,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/cluster/sql/query"));
        /* InsightController settings-impact 是只读影响分析（热Setting页只读预览），
           原先漏清单落 OPERATOR → VIEWER 403 */
        assertEquals(ConsoleRole.VIEWER,
                ConsoleAuthInterceptor.requiredRole("POST", "/api/insight/settings-impact"));
    }

    @Test
    public void 审计值建议归rank3_不再对VIEWER开放() {
        assertEquals(ConsoleRole.REBUILD_OP,
                ConsoleAuthInterceptor.requiredRole("GET", "/api/auth/audit-facets"));
    }
}
