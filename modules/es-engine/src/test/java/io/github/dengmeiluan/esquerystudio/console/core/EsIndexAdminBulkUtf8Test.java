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

package io.github.dengmeiluan.esquerystudio.console.core;

import com.sun.net.httpserver.HttpServer;
import io.github.dengmeiluan.esquerystudio.rest.EsClientContext;
import org.apache.http.HttpHost;
import org.elasticsearch.client.RestClient;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 回归测试：{@link EsIndexAdmin#bulk} 发送 {@code _bulk} 请求时必须同时满足：
 * 1) {@code Content-Type} 为 {@code application/x-ndjson} 且不附带 {@code charset}（兼容 ES 6.x 406 校验）；
 * 2) 底层请求体按 UTF-8 编码，完整保留中文、日韩文与 Emoji，避免退回 ISO-8859-1 损毁为 {@code ?}。
 */
public class EsIndexAdminBulkUtf8Test {

    private static final class CapturedBulkRequest {
        final String method;
        final String path;
        final String contentType;
        final byte[] rawBody;

        CapturedBulkRequest(String method, String path, String contentType, byte[] rawBody) {
            this.method = method;
            this.path = path;
            this.contentType = contentType;
            this.rawBody = rawBody;
        }
    }

    private static final List<CapturedBulkRequest> BULK_REQUESTS =
            Collections.synchronizedList(new ArrayList<CapturedBulkRequest>());
    private static final AtomicBoolean REJECT_FIRST_TYPELESS_BULK = new AtomicBoolean(false);
    private static HttpServer stub;
    private static RestClient client;

