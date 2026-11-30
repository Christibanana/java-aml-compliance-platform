package com.example.aml.user;

import com.example.aml.audit.AuditService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

@Service
public class UserAdministrationService {
    public record UserView(UUID id, String username, String displayName, boolean enabled,
                           int failedAttempts, Instant lockedUntil, boolean locked,
                           Instant lastLoginAt, List<String> roles) {}
    public record UserPage(List<UserView> content, long total, int page, int size) {}
    public record RoleView(UUID id, String code, String name) {}
    public record AuditEntry(String actor, String action, String result, Instant occurredAt) {}

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;
    private final AuditService audit;

    public UserAdministrationService(JdbcTemplate jdbc, PasswordEncoder passwords, AuditService audit) {
        this.jdbc = jdbc; this.passwords = passwords; this.audit = audit;
    }

    public UserPage list(String keyword, int page, int size) {
        int safePage = Math.max(0, page), safeSize = Math.min(100, Math.max(1, size));
        String where = keyword == null || keyword.isBlank() ? "" :
                " where lower(username) like ? or lower(display_name) like ?";
        List<Object> args = new ArrayList<>();
        if (!where.isEmpty()) {
            String value = "%" + keyword.trim().toLowerCase() + "%";
            args.add(value); args.add(value);
        }
        Long total = jdbc.queryForObject("select count(*) from sys_user" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(safeSize); pageArgs.add(safePage * safeSize);
        List<UserView> rows = jdbc.query("select id,username,display_name,enabled,failed_attempts,"
                        + "locked_until,last_login_at from sys_user" + where + " order by created_at desc,id limit ? offset ?",
                (rs, row) -> view(rs), pageArgs.toArray());
        return new UserPage(rows, total == null ? 0 : total, safePage, safeSize);
    }

    public UserView get(UUID id) {
        List<UserView> rows = jdbc.query("select id,username,display_name,enabled,failed_attempts,"
                        + "locked_until,last_login_at from sys_user where id=?", (rs, row) -> view(rs), id);
        if (rows.isEmpty()) throw new NoSuchElementException("用户不存在");
        return rows.getFirst();
    }

    public UserView me() {
        return get(currentUserId());
    }

    public List<RoleView> roles() {
        return jdbc.query("select id,code,name from sys_role order by code",
                (rs, row) -> new RoleView(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name")));
    }

    public List<AuditEntry> audit(UUID id) {
        get(id);
        return jdbc.query("select actor,action,result,occurred_at from sys_audit_log "
                        + "where resource_type='USER' and resource_id=? order by occurred_at desc limit 100",
                (rs, row) -> new AuditEntry(rs.getString("actor"), rs.getString("action"),
                        rs.getString("result"), rs.getTimestamp("occurred_at").toInstant()), id.toString());
    }

    @Transactional
    public UserView create(String username, String displayName, String password, Set<String> roleCodes) {
        lockAdminRoleAndCheckActor();
        List<UUID> roleIds = roleIds(roleCodes);
        UUID id = UUID.randomUUID();
        try {
            jdbc.update("insert into sys_user(id,username,password_hash,display_name) values(?,?,?,?)",
                    id, username.trim(), passwords.encode(password), displayName.trim());
        } catch (DataIntegrityViolationException exception) {
            throw new IllegalArgumentException("用户名已存在或输入无效", exception);
        }
        for (UUID roleId : roleIds) jdbc.update("insert into sys_user_role(user_id,role_id) values(?,?)", id, roleId);
        audit.record("CREATE", "USER", id, "SUCCESS", Map.of("roles", roleCodes));
        return get(id);
    }

    @Transactional
    public UserView update(UUID id, String displayName) {
        lockAdminRoleAndCheckActor();
        lockUser(id);
        jdbc.update("update sys_user set display_name=?,updated_at=now(),version=version+1 where id=?",
                displayName.trim(), id);
        audit.record("UPDATE", "USER", id, "SUCCESS", Map.of("field", "displayName"));
        return get(id);
    }

    @Transactional
    public UserView setEnabled(UUID id, boolean enabled) {
        lockAdminRoleAndCheckActor();
        UserView current = lockUser(id);
        if (current.enabled() == enabled) throw new IllegalArgumentException("账户已处于目标状态");
        if (!enabled && current.roles().contains("SYSTEM_ADMIN") && activeAdminCount() <= 1) {
            throw new IllegalArgumentException("不能禁用最后一个有效系统管理员");
        }
        jdbc.update("update sys_user set enabled=?,updated_at=now(),version=version+1 where id=?", enabled, id);
        audit.record(enabled ? "ENABLE" : "DISABLE", "USER", id, "SUCCESS", Map.of());
        return get(id);
    }

    @Transactional
    public UserView assignRoles(UUID id, Set<String> roleCodes) {
        lockAdminRoleAndCheckActor();
        UserView current = lockUser(id);
        List<UUID> roleIds = roleIds(roleCodes);
        if (current.enabled() && current.roles().contains("SYSTEM_ADMIN")
                && !roleCodes.contains("SYSTEM_ADMIN") && activeAdminCount() <= 1) {
            throw new IllegalArgumentException("不能降权最后一个有效系统管理员");
        }
        if (new TreeSet<>(current.roles()).equals(new TreeSet<>(roleCodes))) {
            throw new IllegalArgumentException("角色未发生变化");
        }
        jdbc.update("delete from sys_user_role where user_id=?", id);
        for (UUID roleId : roleIds) jdbc.update("insert into sys_user_role(user_id,role_id) values(?,?)", id, roleId);
        jdbc.update("update sys_user set updated_at=now(),version=version+1 where id=?", id);
        audit.record("ASSIGN_ROLES", "USER", id, "SUCCESS",
                Map.of("before", current.roles(), "after", roleCodes));
        return get(id);
    }

    @Transactional
    public void resetPassword(UUID id, String newPassword) {
        lockAdminRoleAndCheckActor();
        lockUser(id);
        updatePassword(id, newPassword, "RESET_PASSWORD");
    }

    @Transactional
    public UserView unlock(UUID id) {
        lockAdminRoleAndCheckActor();
        UserView current = lockUser(id);
        if (current.failedAttempts() == 0 && current.lockedUntil() == null) {
            throw new IllegalArgumentException("账户无需解锁");
        }
        jdbc.update("update sys_user set failed_attempts=0,locked_until=null,updated_at=now(),"
                + "version=version+1 where id=?", id);
        audit.record("UNLOCK", "USER", id, "SUCCESS", Map.of());
        return get(id);
    }

    @Transactional
    public void changeOwnPassword(String currentPassword, String newPassword) {
        UUID id = currentUserId();
        List<String> hashes = jdbc.query("select password_hash from sys_user where id=? for update",
                (rs, row) -> rs.getString(1), id);
        if (hashes.isEmpty() || !passwords.matches(currentPassword, hashes.getFirst())) {
            throw new IllegalArgumentException("当前密码不正确");
        }
        if (passwords.matches(newPassword, hashes.getFirst())) {
            throw new IllegalArgumentException("新密码不能与当前密码相同");
        }
        updatePassword(id, newPassword, "CHANGE_PASSWORD");
    }

    private void updatePassword(UUID id, String newPassword, String action) {
        jdbc.update("update sys_user set password_hash=?,updated_at=now(),version=version+1 where id=?",
                passwords.encode(newPassword), id);
        audit.record(action, "USER", id, "SUCCESS", Map.of());
    }

    private UserView lockUser(UUID id) {
        List<UserView> rows = jdbc.query("select id,username,display_name,enabled,failed_attempts,"
                        + "locked_until,last_login_at from sys_user where id=? for update",
                (rs, row) -> view(rs), id);
        if (rows.isEmpty()) throw new NoSuchElementException("用户不存在");
        return rows.getFirst();
    }

    private void lockAdminRoleAndCheckActor() {
        jdbc.queryForObject("select id from sys_role where code='SYSTEM_ADMIN' for update", UUID.class);
        Long count = jdbc.queryForObject("select count(*) from sys_user u "
                + "join sys_user_role ur on ur.user_id=u.id join sys_role r on r.id=ur.role_id "
                + "where u.username=? and u.enabled=true and r.code='SYSTEM_ADMIN'", Long.class,
                SecurityContextHolder.getContext().getAuthentication().getName());
        if (count == null || count == 0) throw new org.springframework.security.access.AccessDeniedException("Administrator access revoked");
    }

    private long activeAdminCount() {
        Long count = jdbc.queryForObject("select count(distinct u.id) from sys_user u "
                + "join sys_user_role ur on ur.user_id=u.id join sys_role r on r.id=ur.role_id "
                + "where u.enabled=true and r.code='SYSTEM_ADMIN'", Long.class);
        return count == null ? 0 : count;
    }

    private List<UUID> roleIds(Set<String> codes) {
        if (codes == null || codes.isEmpty()) throw new IllegalArgumentException("至少选择一个角色");
        List<UUID> ids = new ArrayList<>();
        for (String code : codes) {
            List<UUID> matches = jdbc.query("select id from sys_role where code=?",
                    (rs, row) -> rs.getObject(1, UUID.class), code);
            if (matches.isEmpty()) throw new IllegalArgumentException("未知角色：" + code);
            ids.add(matches.getFirst());
        }
        return ids;
    }

    private UUID currentUserId() {
        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        UUID id = jdbc.queryForObject("select id from sys_user where username=?", UUID.class, username);
        if (id == null) throw new NoSuchElementException("用户不存在");
        return id;
    }

    private UserView view(ResultSet rs) throws SQLException {
        UUID id = rs.getObject("id", UUID.class);
        Timestamp locked = rs.getTimestamp("locked_until");
        Timestamp login = rs.getTimestamp("last_login_at");
        Instant lockedUntil = locked == null ? null : locked.toInstant();
        return new UserView(id, rs.getString("username"), rs.getString("display_name"),
                rs.getBoolean("enabled"), rs.getInt("failed_attempts"), lockedUntil,
                lockedUntil != null && lockedUntil.isAfter(Instant.now()),
                login == null ? null : login.toInstant(), roleCodes(id));
    }

    private List<String> roleCodes(UUID id) {
        return jdbc.query("select r.code from sys_role r join sys_user_role ur on ur.role_id=r.id "
                        + "where ur.user_id=? order by r.code", (rs, row) -> rs.getString(1), id);
    }
}
