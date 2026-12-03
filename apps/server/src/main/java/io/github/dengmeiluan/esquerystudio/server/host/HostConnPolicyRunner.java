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

package io.github.dengmeiluan.esquerystudio.server.host;

import io.github.dengmeiluan.esquerystudio.console.multicluster.ClusterConnSyncEngine;
import io.github.dengmeiluan.esquerystudio.console.multicluster.ConnStore;
import io.github.dengmeiluan.esquerystudio.console.xmigrate.RemoteClusterConn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 连接层黑名单/改名启动清理（由宿主控制台实现演进而来）。
 *
 * <p>与 {@link HostLinkMenuProvisioner} 的菜单清理分工：本类让 ESQueryStudio 控制台的
 * 连接列表也遵守同一份写死规则——黑名单的同步档案 {@code cc-} 走
 * {@link ConnStore#markDismissed}（列表隐身 + 同步引擎不再回灌，档案与凭据保留）；
 * 手工档案走 {@link ConnStore#delete}（物理删除，与用户明确“移除”语义一致）。
 * 保留连接若命中改名规则，则通过 save 刷新显示名，密码传 null 沿用旧档案，不重输、不丢凭据。</p>
 *
 * @author aicoding
 */
@Component
@Order(50)
public class HostConnPolicyRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(HostConnPolicyRunner.class);

    private final ConnStore connStore;
    private final HostConnectionRules connectionRules;

    public HostConnPolicyRunner(ConnStore connStore, HostConnectionRules connectionRules) {
        this.connStore = connStore;
        this.connectionRules = connectionRules == null
                ? new HostConnectionRules() : connectionRules;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<Map<String, Object>> existing;
        try {
            existing = connStore.list();
        } catch (Exception e) {
            log.warn("[HostLinkMenu] 控制台尚未绑定控制集群,跳过连接黑名单清理: {}", e.getMessage(), e);
            return;
        }
        int dismissed = 0;
        int deleted = 0;
        int renamed = 0;
        for (Map<String, Object> c : new ArrayList<>(existing)) {
            try {
                int result = apply(c);
                if (result == 1) {
                    dismissed++;
                } else if (result == 2) {
                    deleted++;
                } else if (result == 3) {
                    renamed++;
                }
            } catch (Exception e) {
                log.error("[HostLinkMenu] 连接黑名单清理失败 conn={}: {}", c.get("id"), e.getMessage(), e);
            }
        }
        log.info("[HostLinkMenu] 连接黑名单启动清理完成: dismissed={} deleted={} renamed={}",
                dismissed, deleted, renamed);
    }

    /** @return 0=未变 1=软删 2=物理删除 3=改名 */
    private int apply(Map<String, Object> c) {
        String id = c.get("id") == null ? null : String.valueOf(c.get("id")).trim();
        String name = c.get("name") == null ? null : String.valueOf(c.get("name")).trim();
        String env = c.get("env") == null ? null : String.valueOf(c.get("env")).trim();
        if (id == null || id.isEmpty() || name == null || name.isEmpty()) {
            return 0;
        }
        RemoteClusterConn conn = safeGet(id);
        String endpoint = conn == null ? null
                : conn.getScheme() + "://" + conn.getHost() + ":" + conn.getPort();
        if (connectionRules.isRemoved(name, null, env, endpoint)) {
            if (id.startsWith(ClusterConnSyncEngine.SYNC_ID_PREFIX)) {
                connStore.markDismissed(id);
                log.info("[HostLinkMenu] 黑名单连接软删(保留档案) conn={} name={} env={}", id, name, env);
                return 1;
            }
            connStore.delete(id);
            log.info("[HostLinkMenu] 黑名单连接物理删除 conn={} name={} env={}", id, name, env);
            return 2;
        }
        String alias = connectionRules.displayName(name, null, env, endpoint);
        if (alias == null || alias.equals(name)) {
            return 0;
        }
        if (conn == null) {
            log.warn("[HostLinkMenu] 连接改名跳过(档案不可读) conn={} name={}", id, name);
            return 0;
        }
        connStore.save(id, alias, endpoint, conn.getUsername(), null, conn.getMinRole(),
                conn.getConnectTimeoutMs(), conn.getSocketTimeoutMs(), conn.getEnv(), conn.getAuthType());
        log.info("[HostLinkMenu] 连接显示名更新 conn={} {} -> {}", id, name, alias);
        return 3;
    }

    private RemoteClusterConn safeGet(String id) {
        try {
            return connStore.get(id);
        } catch (Exception e) {
            return null;
        }
    }
}