    @BeforeClass
    public static void startStub() throws IOException {
        stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        stub.createContext("/", exchange -> {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
            byte[] rawBody = readAllBytes(exchange.getRequestBody());

            int status = 200;
            String responseJson;
            if (path.endsWith("/_mapping")) {
                responseJson = "{\"products\":{\"mappings\":{\"product\":{\"properties\":{}}}}}";
            } else if (path.endsWith("/_bulk")) {
                BULK_REQUESTS.add(new CapturedBulkRequest(method, path, contentType, rawBody));
                if (contentType != null && contentType.toLowerCase(Locale.ROOT).contains("charset")) {
                    // 模拟 ES 6.x 对 "application/x-ndjson; charset=UTF-8" 返回 406
                    status = 406;
                    responseJson = "{\"error\":\"Content-Type header [application/x-ndjson; charset=UTF-8] is not supported\",\"status\":406}";
                } else if (REJECT_FIRST_TYPELESS_BULK.compareAndSet(true, false)) {
                    status = 400;
                    responseJson = "{\"error\":{\"type\":\"action_request_validation_exception\",\"reason\":\"Validation Failed: 1: type is missing;\"},\"status\":400}";
                } else if (new String(rawBody, StandardCharsets.UTF_8).contains("\"update\"")) {
                    responseJson = "{\"took\":3,\"errors\":false,\"items\":["
                            + "{\"index\":{\"_index\":\"products\",\"_id\":\"1\",\"status\":201}},"
                            + "{\"update\":{\"_index\":\"products\",\"_id\":\"2\",\"status\":200}}"
                            + "]}";
                } else {
                    responseJson = "{\"took\":2,\"errors\":false,\"items\":["
                            + "{\"index\":{\"_index\":\"products\",\"_id\":\"1\",\"status\":201}}"
                            + "]}";
                }
            } else {
                responseJson = "{\"acknowledged\":true}";
            }

            byte[] outBytes = responseJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, outBytes.length);
            exchange.getResponseBody().write(outBytes);
            exchange.close();
        });
        stub.start();
        client = RestClient.builder(new HttpHost("127.0.0.1", stub.getAddress().getPort(), "http")).build();
    }

    @AfterClass
    public static void stopStub() throws IOException {
        if (client != null) {
            client.close();
        }
        if (stub != null) {
            stub.stop(0);
        }
    }

    @Before
    public void resetState() {
        BULK_REQUESTS.clear();
        REJECT_FIRST_TYPELESS_BULK.set(false);
    }

    private static EsClientContext context(final String version) {
        return new EsClientContext() {
            @Override
            public RestClient currentClient() {
                return client;
            }

            @Override
            public String currentEsVersion() {
                return version;
            }
        };
    }

    @Test
    public void bulkPreservesNonLatin1Utf8BytesWithoutCharsetHeader() throws IOException {
        String ndjson = "{\"index\":{\"_id\":\"1\"}}\n"
                + "{\"title\":\"中文商品 🚀\",\"desc\":\"日本語テスト 한국어 테스트\"}\n"
                + "{\"update\":{\"_id\":\"2\"}}\n"
                + "{\"doc\":{\"note\":\"促销活动 🎉 满减\"}}";

        EsIndexAdmin admin = EsIndexAdmin.overContext(context("8.15.0"));
        Map<String, Object> summary = admin.bulk("products", ndjson, Collections.<String, String>emptyMap());

        assertEquals(1, BULK_REQUESTS.size());
        CapturedBulkRequest captured = BULK_REQUESTS.get(0);
        assertEquals("POST", captured.method);
        assertEquals("/products/_bulk", captured.path);
        assertContentTypeWithoutCharset(captured.contentType);

        String expectedPayload = ndjson + "\n";
        String decoded = new String(captured.rawBody, StandardCharsets.UTF_8);
        assertFalse("UTF-8 编码后不应出现 ISO-8859-1 回退产生的 ? 损毁: " + decoded, decoded.contains("?"));
        assertTrue("应完整保留中文与 Emoji: " + decoded, decoded.contains("中文商品 🚀"));
        assertTrue("应完整保留日韩文: " + decoded, decoded.contains("日本語テスト 한국어 테스트"));
        assertTrue("应完整保留 update 文档中的中文与 Emoji: " + decoded, decoded.contains("促销活动 🎉 满减"));
        assertArrayEquals(expectedPayload.getBytes(StandardCharsets.UTF_8), captured.rawBody);

        assertEquals(2, ((Number) summary.get("okCount")).intValue());
        assertEquals(0, ((Number) summary.get("errCount")).intValue());
        assertEquals(2, ((Number) summary.get("total")).intValue());
    }

    @Test
    public void bulkLegacy6xPreservesUtf8BytesAndOmitsCharsetHeader() throws IOException {
        String ndjson = "{\"index\":{\"_id\":\"1\"}}\n"
                + "{\"title\":\"中文商品 🚀\"}\n";

        EsIndexAdmin admin = EsIndexAdmin.overContext(context("6.7.2"));
        Map<String, Object> summary = admin.bulk("products", ndjson, null);

        assertEquals(1, BULK_REQUESTS.size());
        CapturedBulkRequest captured = BULK_REQUESTS.get(0);
        assertContentTypeWithoutCharset(captured.contentType);

        String decoded = new String(captured.rawBody, StandardCharsets.UTF_8);
        assertTrue("ES 6.x 应自动注入反查到的 _type: " + decoded, decoded.contains("\"_type\":\"product\""));
        assertFalse("UTF-8 编码后不应出现 ? 损毁: " + decoded, decoded.contains("?"));
        assertTrue("应完整保留中文与 Emoji: " + decoded, decoded.contains("{\"title\":\"中文商品 🚀\"}"));
        assertEquals(1, ((Number) summary.get("okCount")).intValue());
        assertEquals(0, ((Number) summary.get("errCount")).intValue());
        assertEquals(1, ((Number) summary.get("total")).intValue());
    }

    @Test
    public void bulkUnknownVersion400RetryPreservesUtf8BytesAndOmitsCharsetHeader() throws IOException {
        REJECT_FIRST_TYPELESS_BULK.set(true);
        String ndjson = "{\"index\":{\"_id\":\"1\"}}\n"
                + "{\"title\":\"中文商品 🚀\"}\n";

        EsIndexAdmin admin = EsIndexAdmin.overContext(context(null));
        Map<String, Object> summary = admin.bulk("products", ndjson, null);

        assertEquals(2, BULK_REQUESTS.size());
        for (CapturedBulkRequest captured : BULK_REQUESTS) {
            assertContentTypeWithoutCharset(captured.contentType);
            String decoded = new String(captured.rawBody, StandardCharsets.UTF_8);
            assertFalse("UTF-8 编码后不应出现 ? 损毁: " + decoded, decoded.contains("?"));
            assertTrue("应完整保留中文与 Emoji: " + decoded, decoded.contains("{\"title\":\"中文商品 🚀\"}"));
        }
        String retryDecoded = new String(BULK_REQUESTS.get(1).rawBody, StandardCharsets.UTF_8);
        assertTrue("400 重试请求应注入 _type: " + retryDecoded, retryDecoded.contains("\"_type\":\"product\""));
        assertEquals(1, ((Number) summary.get("okCount")).intValue());
        assertEquals(0, ((Number) summary.get("errCount")).intValue());
        assertEquals(1, ((Number) summary.get("total")).intValue());
    }

    private static void assertContentTypeWithoutCharset(String contentType) {
        assertNotNull("Content-Type 请求头不应为空", contentType);
        assertEquals("application/x-ndjson", contentType);
        assertFalse("ES 6.x 拒收带 charset 参数的 application/x-ndjson: " + contentType,
                contentType.toLowerCase(Locale.ROOT).contains("charset"));
    }

    private static byte[] readAllBytes(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int read;
        while ((read = in.read(buffer)) >= 0) {
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }
}
