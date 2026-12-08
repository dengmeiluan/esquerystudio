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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * 控制台审计——宿主贡献合并装饰层（查询时把宿主
 * {@link ConsoleAuditContributor} 的记录并入 {@link ConsoleOpsAuditStore} 的查询结果，
 * 按 timestamp 倒序全局排序后裁剪到 size，来源标记 {@code source=host}；写入路径纯透传
 * （宿主记录不进控制台存储，各归其主，删除/保留策略互不绑架）。
 *
 * <p>契约红线：贡献者 {@code search} 抛任何异常只 WARN 一次并降级为仅控制台记录——
 * 宿主故障绝不反噬控制台自身审计查询。跨源分页为近似语义（各源自取 from/size 后全局
 * 裁剪），审计浏览场景可接受。</p>
 *
 * @author aicoding
 */
public class HostAuditMergeStore implements ConsoleOpsAuditStore {

    private static final Logger LOG = LoggerFactory.getLogger(HostAuditMergeStore.class);

    private final ConsoleOpsAuditStore delegate;
    private final List<ConsoleAuditContributor> contributors;
    private final boolean[] contributorBroken;

    public HostAuditMergeStore(ConsoleOpsAuditStore delegate, ConsoleAuditContributor contributor) {
        this(delegate, contributor == null ? java.util.Collections.emptyList()
                : java.util.Collections.singletonList(contributor));
    }

    /** 多源审计合并构造器：支持同时合并宿主审计与 MCP AI 调用审计，逐源故障隔离。 */
    public HostAuditMergeStore(ConsoleOpsAuditStore delegate, List<ConsoleAuditContributor> contributors) {
        this.delegate = delegate;
        List<ConsoleAuditContributor> clean = new ArrayList<>();
        if (contributors != null) {
            for (ConsoleAuditContributor c : contributors) {
                if (c != null) clean.add(c);
            }
        }
        this.contributors = java.util.Collections.unmodifiableList(clean);
        this.contributorBroken = new boolean[this.contributors.size()];
    }

    @Override
    public void record(ConsoleOpsAuditEvent event) {
        delegate.record(event);
    }

    /* 基线签名：桥入结构化查询（合并逻辑单点在新方法） */
    @Override
    public List<ConsoleOpsAuditEvent> search(String username, String action, int size, int from, Long sinceMs) {
        return search(ConsoleOpsAuditQuery.legacy(username, action, size, from, sinceMs));
    }

    /**
     * 结构化查询合并：控制台侧全维下推底层档；各贡献者按 {@link ConsoleAuditContributor#search(ConsoleOpsAuditQuery)}
     * 合并（既有宿主实现经 default 方法自动走基线 5 参；MCP 贡献者消费完整多维筛选）。
     */
    @Override
    public List<ConsoleOpsAuditEvent> search(ConsoleOpsAuditQuery query) {
        ConsoleOpsAuditQuery q = query != null ? query : ConsoleOpsAuditQuery.legacy(null, null, 100, 0, null);
        List<ConsoleOpsAuditEvent> merged = new ArrayList<>();
        /* 若显式指定 source=mcp，跳过控制台主存储读取（零噪声）；其余情况均查询主存储。 */
        if (q.getSource() == null || !"mcp".equalsIgnoreCase(q.getSource())) {
            List<ConsoleOpsAuditEvent> base = delegate.search(q);
            if (base != null) merged.addAll(base);
        }
        for (int idx = 0; idx < contributors.size(); idx++) {
            if (contributorBroken[idx]) continue;
            ConsoleAuditContributor contributor = contributors.get(idx);
            try {
                List<ConsoleOpsAuditEvent> extra = contributor.search(q);
                if (extra != null) {
                    for (ConsoleOpsAuditEvent e : extra) {
                        if (e == null) continue;
                        merged.add(e.getSource() == null
                                ? ConsoleOpsAuditEvent.builder()
                                .username(e.getUsername()).displayName(e.getDisplayName()).role(e.getRole())
                                .method(e.getMethod()).uri(e.getUri()).action(e.getAction())
                                .httpStatus(e.getHttpStatus()).detail(e.getDetail())
                                .connId(e.getConnId()).connName(e.getConnName()).ip(e.getIp())
                                .costMs(e.getCostMs()).source("host").timestamp(e.getTimestamp())
                                .build()
                                : e);
                    }
                }
            } catch (Exception e) {
                /* 单个贡献者故障：WARN 一次性留痕 + 本源降级，绝不反噬控制台与其他贡献者。 */
                contributorBroken[idx] = true;
                LOG.warn("[esquerystudio-audit] 审计贡献者 {} 查询失败（首次，此后降级不再尝试）：{}",
                        contributor.getClass().getSimpleName(), e.getMessage(), e);
            }
        }
        merged.sort((a, b) -> {
            long ta = a.getTimestamp() == null ? Long.MIN_VALUE : a.getTimestamp();
            long tb = b.getTimestamp() == null ? Long.MIN_VALUE : b.getTimestamp();
            return ta == tb ? 0 : (ta > tb ? -1 : 1);
        });
        int limit = q.getSize() <= 0 ? 100 : q.getSize();
        return merged.size() > limit ? new ArrayList<>(merged.subList(0, limit)) : merged;
    }
}
