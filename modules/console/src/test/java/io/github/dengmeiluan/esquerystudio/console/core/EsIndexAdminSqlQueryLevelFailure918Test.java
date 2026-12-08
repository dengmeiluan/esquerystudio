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
import org.apache.http.HttpHost;
import org.elasticsearch.client.ResponseException;
import org.elasticsearch.client.RestClient;
import org.elasticsearch.client.RestHighLevelClient;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * ES SQL 查询级失败甄别——{@code verification_exception}/{@code parsing_exception} 形态的
 * 400 说明 _sql 端点健在、是查询本身写错（列名不存在/语法错误），必须异常直传错误通道
 * （前端错误面板可回看全文+重试），不得落「available=false + 未启用 _sql 提示」的能力降级。
 *
 * <p>真矿场景：商业版集群（SQL 可用）上用户写错列名 → ES 回 400 verification_exception →
 * 此前 catch 一切异常统一降级 → 前端渲染「_sql 接口不可用（OSS/未授权）」大面板并引导改用
 * DSL——可修复的查询错误被误报成集群能力缺失。</p>
 *
 * <p>打点路径：本机 HttpServer 桩（本仓测试基线：无 mockito，直构造在案先例）——
 * 桩按模式回 400（verification/parsing）、405（双路径真不可用）、400 invalid_index_name
 * （legacyShape 对照，降级保留）。</p>
 *
 * @author aicoding
 */
public class EsIndexAdminSqlQueryLevelFailure918Test {

    private static final String VERIFY_400 = "verify400";
    private static final String PARSE_400 = "parse400";
    private static final String UNAVAIL_405 = "unavail405";
    private static final String LEGACY_400 = "legacy400";
    private static final String PARAM_400 = "param400";
    private static final String ARRAY_500 = "array500";
    private static final String LICENSE_500 = "license500";
    private static final String OK_200 = "ok200";

    private HttpServer server;
    private RestHighLevelClient client;
    private final AtomicReference<String> mode = new AtomicReference<>(VERIFY_400);
    private final AtomicReference<String> lastUri = new AtomicReference<>("");

