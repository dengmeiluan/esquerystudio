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
                "host.infra.sync-url=http://127.0.0.1:1"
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
        ResponseEntity<String> page = rest.getForEntity(base + "/esquerystudio.html", String.class);
        assertEquals(200, page.getStatusCodeValue(), "console entry page must be served");

        // 2) 宿主健康探针匿名可达
        ResponseEntity<String> health = rest.getForEntity(base + "/host-health", String.class);
        assertEquals(200, health.getStatusCodeValue(), "host-health must answer");
        assertTrue(health.getBody().contains("\"status\":\"UP\""), health.getBody());

        // 3) 无宿主令牌时必须拒绝，不能回落到内置登录
        ResponseEntity<String> me = rest.getForEntity(base + "/internal/es/index/auth/me", String.class);
        assertNotEquals(200, me.getStatusCodeValue(),
                "without host token auth/me must not succeed: " + me.getBody());

        // 4) 内置登录已关闭：默认 admin 账号不得直接登录成功
        ResponseEntity<String> login = rest.postForEntity(base + "/internal/es/index/auth/login",
                java.util.Collections.singletonMap("username", "admin"), String.class);
        assertNotEquals(200, login.getStatusCodeValue(),
                "builtin login must be disabled in host mode: " + login.getBody());
    }
}
