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

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 宿主授权库只读/菜单写入仓库（JdbcTemplate 实现）。
 *
 * <p>按宿主后台常见的五表结构读取授权并维护连接菜单子树：
 * 用户表 {@code (id, username, nickname, email, status)}、角色表
 * {@code (id, role_name, role_key, sort, status)}、用户角色表 {@code (user_id, role_id)}、
 * 菜单表 {@code (id, parent_id, title, path, component, icon, perms, type, sort, visible,
 * status, create_time, update_time)}、角色菜单表 {@code (role_id, menu_id)}。
 * 表名由 {@code host.tables.*} 覆盖，默认 {@code sys_*}。</p>
 *
 * <p><b>边界</b>：本类只负责“读用户/角色/权限 + 维护连接菜单子树”，不读取、不写
 * 密码列。</p>
 *
 * @author aicoding
 */
@Repository
public class HostJdbcRepository {

    /** 表名来自服务端配置，仍限定为安全标识符，避免拼接注入。 */
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z0-9_$.]+");

    private static final String MENU_COLUMNS =
            "id, parent_id, title, path, component, icon, perms, type, sort, visible, status, create_time, update_time";

    private final JdbcTemplate jdbcTemplate;
    private final String userTable;
    private final String roleTable;
    private final String userRoleTable;
    private final String menuTable;
    private final String roleMenuTable;

    public HostJdbcRepository(JdbcTemplate jdbcTemplate, HostAuthProperties properties) {
        this.jdbcTemplate = jdbcTemplate;
        HostAuthProperties.Tables t = properties.getTables();
        this.userTable = table(t.getUser());
        this.roleTable = table(t.getRole());
        this.userRoleTable = table(t.getUserRole());
        this.menuTable = table(t.getMenu());
        this.roleMenuTable = table(t.getRoleMenu());
    }

    private static String table(String name) {
        String v = name == null ? "" : name.trim();
        if (!IDENTIFIER.matcher(v).matches()) {
            throw new IllegalArgumentException("host.tables 非法表名: " + name);
        }
        return v;
    }

    // ------------------------------------------------------------------ 用户 / 角色 / 权限

    /** 按用户名取启用状态可判定的用户行；不存在返回 null。 */
    public HostUser selectUserByUsername(String username) {
        if (username == null || username.isEmpty()) {
            return null;
        }
        List<HostUser> rows = jdbcTemplate.query(
                "select id, username, nickname, email, status from " + userTable + " where username = ?",
                (rs, rowNum) -> {
                    HostUser u = new HostUser();
                    u.setId(rs.getLong("id"));
                    u.setUsername(rs.getString("username"));
                    u.setNickname(rs.getString("nickname"));
                    u.setEmail(rs.getString("email"));
                    int status = rs.getInt("status");
                    u.setStatus(rs.wasNull() ? null : status);
                    return u;
                }, username);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** 用户已启用角色 key（去重）。 */
    public List<String> selectRoleKeysByUserId(Long userId) {
        if (userId == null) {
            return Collections.emptyList();
        }
        return jdbcTemplate.queryForList(
                "select distinct r.role_key from " + roleTable + " r "
                        + "inner join " + userRoleTable + " ur on ur.role_id = r.id "
                        + "where ur.user_id = ? and r.status = 1",
                String.class, userId);
    }

    /** 用户全部角色（含停用），供角色菜单维护/排查使用。 */
    public List<HostRole> selectByUserId(Long userId) {
        if (userId == null) {
            return Collections.emptyList();
        }
        return jdbcTemplate.query(
                "select r.id, r.role_name, r.role_key, r.sort, r.status from " + roleTable + " r "
                        + "inner join " + userRoleTable + " ur on ur.role_id = r.id "
                        + "where ur.user_id = ? order by r.sort asc, r.id asc",
                (rs, rowNum) -> {
                    HostRole role = new HostRole();
                    role.setId(rs.getLong("id"));
                    role.setRoleName(rs.getString("role_name"));
                    role.setRoleKey(rs.getString("role_key"));
                    role.setSort(rs.getInt("sort"));
                    role.setStatus(rs.getInt("status"));
                    return role;
                }, userId);
    }

    public HostRole selectByRoleKey(String roleKey) {
        if (roleKey == null || roleKey.isEmpty()) {
            return null;
        }
        List<HostRole> rows = jdbcTemplate.query(
                "select id, role_name, role_key, sort, status from " + roleTable + " where role_key = ?",
                (rs, rowNum) -> {
                    HostRole role = new HostRole();
                    role.setId(rs.getLong("id"));
                    role.setRoleName(rs.getString("role_name"));
                    role.setRoleKey(rs.getString("role_key"));
                    role.setSort(rs.getInt("sort"));
                    role.setStatus(rs.getInt("status"));
                    return role;
                }, roleKey);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** 用户经启用角色继承的全部菜单 perms（去重）。 */
    public List<String> selectPermissionsByUserId(Long userId) {
        if (userId == null) {
            return Collections.emptyList();
        }
        return jdbcTemplate.queryForList(
                "select distinct m.perms from " + menuTable + " m "
                        + "inner join " + roleMenuTable + " rm on rm.menu_id = m.id "
                        + "inner join " + userRoleTable + " ur on ur.role_id = rm.role_id "
                        + "inner join " + roleTable + " r on r.id = ur.role_id and r.status = 1 "
                        + "where ur.user_id = ? and m.status = 1 "
                        + "and m.perms is not null and m.perms != ''",
                String.class, userId);
    }

    // ------------------------------------------------------------------ 菜单

    public List<HostMenu> selectAll() {
        return jdbcTemplate.query("select " + MENU_COLUMNS + " from " + menuTable + " order by sort asc, id asc",
                this::mapMenu);
    }

    public List<HostMenu> selectByPermsPrefix(String prefix) {
        if (prefix == null) {
            return Collections.emptyList();
        }
        return jdbcTemplate.query(
                "select " + MENU_COLUMNS + " from " + menuTable + " where perms like concat(?, '%')",
                this::mapMenu, prefix);
    }

    public List<HostMenu> selectByRoleId(Long roleId) {
        if (roleId == null) {
            return Collections.emptyList();
        }
        return jdbcTemplate.query(
                "select m.id, m.parent_id, m.title, m.path, m.component, m.icon, m.perms, "
                        + "m.type, m.sort, m.visible, m.status, m.create_time, m.update_time "
                        + "from " + menuTable + " m inner join " + roleMenuTable + " rm on rm.menu_id = m.id "
                        + "where rm.role_id = ? order by m.sort asc, m.id asc",
                this::mapMenu, roleId);
    }

    /** 自增 id 插入；成功后把生成主键回填到 {@code menu.id}。 */
    public void insert(HostMenu menu) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "insert into " + menuTable + "(parent_id, title, path, component, icon, perms, type, sort, "
                            + "visible, status, create_time, update_time) "
                            + "values(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now(), now())",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setObject(1, menu.getParentId());
            ps.setString(2, menu.getTitle());
            ps.setString(3, menu.getPath());
            ps.setString(4, menu.getComponent());
            ps.setString(5, menu.getIcon());
            ps.setString(6, menu.getPerms());
            ps.setObject(7, menu.getType());
            ps.setObject(8, menu.getSort());
            ps.setObject(9, menu.getVisible());
            ps.setObject(10, menu.getStatus());
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key != null) {
            menu.setId(key.longValue());
        }
    }

    public void update(HostMenu menu) {
        if (menu.getId() == null) {
            throw new IllegalArgumentException("更新菜单缺少 id");
        }
        jdbcTemplate.update(
                "update " + menuTable + " set parent_id = ?, title = ?, path = ?, component = ?, icon = ?, "
                        + "perms = ?, type = ?, sort = ?, visible = ?, status = ?, update_time = now() "
                        + "where id = ?",
                menu.getParentId(), menu.getTitle(), menu.getPath(), menu.getComponent(), menu.getIcon(),
                menu.getPerms(), menu.getType(), menu.getSort(), menu.getVisible(), menu.getStatus(),
                menu.getId());
    }

    public void deleteById(Long id) {
        if (id == null) {
            return;
        }
        jdbcTemplate.update("delete from " + menuTable + " where id = ?", id);
    }

    // ------------------------------------------------------------------ 角色-菜单

    public List<Long> selectMenuIdsByRoleId(Long roleId) {
        if (roleId == null) {
            return Collections.emptyList();
        }
        return jdbcTemplate.queryForList("select menu_id from " + roleMenuTable + " where role_id = ?",
                Long.class, roleId);
    }

    public void deleteByMenuIds(List<Long> menuIds) {
        if (menuIds == null || menuIds.isEmpty()) {
            return;
        }
        StringBuilder sql = new StringBuilder("delete from " + roleMenuTable + " where menu_id in (");
        for (int i = 0; i < menuIds.size(); i++) {
            if (i > 0) {
                sql.append(',');
            }
            sql.append('?');
        }
        sql.append(')');
        jdbcTemplate.update(sql.toString(), menuIds.toArray());
    }

    public void insertBatch(Long roleId, List<Long> menuIds) {
        if (roleId == null || menuIds == null || menuIds.isEmpty()) {
            return;
        }
        jdbcTemplate.batchUpdate("insert into " + roleMenuTable + "(role_id, menu_id) values(?, ?)",
                menuIds, menuIds.size(), (ps, menuId) -> {
                    ps.setLong(1, roleId);
                    ps.setLong(2, menuId);
                });
    }

    private HostMenu mapMenu(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        HostMenu menu = new HostMenu();
        menu.setId(rs.getLong("id"));
        long parentId = rs.getLong("parent_id");
        menu.setParentId(rs.wasNull() ? null : parentId);
        menu.setTitle(rs.getString("title"));
        menu.setPath(rs.getString("path"));
        menu.setComponent(rs.getString("component"));
        menu.setIcon(rs.getString("icon"));
        menu.setPerms(rs.getString("perms"));
        int type = rs.getInt("type");
        menu.setType(rs.wasNull() ? null : type);
        int sort = rs.getInt("sort");
        menu.setSort(rs.wasNull() ? null : sort);
        int visible = rs.getInt("visible");
        menu.setVisible(rs.wasNull() ? null : visible);
        int status = rs.getInt("status");
        menu.setStatus(rs.wasNull() ? null : status);
        java.sql.Timestamp created = rs.getTimestamp("create_time");
        menu.setCreateTime(created == null ? null : created.toLocalDateTime());
        java.sql.Timestamp updated = rs.getTimestamp("update_time");
        menu.setUpdateTime(updated == null ? null : updated.toLocalDateTime());
        return menu;
    }
}
