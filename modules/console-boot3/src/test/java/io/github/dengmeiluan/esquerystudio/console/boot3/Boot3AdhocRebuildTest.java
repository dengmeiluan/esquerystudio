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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 宿主形态托管重建基线：prepare（别名）→ start（建新索引 + 异步 reindex）→
 * AWAIT_CONFIRM → confirm-switch（原子别名切换）→ COMPLETED。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"esquerystudio.boot.dev-bootstrap-auth=true", "esquerystudio.boot.allow-writes=true"})
class Boot3AdhocRebuildTest {

    private static HttpServer stub;
    private static int port;
    private static final List<String> calls = Collections.synchronizedList(new ArrayList<>());

    @DynamicPropertySource
    static void esProperties(DynamicPropertyRegistry registry) throws IOException {
        if (stub == null) {
            stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            stub.createContext("/", Boot3AdhocRebuildTest::handle);
            stub.start();
            port = stub.getAddress().getPort();
        }
        registry.add("esquerystudio.elasticsearch.url", () -> "http://127.0.0.1:" + port);
    }

    private static void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        calls.add(method + " " + path);
        String json;
        if ("HEAD".equals(method)) {
            exchange.sendResponseHeaders(
                    path.equals("/_alias/orders") || path.equals("/orders") ? 200 : 404, -1);
            exchange.close();
            return;
        }
        if (path.equals("/_alias/orders")) {
            json = "{\"orders\":{\"aliases\":{\"orders\":{\"is_write_index\":true}}}}";
        } else if (path.endsWith("/_mapping")) {
            json = "{\"orders\":{\"mappings\":{\"properties\":{\"title\":{\"type\":\"text\"}}}}}";
        } else if (path.endsWith("/_settings")) {
            json = "{\"orders\":{\"settings\":{\"index\":{\"number_of_shards\":\"1\"}}}}";
        } else if (path.endsWith("/_count")) {
            json = "{\"count\":1}";
        } else if (path.startsWith("/_reindex")) {
            json = "{\"task\":\"node:1\"}";
        } else if (path.startsWith("/_tasks/")) {
            json = "{\"completed\":true,\"task\":{\"status\":{\"total\":1,\"created\":1,\"updated\":0,\"deleted\":0}}}";
        } else if (path.startsWith("/_aliases")) {
            json = "{\"acknowledged\":true}";
        } else {
            json = "{\"acknowledged\":true}";
        }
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

    @Autowired
    private TestRestTemplate rest;

    @Test
    @SuppressWarnings("unchecked")
    void preparesStartsAndConfirmsAliasRebuild() throws Exception {
        ResponseEntity<Map> prep = rest.getForEntity("/api/adhoc-rebuild/prepare?index=orders", Map.class);
        assertEquals(HttpStatus.OK, prep.getStatusCode(), String.valueOf(prep.getBody()));
        assertEquals(Boolean.TRUE, prep.getBody().get("isAlias"));
        assertEquals("orders", prep.getBody().get("sourcePhysical"));

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        Map<String, Object> start = Map.of(
                "index", "orders",
                "strategy", "WRITE_BLOCK",
                "pauseBeforeSwitch", true);
        ResponseEntity<Map> started = rest.postForEntity("/api/adhoc-rebuild/start",
                new HttpEntity<>(start, headers), Map.class);
        assertEquals(HttpStatus.OK, started.getStatusCode(), String.valueOf(started.getBody()));
        String jobId = String.valueOf(started.getBody().get("jobId"));
        assertTrue(String.valueOf(started.getBody().get("newIndex")).startsWith("orders_rebuild_"));

        Map<String, Object> job = null;
        for (int i = 0; i < 100; i++) {
            job = rest.getForObject("/api/adhoc-rebuild/status?jobId=" + jobId, Map.class);
            if ("AWAIT_CONFIRM".equals(job.get("status")) || "COMPLETED".equals(job.get("status"))) break;
            Thread.sleep(100L);
        }
        assertEquals("AWAIT_CONFIRM", job == null ? null : job.get("status"), String.valueOf(job));

        ResponseEntity<Map> confirmed = rest.postForEntity(
                "/api/adhoc-rebuild/confirm-switch?jobId=" + jobId,
                new HttpEntity<>(headers), Map.class);
        assertEquals(HttpStatus.OK, confirmed.getStatusCode(), String.valueOf(confirmed.getBody()));
        assertEquals("COMPLETED", confirmed.getBody().get("status"));

        assertTrue(calls.stream().anyMatch(c -> c.startsWith("PUT /orders_rebuild_")), "new index created: " + calls);
        assertTrue(calls.contains("POST /_reindex"), "reindex submitted: " + calls);
        assertTrue(calls.stream().anyMatch(c -> c.startsWith("POST /_aliases")), "alias swapped: " + calls);
    }
}
