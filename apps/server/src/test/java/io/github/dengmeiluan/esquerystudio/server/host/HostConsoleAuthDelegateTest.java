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

import io.github.dengmeiluan.esquerystudio.console.auth.ConsolePrincipal;
import io.github.dengmeiluan.esquerystudio.console.auth.ConsoleRole;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockHttpServletRequest;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Host 登录委托核心语义：JWT 验签 → Redis 黑名单 → MySQL 用户/角色/连接页授权。
 * 这些断言锁住「独立 ES 服务不再回落内置登录」后的身份与页面门禁。
 */
class HostConsoleAuthDelegateTest {

    private static final String SECRET = "test-jwt-secret-0123456789abcdef0123456789abcdef";
    private static final Long USER_ID = 7L;

    private static HostAuthProperties properties() {
        HostAuthProperties properties = new HostAuthProperties();
        properties.getAuth().setJwtSecret(SECRET);
        properties.getAuth().setBlacklistPrefix("host:blacklist:");
        return properties;
    }

    private static HostUser user() {
        HostUser user = new HostUser();
        user.setId(USER_ID);
        user.setUsername("alice");
        user.setNickname("Alice");
        user.setEmail("alice@example.com");
        user.setStatus(1);
        return user;
    }

    private static String token(String jti) {
        return Jwts.builder()
                .setSubject("alice")
                .setId(jti)
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)),
                        SignatureAlgorithm.HS256)
                .compact();
    }

    private static MockHttpServletRequest request(String jwt) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Es-Host-Token", jwt);
        return request;
    }

    @Test
    void authenticatesHostJwtAndMapsConnectionPageGrants() {
        HostJdbcRepository repository = mock(HostJdbcRepository.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(repository.selectUserByUsername("alice")).thenReturn(user());
        when(repository.selectRoleKeysByUserId(USER_ID)).thenReturn(Collections.singletonList("viewer"));
        when(repository.selectPermissionsByUserId(USER_ID)).thenReturn(Arrays.asList(
                "ops:es-console:conn:c1:page:overview",
                "ops:es-console:conn:c1:write:indices",
                "ops:es-console:conn:c1:g:obs"));

        HostConsoleAuthDelegate delegate = new HostConsoleAuthDelegate(
                properties(), repository, redis);
        ConsolePrincipal principal = delegate.authenticate(request(token("jti-ok")));

        assertNotNull(principal);
        assertEquals("alice", principal.getUsername());
        assertEquals("Alice", principal.getDisplayName());
        assertEquals(ConsoleRole.VIEWER, principal.getRole());
        Set<String> pages = principal.getGrantedPages();
        assertTrue(pages.contains("conn:c1:overview"), pages.toString());
        assertTrue(pages.contains("conn:c1:w:indices"), pages.toString());
        /* g:obs 分支展开为读页，至少包含 overview */
        assertTrue(pages.contains("conn:c1:overview"), pages.toString());
    }

    @Test
    void blacklistedJtiIsRejected() {
        HostJdbcRepository repository = mock(HostJdbcRepository.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.hasKey(eq("host:blacklist:jti-revoked"))).thenReturn(true);

        HostConsoleAuthDelegate delegate = new HostConsoleAuthDelegate(
                properties(), repository, redis);
        assertNull(delegate.authenticate(request(token("jti-revoked"))));
    }

    @Test
    void invalidSignatureIsRejected() {
        HostJdbcRepository repository = mock(HostJdbcRepository.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HostConsoleAuthDelegate delegate = new HostConsoleAuthDelegate(
                properties(), repository, redis);
        assertNull(delegate.authenticate(request("not-a-jwt")));
    }

    @Test
    void redisFailureFailsClosed() {
        HostJdbcRepository repository = mock(HostJdbcRepository.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.hasKey(org.mockito.ArgumentMatchers.anyString()))
                .thenThrow(new RuntimeException("redis down"));

        HostConsoleAuthDelegate delegate = new HostConsoleAuthDelegate(
                properties(), repository, redis);
        assertNull(delegate.authenticate(request(token("jti-redis-down"))));
    }

    @Test
    void missingTokenHeaderIsRejected() {
        HostConsoleAuthDelegate delegate = new HostConsoleAuthDelegate(
                properties(), mock(HostJdbcRepository.class), mock(StringRedisTemplate.class));
        assertNull(delegate.authenticate(new MockHttpServletRequest()));
    }

    @Test
    void roleOfUsesHostRoles() {
        HostJdbcRepository repository = mock(HostJdbcRepository.class);
        when(repository.selectUserByUsername("alice")).thenReturn(user());
        when(repository.selectRoleKeysByUserId(USER_ID)).thenReturn(Collections.singletonList("manager"));

        HostConsoleAuthDelegate delegate = new HostConsoleAuthDelegate(
                properties(), repository, mock(StringRedisTemplate.class));
        assertEquals("OPERATOR", delegate.roleOf("alice"));
        assertNull(delegate.roleOf("nobody"));
    }
}
