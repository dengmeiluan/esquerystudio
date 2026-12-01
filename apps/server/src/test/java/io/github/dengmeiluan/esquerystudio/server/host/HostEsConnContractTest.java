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

import io.github.dengmeiluan.esquerystudio.console.multicluster.ClusterConnContributor;
import io.github.dengmeiluan.esquerystudio.console.multicluster.ContributedEsCluster;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 跨服务契约：连接中心服务的 {@code /es-connections} 响应必须能被本服务的
 * {@link ClusterConnContributor} 正确解析。
 *
 * <p>两个服务在不同仓库、不同进程，字段名漂移只会在联调时暴露。这里用 infra 侧
 * {@code EsConnectionSyncItem} 的真实序列化形状（由 Jackson 默认 bean 序列化产生，
 * 键名 = getter 去前缀 + 首字母小写）作为固定样例，锁死 {@code connectionId / displayName /
 * uris / username / password / env / authType / minRole / skipReason} 九个键。</p>
 */
class HostEsConnContractTest {

    private static HostAuthProperties properties(String syncUrl) {
        HostAuthProperties properties = new HostAuthProperties();
        properties.getInfra().setSyncUrl(syncUrl);
        properties.getInfra().setSyncToken("contract-token");
        return properties;
    }

    @Test
    void parsesInfraEsConnectionsPayload() throws Exception {
        String body = "{"
                + "\"code\":200,"
                + "\"data\":["
                + "{\"connectionId\":\"cc-es-prod-1\",\"displayName\":\"es_price_conn\",\"uris\":\"10.0.0.1:9200,10.0.0.2:9200\","
                + "\"username\":\"elastic\",\"password\":\"secret\",\"env\":\"PROD\",\"authType\":\"BASIC\","
                + "\"minRole\":null,\"skipReason\":null},"
                + "{\"connectionId\":\"cc-es-apitoken\",\"displayName\":\"es_api_key\",\"uris\":\"10.0.0.3:9200\","
                + "\"username\":null,\"password\":\"api-key-value\",\"env\":\"UAT\",\"authType\":\"API_KEY\","
                + "\"minRole\":null,\"skipReason\":null},"
                + "{\"connectionId\":\"cc-es-denied\",\"displayName\":\"es_denied\",\"uris\":null,"
                + "\"username\":null,\"password\":null,\"env\":\"QA\",\"authType\":null,"
                + "\"minRole\":null,\"skipReason\":\"凭据交付受限\"}"
                + "]}";
        List<ContributedEsCluster> clusters = parse(body);
        assertEquals(3, clusters.size());

        ContributedEsCluster basic = clusters.get(0);
        assertEquals("cc-es-prod-1", basic.getSourceId());
        /* 改名规则（与宿主控制台连接规则同源）会把 es_price_conn@PROD
           改写为「国内生产价格集群」；sourceId 保持原连接 ID，幂等锚点不受显示名影响。 */
        assertEquals("国内生产价格集群", basic.getName());
        assertEquals("http://10.0.0.1:9200", basic.getUrl());
        assertEquals("elastic", basic.getUsername());
        assertEquals("secret", basic.getPassword());
        assertEquals("PROD", basic.getRawEnv());
        assertEquals("BASIC", basic.getAuthType());
        assertEquals(2, basic.getAllUris().size());
        assertNull(basic.getSkipReason());

        ContributedEsCluster apiKey = clusters.get(1);
        assertEquals("API_KEY", apiKey.getAuthType());
        assertEquals("api-key-value", apiKey.getPassword());
        assertNull(apiKey.getUsername());

        ContributedEsCluster denied = clusters.get(2);
        assertNotNull(denied.getSkipReason());
        assertTrue(denied.getSkipReason().contains("凭据交付受限"));
    }

    @Test
    void existingSchemeIsPreserved() throws Exception {
        String body = "{\"code\":200,\"data\":[{\"connectionId\":\"c1\",\"displayName\":\"n1\","
                + "\"uris\":\"https://es.example.com:9243\",\"username\":\"u\",\"password\":\"p\"}]}";
        List<ContributedEsCluster> clusters = parse(body);
        assertEquals("https://es.example.com:9243", clusters.get(0).getUrl());
    }

    @Test
    void non200EnvelopeYieldsEmptyRound() throws Exception {
        assertEquals(0, parse("{\"code\":503,\"message\":\"连接中心未启用\"}").size());
        assertEquals(0, parse("{\"code\":200,\"data\":null}").size());
        assertEquals(0, parse("not-json").size());
    }

    @Test
    void missingRequiredFieldsBecomeSkipEntries() throws Exception {
        String body = "{\"code\":200,\"data\":["
                + "{\"connectionId\":\"c1\",\"displayName\":null,\"uris\":\"10.0.0.1:9200\"},"
                + "{\"connectionId\":\"c2\",\"displayName\":\"n2\",\"uris\":null}"
                + "]}";
        List<ContributedEsCluster> clusters = parse(body);
        assertEquals(2, clusters.size());
        assertNotNull(clusters.get(0).getSkipReason());
        assertNotNull(clusters.get(1).getSkipReason());
    }

    /** 独立服务不可达时必须是空轮，而不是抛异常把同步引擎打成 broken。 */
    @Test
    void unreachableInfraReturnsEmptyRound() {
        HostEsConnContributor contributor = new HostEsConnContributor(
                properties("http://127.0.0.1:1"), new HostConnectionRules(),
                new com.fasterxml.jackson.databind.ObjectMapper());
        assertTrue(contributor.contribute().isEmpty());
    }

    private List<ContributedEsCluster> parse(String body) throws Exception {
        HostEsConnContributor contributor = new HostEsConnContributor(
                properties("http://127.0.0.1:1"), new HostConnectionRules(),
                new com.fasterxml.jackson.databind.ObjectMapper());
        java.lang.reflect.Method parse = HostEsConnContributor.class
                .getDeclaredMethod("parse", String.class);
        parse.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<ContributedEsCluster> result = (List<ContributedEsCluster>) parse.invoke(contributor, body);
        return result;
    }
}
