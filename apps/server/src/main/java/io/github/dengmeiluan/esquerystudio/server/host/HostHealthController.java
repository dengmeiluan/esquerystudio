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

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 宿主健康检查：{@code GET /host-health}（随应用 context-path 部署，例如 {@code /<context>/host-health}）。
 *
 * <p>刻意放在站点根路径而不是 {@code /internal/es/**}：后者由控制台鉴权拦截器保护，
 * nginx/负载均衡的健康探针不应依赖宿主登录态。本端点只报告 Redis/MySQL
 * 可达性，不返回任何地址、账号或令牌。</p>
 *
 * @author aicoding
 */
@RestController
public class HostHealthController {

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectProvider<JdbcTemplate> jdbcTemplateProvider;

    public HostHealthController(ObjectProvider<StringRedisTemplate> redisTemplateProvider,
                                ObjectProvider<JdbcTemplate> jdbcTemplateProvider) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.jdbcTemplateProvider = jdbcTemplateProvider;
    }

    @GetMapping("/host-health")
    public Map<String, Object> health() {
        boolean redisUp = pingRedis();
        boolean dbUp = pingDb();
        Map<String, Object> data = new LinkedHashMap<>();
        /* 进程存活即 UP；Redis/MySQL 可达性单独列，便于探针分级处置。 */
        data.put("status", "UP");
        data.put("redis", redisUp ? "UP" : "DOWN");
        data.put("db", dbUp ? "UP" : "DOWN");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", 200);
        body.put("data", data);
        return body;
    }

    private boolean pingRedis() {
        StringRedisTemplate template = redisTemplateProvider.getIfAvailable();
        if (template == null) {
            return false;
        }
        try {
            String pong = template.execute((RedisCallback<String>) connection -> connection.ping());
            return "PONG".equalsIgnoreCase(pong);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean pingDb() {
        JdbcTemplate jdbcTemplate = jdbcTemplateProvider.getIfAvailable();
        if (jdbcTemplate == null) {
            return false;
        }
        try {
            Integer one = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            return one != null && one == 1;
        } catch (Exception e) {
            return false;
        }
    }
}
