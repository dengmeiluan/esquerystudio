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

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 宿主适配配置（前缀 {@code host}）。
 *
 * <p>独立部署的 ESQueryStudio server 复用宿主应用的登录与菜单权限时，只需要这一组键：
 * JWT 共享密钥、宿主连接中心的同步地址与令牌，以及宿主用户/角色/菜单表的表名。
 * Redis / MySQL 连接沿用 Spring Boot 标准键（{@code spring.redis.*} /
 * {@code spring.datasource.*}），本类不重复声明，避免出现两套事实源。</p>
 *
 * <p><b>表结构契约</b>：授权读取与连接菜单供给按「用户表 / 角色表 / 用户角色表 / 菜单表 /
 * 角色菜单表」五张表查询，列名约定见 {@link HostJdbcRepository}；表名可用
 * {@code host.tables.*} 覆盖，默认值与常见后台脚手架一致。</p>
 *
 * <p><b>安全</b>：{@code jwt-secret} / {@code sync-token} 只从环境变量注入，
 * 不提供默认值、不打日志；{@link #toString()} 也不输出它们。</p>
 *
 * @author aicoding
 */
@Component
@ConfigurationProperties(prefix = "host")
public class HostAuthProperties {

    private final Auth auth = new Auth();
    private final Infra infra = new Infra();
    private final Tables tables = new Tables();

    public Auth getAuth() {
        return auth;
    }

    public Infra getInfra() {
        return infra;
    }

    public Tables getTables() {
        return tables;
    }

    /** 鉴权委托配置。 */
    public static class Auth {
        /** 宿主应用的 JWT HS256 共享密钥，必须与宿主侧签发 token 的密钥完全一致。 */
        private String jwtSecret = "";
        /** 宿主 token 的 Redis 黑名单前缀；为空时跳过撤销检查（仅验签）。 */
        private String blacklistPrefix = "";

        public String getJwtSecret() {
            return jwtSecret;
        }

        public void setJwtSecret(String jwtSecret) {
            this.jwtSecret = jwtSecret;
        }

        public String getBlacklistPrefix() {
            return blacklistPrefix;
        }

        public void setBlacklistPrefix(String blacklistPrefix) {
            this.blacklistPrefix = blacklistPrefix;
        }
    }

    /** 宿主连接中心（infra）同步配置。 */
    public static class Infra {
        /** 连接中心服务根地址，例如 {@code http://127.0.0.1:7791}；为空时不同步。 */
        private String syncUrl = "";
        /** 调用连接中心内部同步接口的共享令牌（请求头 {@code X-Infra-Sync-Token}）。 */
        private String syncToken = "";
        /** 内部同步接口路径（相对 {@code sync-url}），按宿主实际情况配置。 */
        private String syncPath = "/api/internal/sync/es-connections";

        public String getSyncUrl() {
            return syncUrl;
        }

        public void setSyncUrl(String syncUrl) {
            this.syncUrl = syncUrl;
        }

        public String getSyncToken() {
            return syncToken;
        }

        public void setSyncToken(String syncToken) {
            this.syncToken = syncToken;
        }

        public String getSyncPath() {
            return syncPath;
        }

        public void setSyncPath(String syncPath) {
            this.syncPath = syncPath;
        }
    }

    /** 宿主授权表的表名（默认值=常见后台脚手架命名）。 */
    public static class Tables {
        private String user = "sys_user";
        private String role = "sys_role";
        private String userRole = "sys_user_role";
        private String menu = "sys_menu";
        private String roleMenu = "sys_role_menu";

        public String getUser() {
            return user;
        }

        public void setUser(String user) {
            this.user = user;
        }

        public String getRole() {
            return role;
        }

        public void setRole(String role) {
            this.role = role;
        }

        public String getUserRole() {
            return userRole;
        }

        public void setUserRole(String userRole) {
            this.userRole = userRole;
        }

        public String getMenu() {
            return menu;
        }

        public void setMenu(String menu) {
            this.menu = menu;
        }

        public String getRoleMenu() {
            return roleMenu;
        }

        public void setRoleMenu(String roleMenu) {
            this.roleMenu = roleMenu;
        }
    }

    /** 脱敏：密钥与令牌不出场。 */
    @Override
    public String toString() {
        return "HostAuthProperties{jwtSecret=" + (auth.getJwtSecret() == null || auth.getJwtSecret().isEmpty()
                ? "(empty)" : "(set)")
                + ", syncUrl=" + infra.getSyncUrl() + ", tables=" + tables.getUser() + "}";
    }
}
