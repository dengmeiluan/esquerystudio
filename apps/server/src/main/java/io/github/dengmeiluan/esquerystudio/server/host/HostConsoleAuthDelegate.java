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

import io.github.dengmeiluan.esquerystudio.console.auth.ConsoleAuthDelegate;
import io.github.dengmeiluan.esquerystudio.console.auth.ConsolePrincipal;
import io.github.dengmeiluan.esquerystudio.console.auth.ConsoleRole;
import io.github.dengmeiluan.esquerystudio.console.auth.DelegatedTokenRevocations;
import io.github.dengmeiluan.esquerystudio.console.mcp.McpKeyOwnerResolver;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.SecretKey;
import javax.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 宿主登录委托（通用实现）。
 *
 * <p>控制台页面随请求携带宿主 JWT（{@code X-Es-Host-Token}），本类用共享
 * {@code JWT_SECRET} 做 HS256 验签，再查 Redis 黑名单与宿主用户表
 * 状态认出身份，免控制台内置登录。角色映射：admin → ADMIN、manager → OPERATOR、
 * 其余 → VIEWER；认不出（无头/过期/黑名单/禁用/基础设施异常）一律返回 {@code null}。
 * 本服务已关闭内置登录，因此 null 等同于拒绝，不存在任何本地账号回落路径。</p>
 *
 * <p><b>不记录 token / 密码</b>：异常 message 可能含敏感片段，因此只记录
 * username 与简短原因。</p>
 *
 * <p>同时实现 {@link McpKeyOwnerResolver}：ADMIN 代签 MCP key 时按宿主真实角色与
 * 页面授权收窄，控制台打不开的连接/工具 MCP key 也不能访问。</p>
 *
 * @author aicoding
 */
@Component
public class HostConsoleAuthDelegate implements ConsoleAuthDelegate, McpKeyOwnerResolver {

    private static final Logger log = LoggerFactory.getLogger(HostConsoleAuthDelegate.class);

    private static final String HOST_TOKEN_HEADER = "X-Es-Host-Token";
    private static final String CONN_PERMS_PREFIX = "ops:es-console:conn:";

    /** 分支展开白名单：仅六设计分支可展开，防任意 perm 意外扩大授权面。 */
    private static final Set<String> BRANCH_EXPAND_READ =
            new LinkedHashSet<>(Arrays.asList("obs", "query", "deep"));
    private static final Set<String> BRANCH_EXPAND_WRITE =
            new LinkedHashSet<>(Arrays.asList("wdata", "windex", "wdanger"));

    private final HostJdbcRepository repository;
    private final StringRedisTemplate redisTemplate;
    /** 宿主 token 黑名单前缀；空=不做撤销检查（配置 host.auth.blacklist-prefix）。 */
    private final String blacklistPrefix;
    private final SecretKey signingKey;
    private final boolean keyUsable;
    private final AtomicLong redisFailureCount = new AtomicLong();

    public HostConsoleAuthDelegate(HostAuthProperties properties,
                                       HostJdbcRepository repository,
                                       StringRedisTemplate redisTemplate) {
        this.repository = repository;
        this.redisTemplate = redisTemplate;
        this.blacklistPrefix = StringUtils.trimWhitespace(properties.getAuth().getBlacklistPrefix());
        String secret = properties.getAuth().getJwtSecret();
        SecretKey key = null;
        if (!StringUtils.hasText(secret)) {
            log.error("[host-auth] host.auth.jwt-secret 未配置：宿主登录委托不可用"
                    + "（与环境变量 HOST_JWT_SECRET 对齐宿主签发密钥）");
        } else {
            try {
                key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
            } catch (RuntimeException e) {
                log.error("[host-auth] host.auth.jwt-secret 长度不足 HS256 要求（至少 32 字节），"
                        + "宿主登录委托不可用");
            }
        }
        this.signingKey = key;
        this.keyUsable = key != null;
    }

