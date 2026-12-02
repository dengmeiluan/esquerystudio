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

package io.github.dengmeiluan.esquerystudio.console.boot3;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import io.github.dengmeiluan.esquerystudio.boot3fixtures.MappedOrder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * boot-support 的 {@code @Document} 映射自动登记必须真正落到 ES：
 * 启动时发现实体 -> 索引不存在 -> 用注解推导的 mapping 建索引。
 *
 * <p>这是 README「C. @Document 实体与托管重建」在宿主形态的回归守卫，
 * 防止能力再次退化成「只在完整控制台可用」。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"esquerystudio.boot.dev-bootstrap-auth=true",
                "esquerystudio.boot.mapping.base-packages=io.github.dengmeiluan.esquerystudio.boot3fixtures"})
class Boot3MappingAutoRegisterTest {

    private static HttpServer stub;
    private static int port;
    private static final List<String> calls = Collections.synchronizedList(new ArrayList<>());
    private static volatile String createBody = "";

    @DynamicPropertySource
    static void esProperties(DynamicPropertyRegistry registry) throws IOException {
        if (stub == null) {
            stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            stub.createContext("/", Boot3MappingAutoRegisterTest::handle);
            stub.start();
            port = stub.getAddress().getPort();
        }
        registry.add("esquerystudio.elasticsearch.url", () -> "http://127.0.0.1:" + port);
    }

    private static void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        calls.add(method + " " + path);
        if ("HEAD".equals(method) && path.equals("/mapped_orders")) {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }
        if ("PUT".equals(method) && path.equals("/mapped_orders")) {
            createBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        }
        String json = path.endsWith("/_mapping")
                ? "{\"mapped_orders\":{\"mappings\":{\"properties\":{}}}}"
                : "{\"cluster_name\":\"mapping-stub\",\"version\":{\"number\":\"8.18.1\"}}";
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    @AfterAll
    static void stopStub() {
        if (stub != null) stub.stop(0);
    }

    @Test
    void createsIndexFromDocumentAnnotations() {
        assertTrue(calls.contains("PUT /mapped_orders"), "auto-register must create the missing index: " + calls);
        assertTrue(createBody.contains("\"properties\""), createBody);
        assertTrue(createBody.contains("\"code\""), createBody);
        assertTrue(createBody.contains("\"title\""), createBody);
        assertTrue(createBody.contains("\"analyzer\":\"standard\""), createBody);
        assertEquals(1, calls.stream().filter("PUT /mapped_orders"::equals).count());
    }
}
