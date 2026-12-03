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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.dengmeiluan.esquerystudio.console.multicluster.ClusterConnContributor;
import io.github.dengmeiluan.esquerystudio.console.multicluster.ContributedEsCluster;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 连接中心 ES 连接贡献者（独立服务形态）。
 *
 * <p>宿主内嵌形态可直接调用宿主自身的连接服务；独立部署不引入宿主 jar，因此改为调用
 * 宿主连接中心的内部同步接口：{@code GET {host.infra.sync-url}{host.infra.sync-path}}，
 * 请求头 {@code X-Infra-Sync-Token}。
 * 返回 {@code {code,data:[{connectionId,displayName,uris,...}]}}。</p>
 *
 * <p><b>异常语义</b>：HTTP 失败只 WARN 并返回空列表——引擎的 broken 永久降级锁留给真异常，
 * 空轮让既有同步域安全置 STALE（保留不删），infra 恢复后下轮自动回填。</p>
 *
 * <p><b>密码红线</b>：password 仅经内存传给同步引擎落 ConnStore，不打日志、不入 skipReason、
 * 不入任何异常 message。</p>
 *
 * @author aicoding
 */
@Component
public class HostEsConnContributor implements ClusterConnContributor {

    private static final Logger log = LoggerFactory.getLogger(HostEsConnContributor.class);

    private static final String SYNC_TOKEN_HEADER = "X-Infra-Sync-Token";
    private static final int TIMEOUT_MS = 10_000;

    private final HostAuthProperties properties;
    private final HostConnectionRules connectionRules;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;

    public HostEsConnContributor(HostAuthProperties properties,
                                     HostConnectionRules connectionRules,
                                     ObjectMapper objectMapper) {
        this.properties = properties;
        this.connectionRules = connectionRules == null
                ? new HostConnectionRules() : connectionRules;
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(TIMEOUT_MS);
        factory.setReadTimeout(TIMEOUT_MS);
        this.restTemplate = new RestTemplate(factory);
    }

    @Override
    public List<ContributedEsCluster> contribute() {
        String base = properties.getInfra().getSyncUrl();
        if (base == null || base.trim().isEmpty()) {
            log.info("[HostConnSync] 未配置 host.infra.sync-url，本轮回空");
            return Collections.emptyList();
        }
        String path = properties.getInfra().getSyncPath();
        if (path == null || path.trim().isEmpty()) {
            path = "/api/internal/sync/es-connections";
        } else if (!path.startsWith("/")) {
            path = "/" + path;
        }
        String url = (base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + path;
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
            String token = properties.getInfra().getSyncToken();
            if (token != null && !token.trim().isEmpty()) {
                headers.set(SYNC_TOKEN_HEADER, token.trim());
            }
            ResponseEntity<String> response = restTemplate.exchange(
                    url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
            return parse(response.getBody());
        } catch (Exception e) {
            /* infra 不可用/未启用不抛——「暂时拿不到，下轮再来」 */
            log.warn("[HostConnSync] infra 连接同步拉取失败,本轮回空(下轮重试): {}", e.getMessage(), e);
            return Collections.emptyList();
        }
    }

    private List<ContributedEsCluster> parse(String body) throws Exception {
        if (body == null || body.trim().isEmpty()) {
            return Collections.emptyList();
        }
        final JsonNode root;
        try {
            root = objectMapper.readTree(body);
        } catch (Exception malformed) {
            /* 代理错误页 / HTML 502 等非 JSON 响应：按「本轮拿不到」处理，不能打断引擎 */
            log.warn("[HostConnSync] infra 同步响应不是 JSON，本轮回空: {}",
                    malformed.getClass().getSimpleName());
            return Collections.emptyList();
        }
        JsonNode code = root.get("code");
        if (code != null && code.canConvertToInt() && code.asInt() != 200) {
            log.warn("[HostConnSync] infra 同步接口返回非 200: code={} message={}",
                    code.asInt(), text(root, "message"));
            return Collections.emptyList();
        }
        JsonNode data = root.get("data");
        if (data == null || !data.isArray()) {
            return Collections.emptyList();
        }
        List<ContributedEsCluster> out = new ArrayList<>();
        for (JsonNode item : data) {
            try {
                ContributedEsCluster converted = convert(item);
                if (converted != null) {
                    out.add(converted);
                }
            } catch (Exception e) {
                String id = text(item, "connectionId");
                String name = text(item, "displayName");
                log.info("[HostConnSync] 跳过 {}({}): 转换失败: {}", name, id, e.getMessage(), e);
                out.add(ContributedEsCluster.builder()
                        .sourceId(id)
                        .name(name)
                        .skipReason("转换失败")
                        .build());
            }
        }
        return out;
    }

    /** 单条转换；不可同步条返回带 skipReason 的条目（引擎跳过并计入报告），绝不抛。 */
    private ContributedEsCluster convert(JsonNode item) {
        String connectionId = text(item, "connectionId");
        String displayName = text(item, "displayName");
        String name = displayName != null ? displayName : connectionId;
        if (blank(connectionId) || blank(displayName)) {
            return skip(connectionId, name, "sourceId/名称缺失");
        }
        String upstreamSkip = text(item, "skipReason");
        if (!blank(upstreamSkip)) {
            return skip(connectionId, name, upstreamSkip);
        }
        List<String> nodes = readUris(item.get("uris"));
        if (nodes.isEmpty()) {
            return skip(connectionId, name, "无可解析节点");
        }
        String env = text(item, "env");
        String url = nodes.get(0);
        if (!url.contains("://")) {
            url = "http://" + url;
        }
        if (connectionRules.isRemoved(displayName, null, env, url)) {
            log.info("[HostConnSync] 黑名单移除 {}({}): 不贡献", displayName, connectionId);
            return skip(connectionId, name, "黑名单移除");
        }
        return ContributedEsCluster.builder()
                .sourceId(connectionId)
                .name(connectionRules.displayName(displayName, null, env, url))
                .url(url)
                .allUris(nodes)
                .rawEnv(env)
                .username(text(item, "username"))
                .password(text(item, "password"))
                .minRole(text(item, "minRole"))
                .authType(text(item, "authType"))
                .build();
    }

    private List<String> readUris(JsonNode uris) {
        List<String> nodes = new ArrayList<>();
        if (uris == null || uris.isNull()) {
            return nodes;
        }
        if (uris.isArray()) {
            for (JsonNode node : uris) {
                addNode(nodes, node.asText());
            }
        } else {
            for (String part : uris.asText("").split(",")) {
                addNode(nodes, part);
            }
        }
        return nodes;
    }

    private void addNode(List<String> nodes, String raw) {
        if (raw == null) {
            return;
        }
        String value = raw.trim();
        if (!value.isEmpty()) {
            nodes.add(value);
        }
    }

    private ContributedEsCluster skip(String connectionId, String name, String reason) {
        log.info("[HostConnSync] 跳过 {}({}): {}", name, connectionId, reason);
        return ContributedEsCluster.builder()
                .sourceId(connectionId)
                .name(name)
                .skipReason(reason)
                .build();
    }

    private static String text(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static boolean blank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