    @Override
    public ConsolePrincipal authenticate(HttpServletRequest request) {
        String token = request.getHeader(HOST_TOKEN_HEADER);
        if (!StringUtils.hasText(token)) {
            return null;
        }
        /* 控制台内已点过「退出」：本实例拒绝表优先于宿主 JWT 校验。 */
        if (DelegatedTokenRevocations.isRevoked(token)) {
            return null;
        }
        if (!keyUsable) {
            return null;
        }
        final Claims claims;
        try {
            claims = Jwts.parserBuilder()
                    .setSigningKey(signingKey)
                    .build()
                    .parseClaimsJws(token)
                    .getBody();
        } catch (Exception e) {
            // 签名不合法 / 过期：返回 null（内置登录已关闭，等同拒绝）
            return null;
        }
        String username = claims.getSubject();
        if (!StringUtils.hasText(username)) {
            return null;
        }
        if (isBlacklisted(claims.getId())) {
            return null;
        }
        try {
            HostUser user = repository.selectUserByUsername(username);
            if (user == null || user.getStatus() == null || user.getStatus() != 1) {
                return null;
            }
            Map<String, String> attributes = new LinkedHashMap<>();
            if (StringUtils.hasText(user.getEmail())) {
                attributes.put("email", user.getEmail());
            }
            return new ConsolePrincipal(user.getUsername(), resolveRole(user.getId()), false, true,
                    user.getNickname(), attributes.isEmpty() ? null : attributes,
                    resolveGrantedPages(user.getId()));
        } catch (RuntimeException e) {
            /* 数据库不可用：fail-closed，避免“查不到用户=放行”的越权面 */
            log.warn("[host-auth] 用户/菜单查询失败，拒绝本次委托身份 username={}: {}",
                    username, e.getMessage(), e);
            return null;
        }
    }

    /** 控制台 /auth/logout 用：报出宿主令牌原文，内核才能登记本实例拒绝表。 */
    @Override
    public String tokenOf(HttpServletRequest request) {
        return request.getHeader(HOST_TOKEN_HEADER);
    }

    /** 控制台内登出：按宿主 JWT 的 exp 登记拒绝表（到 exp 自动淘汰）。 */
    @Override
    public boolean revoke(String token) {
        if (!StringUtils.hasText(token) || !keyUsable) {
            return false;
        }
        try {
            Claims claims = Jwts.parserBuilder()
                    .setSigningKey(signingKey)
                    .build()
                    .parseClaimsJws(token)
                    .getBody();
            long expiresAt = claims.getExpiration() == null
                    ? System.currentTimeMillis() + 3_600_000L
                    : claims.getExpiration().getTime();
            return DelegatedTokenRevocations.revoke(token, expiresAt);
        } catch (Exception e) {
            return false;
        }
    }

    /** 带了宿主令牌就不得回落内置登录（本部署内置登录已关闭，仍显式收口防旧 token 复活）。 */
    @Override
    public boolean hasCredential(HttpServletRequest request) {
        return StringUtils.hasText(request.getHeader(HOST_TOKEN_HEADER));
    }

    /** MCP 代签角色解析：ADMIN 为其他用户签发 key 时按宿主真实角色收窄。 */
    @Override
    public String roleOf(String username) {
        if (!StringUtils.hasText(username)) {
            return null;
        }
        try {
            HostUser user = repository.selectUserByUsername(username);
            if (user == null || user.getStatus() == null || user.getStatus() != 1) {
                return null;
            }
            return resolveRole(user.getId()).name();
        } catch (RuntimeException e) {
            log.warn("[host-auth] MCP 角色解析失败 username={}: {}", username, e.getMessage(), e);
            return null;
        }
    }

    /** MCP 代签页面范围：目标用户真实连接菜单授权（admin 目标展开全部连接页）。 */
    @Override
    public Set<String> pagesOf(String username) {
        if (!StringUtils.hasText(username)) {
            return null;
        }
        try {
            HostUser user = repository.selectUserByUsername(username);
            if (user == null || user.getStatus() == null || user.getStatus() != 1) {
                return null;
            }
            return resolveGrantedPages(user.getId());
        } catch (RuntimeException e) {
            log.warn("[host-auth] MCP 页面授权解析失败 username={}: {}", username, e.getMessage(), e);
            return null;
        }
    }