    @Before
    public void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            lastUri.set(exchange.getRequestURI().toString());
            int status;
            String body;
            switch (mode.get()) {
                case OK_200:
                    status = 200;
                    body = "{\"columns\":[],\"rows\":[]}";
                    break;
                case PARAM_400:
                    status = 400;
                    body = "{\"error\":{\"root_cause\":[{\"type\":\"illegal_argument_exception\","
                            + "\"reason\":\"request [/_sql] contains unrecognized parameter: [timeout]\"}],"
                            + "\"type\":\"illegal_argument_exception\",\"status\":400}}";
                    break;
                case PARSE_400:
                    status = 400;
                    body = "{\"error\":{\"root_cause\":[{\"type\":\"parsing_exception\",\"reason\":\"line 1:1: no viable alternative\"}],\"type\":\"parsing_exception\",\"status\":400}}";
                    break;
                case UNAVAIL_405:
                    status = 405;
                    body = "{\"error\":\"no handler found for uri [/_sql] and method [POST]\"}";
                    break;
                case LEGACY_400:
                    status = 400;
                    body = "{\"error\":{\"root_cause\":[{\"type\":\"invalid_index_name_exception\",\"reason\":\"Invalid index name [_sql]\"}],\"status\":400}}";
                    break;
                case ARRAY_500:
                    status = 500;
                    body = "{\"error\":{\"root_cause\":[{\"type\":\"ql_illegal_argument_exception\","
                            + "\"reason\":\"Arrays (returned by [comUniCodeArray]) are not supported\"}],"
                            + "\"type\":\"ql_illegal_argument_exception\","
                            + "\"reason\":\"Arrays (returned by [comUniCodeArray]) are not supported\"},\"status\":500}";
                    break;
                case LICENSE_500:
                    status = 500;
                    body = "{\"error\":{\"type\":\"security_exception\","
                            + "\"reason\":\"current license is non-compliant for [sql]\"},\"status\":500}";
                    break;
                case VERIFY_400:
                default:
                    status = 400;
                    body = "{\"error\":{\"root_cause\":[{\"type\":\"verification_exception\",\"reason\":\"Found 1 problem\\nline 1:51: Unknown column [ts]\"}],\"type\":\"verification_exception\",\"reason\":\"Found 1 problem\",\"status\":400}}";
                    break;
            }
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, payload.length);
            OutputStream os = exchange.getResponseBody();
            os.write(payload);
            os.close();
        });
        server.start();
        client = new RestHighLevelClient(
                RestClient.builder(new HttpHost("localhost", server.getAddress().getPort())));
    }

    @After
    public void tearDown() {
        try {
            client.close();
        } catch (Exception ignore) {
        }
        server.stop(0);
    }

    /** 宽容模式：列名写错（verification 400）必须异常直传，不得误判「接口不可用」。 */
    @Test
    public void lenientVerificationFailurePropagates() throws Exception {
        mode.set(VERIFY_400);
        EsIndexAdmin admin = new EsIndexAdmin(client.getLowLevelClient());
        try {
            Map<String, Object> out = admin.sqlLenient("{\"query\":\"SELECT * FROM \\\"i\\\" ORDER BY ts DESC LIMIT 100\"}");
            fail("verification 400 是查询级失败，必须异常直传错误通道；当前误判降级: " + out);
        } catch (ResponseException expected) {
            assertTrue("异常必须携带 ES 原文（verification_exception），供前端错误面板回看",
                    String.valueOf(expected.getMessage()).contains("verification_exception"));
        }
    }

    /** 标准查询：同甄别（sqlQuery 与 sqlLenient 同构）。 */
    @Test
    public void queryVerificationFailurePropagates() throws Exception {
        mode.set(VERIFY_400);
        EsIndexAdmin admin = new EsIndexAdmin(client.getLowLevelClient());
        try {
            Map<String, Object> out = admin.sqlQuery("{\"query\":\"SELECT ts FROM \\\"i\\\" LIMIT 10\"}");
            fail("verification 400 是查询级失败，必须异常直传错误通道；当前误判降级: " + out);
        } catch (ResponseException expected) {
            assertTrue(String.valueOf(expected.getMessage()).contains("verification_exception"));
        }
    }

    /** 语法错误（parsing 400）同为查询级失败，直传错误通道。 */
    @Test
    public void lenientParsingFailurePropagates() throws Exception {
        mode.set(PARSE_400);
        EsIndexAdmin admin = new EsIndexAdmin(client.getLowLevelClient());
        try {
            Map<String, Object> out = admin.sqlLenient("{\"query\":\"SELECT FROM WHERE\"}");
            fail("parsing 400 是查询级失败，必须异常直传错误通道；当前误判降级: " + out);
        } catch (ResponseException expected) {
            assertTrue(String.valueOf(expected.getMessage()).contains("parsing_exception"));
        }
    }

    /** 真不可用降级保留：/_sql 与 /_xpack/sql 双路径都 405 → available=false（OSS/未授权形态）。 */
    @Test
    public void genuineUnavailableStillDegrades() throws Exception {
        mode.set(UNAVAIL_405);
        EsIndexAdmin admin = new EsIndexAdmin(client.getLowLevelClient());
        Map<String, Object> out = admin.sqlLenient("{\"query\":\"SELECT 1\"}");
        assertFalse("双路径 405 = 端点真不在，能力降级语义必须保留",
                Boolean.TRUE.equals(out.get("available")));
        assertTrue(out.get("reason") != null);
    }

    /** legacyShape 对照：400 invalid_index_name → xpack 前缀重试 → 仍 legacy 形态 → 降级保留（既有契约）。 */
    @Test
    public void legacyShapeStillDegrades() throws Exception {
        mode.set(LEGACY_400);
        EsIndexAdmin admin = new EsIndexAdmin(client.getLowLevelClient());
        Map<String, Object> out = admin.sqlLenient("{\"query\":\"SELECT 1\"}");
        assertFalse("legacyShape（invalid_index_name）是 6.x 探测形态，降级语义保留",
                Boolean.TRUE.equals(out.get("available")));
    }

    /**
     * ES SQL 只接受 format / fetch_size 等 query 参数：timeout 不是合法 query 参数
     * （7.10 实测 400 unrecognized parameter）。MCP 的 180s 兜底不得拼进 URL。
     */
    @Test
    public void sqlTimeoutNeverAppendedToQueryString() throws Exception {
        mode.set(OK_200);
        EsIndexAdmin admin = new EsIndexAdmin(client.getLowLevelClient());
        admin.sqlQuery("{\"query\":\"SELECT 1\"}", "180s", null);
        assertTrue("SQL 请求 URI 不能缺 format=json：" + lastUri.get(), lastUri.get().contains("format=json"));
        assertFalse("timeout 不是 _sql 的合法 query 参数，必须从 URI 移除：" + lastUri.get(),
                lastUri.get().toLowerCase().contains("timeout"));
    }

    /** 400 unrecognized parameter 是请求级失败（端点健在），不得冒充「接口未启用」降级。 */
    @Test
    public void unrecognizedParameter400Propagates() throws Exception {
        mode.set(PARAM_400);
        EsIndexAdmin admin = new EsIndexAdmin(client.getLowLevelClient());
        try {
            Map<String, Object> out = admin.sqlQuery("{\"query\":\"SELECT 1\"}");
            fail("400 unrecognized parameter 是请求级失败，必须异常直传；当前误判降级: " + out);
        } catch (ResponseException expected) {
            assertTrue(String.valueOf(expected.getMessage()).contains("unrecognized parameter"));
        }
    }

    /**
     * ES 7.10 生产实测回归：严格模式查询含数组字段的索引时 ES 回 HTTP 500
     * {@code ql_illegal_argument_exception: Arrays (returned by [comUniCodeArray]) are not supported}。
     * 这明确证明 _sql 端点健在，sqlQuery / sqlLenient / sqlTranslate 均须异常直传供前端展示一键宽容重试，
     * 不得误报「_sql 接口不可用」。
     */
    @Test
    public void es710ArrayField500PropagatesInsteadOfUnavailable() throws Exception {
        mode.set(ARRAY_500);
        EsIndexAdmin admin = new EsIndexAdmin(client.getLowLevelClient());
        String body = "{\"query\":\"SELECT * FROM \\\"onshore_bond_sentiment_monitoring_news\\\" LIMIT 100\"}";
        try {
            Map<String, Object> out = admin.sqlQuery(body);
            fail("ES 7.10 HTTP 500 ql_illegal_argument_exception 是查询级失败，必须异常直传；当前误判降级: " + out);
        } catch (ResponseException expected) {
            String msg = String.valueOf(expected.getMessage());
            assertTrue("异常须保留 ql_illegal_argument_exception 原文", msg.contains("ql_illegal_argument_exception"));
            assertTrue("异常须保留触发数组字段名", msg.contains("comUniCodeArray"));
        }
        try {
            Map<String, Object> out = admin.sqlLenient(body);
            fail("sqlLenient 遇到 HTTP 500 ql_illegal_argument_exception 也必须异常直传；当前误判降级: " + out);
        } catch (ResponseException expected) {
            assertTrue(String.valueOf(expected.getMessage()).contains("ql_illegal_argument_exception"));
        }
        try {
            Map<String, Object> out = admin.sqlTranslate(body);
            fail("sqlTranslate 遇到查询级失败必须异常直传；当前误判降级: " + out);
        } catch (ResponseException expected) {
            assertTrue(String.valueOf(expected.getMessage()).contains("ql_illegal_argument_exception"));
        }
    }

    /** 对照：HTTP 500 且原因指向 license/未授权时，仍保留能力降级语义（available=false）。 */
    @Test
    public void license500StillDegrades() throws Exception {
        mode.set(LICENSE_500);
        EsIndexAdmin admin = new EsIndexAdmin(client.getLowLevelClient());
        Map<String, Object> out = admin.sqlQuery("{\"query\":\"SELECT 1\"}");
        assertFalse("license 500 属于端点能力不可用，应保留降级语义", Boolean.TRUE.equals(out.get("available")));
    }
}
