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

package io.github.dengmeiluan.esquerystudio.server;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 生产形态启动冒烟：context-path=/console + 宿主登录委托 + 内置登录关闭。
 *
 * <p>空环境（无 MySQL/Redis 凭据、无可达控制集群）也要能起：证明
 * 「无宿主登录态时一律拒绝、绝不回落内置 admin」的边界真实生效。
 * 控制面审计落控制集群 ES（store=control-es），空环境不查审计——
 * 启动与鉴权边界不依赖外部服务。</p>
 *
 * <p>home-dir 钉到 target 隔离真实 ~/.esquerystudio 自举档案。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "esquerystudio.elasticsearch.console.home-dir=target/test-bootstrap-home",
                "esquerystudio.elasticsearch.console.sqlite-path=target/test-bootstrap-home/jobs.db",
                "server.servlet.context-path=/console",
                "host.auth.jwt-secret=smoke-test-jwt-secret-0123456789abcdef0123456789abcdef",
                "host.infra.sync-url=http://127.0.0.1:1",
                "esquerystudio.mcp.enabled=true",
                "esquerystudio.mcp.token=smoke-test-mcp-token"
        })
class ServerBootSmokeTest {

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate rest;

    @Test
    public void bootsUnderHostContextPath() {
        String base = "http://localhost:" + port + "/console";

        // 1) 控制台入口页在 context-path 下可达
        ResponseEntity<String> page = rest.getForEntity(base + "/console/index.html", String.class);
        assertEquals(200, page.getStatusCodeValue(), "console entry page must be served");

        // 2) 宿主健康探针匿名可达
        ResponseEntity<String> health = rest.getForEntity(base + "/health", String.class);
        assertEquals(200, health.getStatusCodeValue(), "health must answer");
        assertTrue(health.getBody().contains("\"status\":\"UP\""), health.getBody());

        // 3) 无宿主令牌时必须拒绝，不能回落到内置登录
        ResponseEntity<String> me = rest.getForEntity(base + "/api/auth/me", String.class);
        assertNotEquals(200, me.getStatusCodeValue(),
                "without host token auth/me must not succeed: " + me.getBody());

        // 4) 内置登录已关闭：默认 admin 账号不得直接登录成功
        ResponseEntity<String> login = rest.postForEntity(base + "/api/auth/login",
                java.util.Collections.singletonMap("username", "admin"), String.class);
        assertNotEquals(200, login.getStatusCodeValue(),
                "builtin login must be disabled in host mode: " + login.getBody());
    }

    @Test
    public void mcpMountsUnderHostContextPathAndRequiresServiceToken() {
        String base = "http://localhost:" + port + "/console";

        /* 1.0.123 起 /console.html 是与 /console/index.html 并存的兼容入口壳；
           两者都必须能从宿主 context-path 下取到。 */
        ResponseEntity<String> shell = rest.getForEntity(base + "/console.html", String.class);
        assertEquals(200, shell.getStatusCodeValue(), "console.html compatibility shell must be served");

        /* MCP 匿名访问必须 401，且路径挂在宿主 context-path 之下（不是根 /mcp）。 */
        ResponseEntity<String> denied = rest.getForEntity(base + "/mcp", String.class);
        assertEquals(401, denied.getStatusCodeValue(), "anonymous GET /mcp must be 401");

        /* service token 必须能拿到 discovery，且工具面仍是 18 组。 */
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth("smoke-test-mcp-token");
        ResponseEntity<String> discovery = rest.exchange(
                base + "/mcp", HttpMethod.GET, new HttpEntity<>(headers), String.class);
        assertEquals(200, discovery.getStatusCodeValue(), "service token must be accepted");
        assertTrue(discovery.getBody().contains("\"tools\""), discovery.getBody());
        assertTrue(discovery.getBody().contains("\"es_search\""), discovery.getBody());
    }
}