    private boolean isBlacklisted(String tokenId) {
        if (!StringUtils.hasText(tokenId) || blacklistPrefix.isEmpty()) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(redisTemplate.hasKey(blacklistPrefix + tokenId));
        } catch (RuntimeException e) {
            /* Redis 不可用时 fail-closed：无法确认撤销状态就不接受委托身份 */
            long failures = redisFailureCount.incrementAndGet();
            if (failures == 1 || failures % 100 == 0) {
                log.warn("[host-auth] Redis 黑名单查询失败（fail-closed，累计 {} 次）: {}",
                        failures, e.getMessage(), e);
            }
            return true;
        }
    }

    /** 兜底角色：admin → ADMIN / manager → OPERATOR / 其余 → VIEWER。 */
    private ConsoleRole resolveRole(Long userId) {
        List<String> roleKeys = repository.selectRoleKeysByUserId(userId);
        if (roleKeys == null) {
            return ConsoleRole.VIEWER;
        }
        boolean manager = false;
        for (String roleKey : roleKeys) {
            if ("admin".equals(roleKey)) {
                return ConsoleRole.ADMIN;
            }
            if ("manager".equals(roleKey)) {
                manager = true;
            }
        }
        return manager ? ConsoleRole.OPERATOR : ConsoleRole.VIEWER;
    }

    /**
     * 通用页面授权解析（与宿主控制台同口径）：
     * admin 超管展开全部已注册连接的全页读写键；普通用户解析
     * {@code ops:es-console:conn:*} 的分支/叶子授权；空集=全拒，null=不启用页面级。
     */
    private Set<String> resolveGrantedPages(Long userId) {
        List<String> roleKeys = repository.selectRoleKeysByUserId(userId);
        if (roleKeys != null) {
            for (String roleKey : roleKeys) {
                if ("admin".equals(roleKey)) {
                    return superAdminGrants();
                }
            }
        }
        List<String> perms = repository.selectPermissionsByUserId(userId);
        Set<String> granted = new LinkedHashSet<>();
        if (perms != null) {
            for (String perm : perms) {
                if (perm == null) {
                    continue;
                }
                if (perm.startsWith(CONN_PERMS_PREFIX)) {
                    String rest = perm.substring(CONN_PERMS_PREFIX.length());
                    int group = rest.indexOf(":g:");
                    if (group >= 0) {
                        String connId = rest.substring(0, group);
                        String branch = rest.substring(group + ":g:".length());
                        if (BRANCH_EXPAND_READ.contains(branch)) {
                            for (String pageKey : HostLinkMenuProvisioner.pageKeysOfReadBranch(branch)) {
                                granted.add("conn:" + connId + ":" + pageKey);
                            }
                        } else if (BRANCH_EXPAND_WRITE.contains(branch)) {
                            for (String pageKey : HostLinkMenuProvisioner.pageKeysOfWriteBranch(branch)) {
                                granted.add("conn:" + connId + ":w:" + pageKey);
                            }
                        }
                        continue;
                    }
                    int page = rest.indexOf(":page:");
                    int write = rest.indexOf(":write:");
                    if (page >= 0) {
                        String connId = rest.substring(0, page);
                        String pageKey = rest.substring(page + ":page:".length());
                        if (!pageKey.isEmpty()) {
                            granted.add("conn:" + connId + ":" + pageKey);
                        }
                    } else if (write >= 0) {
                        String connId = rest.substring(0, write);
                        String pageKey = rest.substring(write + ":write:".length());
                        if (!pageKey.isEmpty()) {
                            granted.add("conn:" + connId + ":w:" + pageKey);
                        }
                    }
                }
            }
        }
        return granted;
    }

    /**
     * admin 超管不再返回 null（否则前端安全中心显示「宿主未下发连接级授权」误导），
     * 改为展开全部已注册连接的全部页读写键；零连接档案返回 null 保持全豁免。
     */
    private Set<String> superAdminGrants() {
        Set<String> connIds = new LinkedHashSet<>();
        List<HostMenu> all = repository.selectAll();
        if (all != null) {
            for (HostMenu menu : all) {
                String perms = menu.getPerms();
                if (perms == null || !perms.startsWith(CONN_PERMS_PREFIX)) {
                    continue;
                }
                String rest = perms.substring(CONN_PERMS_PREFIX.length());
                int sep = rest.indexOf(':');
                if (sep > 0) {
                    connIds.add(rest.substring(0, sep));
                }
            }
        }
        if (connIds.isEmpty()) {
            return null;
        }
        Set<String> granted = new LinkedHashSet<>();
        for (String connId : connIds) {
            for (String pageKey : HostLinkMenuProvisioner.allPageKeys()) {
                granted.add("conn:" + connId + ":" + pageKey);
                granted.add("conn:" + connId + ":w:" + pageKey);
            }
        }
        return granted;
    }
}
