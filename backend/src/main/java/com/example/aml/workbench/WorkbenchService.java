package com.example.aml.workbench;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class WorkbenchService {
    public enum Queue {MY_ALERTS, UNASSIGNED_ALERTS, MY_CASES, PENDING_REVIEW_CASES, HANDLED_TODAY}
    public enum Owner {ALL, ME, UNASSIGNED}
    public enum Sort {NEWEST, OLDEST}

    public record Counts(long myAlerts, long unassignedAlerts, long myCases,
                         long pendingReviewCases, long handledToday) {}
    public record Task(UUID id, String type, String reference, String title, String status,
                       String riskLevel, UUID ownerId, String ownerUsername, Instant createdAt) {}
    public record TaskPage(List<Task> content, long total, int page, int size) {}

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private final JdbcTemplate jdbc;

    public WorkbenchService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Counts counts() {
        User user = currentUser();
        long myAlerts = user.alertReview() ? count("select count(*) from aml_alert where assigned_to=? "
                + "and status in ('ASSIGNED','IN_REVIEW')", user.id()) : 0;
        long unassigned = user.alertReview() ? count("select count(*) from aml_alert where assigned_to is null "
                + "and status='NEW'") : 0;
        long myCases = user.caseInvestigate() ? count("select count(*) from aml_case where investigator_id=? "
                + "and status<>'CLOSED'", user.id()) : 0;
        long review = user.caseInvestigate() ? count("select count(*) from aml_case where status='PENDING_REVIEW'") : 0;
        Timestamp start = todayStart();
        Timestamp end = tomorrowStart();
        long handled = 0;
        if (user.alertReview()) handled += count("select count(distinct alert_id) from aml_alert_history "
                + "where operator_id=? and occurred_at>=? and occurred_at<?", user.id(), start, end);
        if (user.caseInvestigate()) handled += count("select count(distinct case_id) from aml_case_history "
                + "where operator_id=? and occurred_at>=? and occurred_at<?", user.id(), start, end);
        return new Counts(myAlerts, unassigned, myCases, review, handled);
    }

    public TaskPage tasks(Queue queue, String status, String riskLevel, Owner owner, Sort sort, int page, int size) {
        User user = currentUser();
        if (queue == Queue.MY_ALERTS || queue == Queue.UNASSIGNED_ALERTS) require(user.alertReview());
        if (queue == Queue.MY_CASES || queue == Queue.PENDING_REVIEW_CASES) require(user.caseInvestigate());
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        StringBuilder sql = new StringBuilder(" from (");
        List<Object> args = new ArrayList<>();
        boolean alerts = queue == Queue.MY_ALERTS || queue == Queue.UNASSIGNED_ALERTS || queue == Queue.HANDLED_TODAY;
        boolean cases = queue == Queue.MY_CASES || queue == Queue.PENDING_REVIEW_CASES || queue == Queue.HANDLED_TODAY;
        if (alerts && user.alertReview()) {
            sql.append("select a.id,'ALERT' task_type,a.alert_no reference,a.summary title,a.status,"
                    + "a.risk_level,a.assigned_to owner_id,u.username owner_username,a.created_at "
                    + "from aml_alert a left join sys_user u on u.id=a.assigned_to where 1=1");
            if (queue == Queue.MY_ALERTS) {
                sql.append(" and a.assigned_to=? and a.status in ('ASSIGNED','IN_REVIEW')"); args.add(user.id());
            } else if (queue == Queue.UNASSIGNED_ALERTS) sql.append(" and a.assigned_to is null and a.status='NEW'");
            else {
                sql.append(" and exists (select 1 from aml_alert_history h where h.alert_id=a.id "
                        + "and h.operator_id=? and h.occurred_at>=? and h.occurred_at<?)");
                args.add(user.id()); args.add(todayStart()); args.add(tomorrowStart());
            }
        }
        if (cases && user.caseInvestigate()) {
            if (sql.length() > " from (".length()) sql.append(" union all ");
            sql.append("select c.id,'CASE' task_type,c.case_no reference,c.title,c.status,"
                    + "c.priority risk_level,c.investigator_id owner_id,u.username owner_username,c.created_at "
                    + "from aml_case c left join sys_user u on u.id=c.investigator_id where 1=1");
            if (queue == Queue.MY_CASES) {
                sql.append(" and c.investigator_id=? and c.status<>'CLOSED'"); args.add(user.id());
            } else if (queue == Queue.PENDING_REVIEW_CASES) sql.append(" and c.status='PENDING_REVIEW'");
            else {
                sql.append(" and exists (select 1 from aml_case_history h where h.case_id=c.id "
                        + "and h.operator_id=? and h.occurred_at>=? and h.occurred_at<?)");
                args.add(user.id()); args.add(todayStart()); args.add(tomorrowStart());
            }
        }
        if (sql.length() == " from (".length()) return new TaskPage(List.of(), 0, safePage, safeSize);
        sql.append(") t where 1=1");
        if (status != null && !status.isBlank()) { sql.append(" and t.status=?"); args.add(status.trim().toUpperCase()); }
        if (riskLevel != null && !riskLevel.isBlank()) {
            sql.append(" and t.risk_level=?"); args.add(riskLevel.trim().toUpperCase());
        }
        if (owner == Owner.ME) { sql.append(" and t.owner_id=?"); args.add(user.id()); }
        else if (owner == Owner.UNASSIGNED) sql.append(" and t.owner_id is null");
        long total = count("select count(*)" + sql, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(safeSize); pageArgs.add(safePage * safeSize);
        List<Task> content = jdbc.query("select t.*" + sql + " order by t.created_at "
                        + (sort == Sort.OLDEST ? "asc" : "desc") + ",t.id limit ? offset ?",
                (rs, row) -> new Task(rs.getObject("id", UUID.class), rs.getString("task_type"),
                        rs.getString("reference"), rs.getString("title"), rs.getString("status"),
                        rs.getString("risk_level"), rs.getObject("owner_id", UUID.class),
                        rs.getString("owner_username"), rs.getTimestamp("created_at").toInstant()),
                pageArgs.toArray());
        return new TaskPage(content, total, safePage, safeSize);
    }

    private User currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        UUID id = jdbc.queryForObject("select id from sys_user where username=?", UUID.class, authentication.getName());
        boolean alert = authentication.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ALERT_REVIEW"));
        boolean cases = authentication.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("CASE_INVESTIGATE"));
        return new User(id, alert, cases);
    }

    private static void require(boolean allowed) {
        if (!allowed) throw new AccessDeniedException("No permission for this queue");
    }

    private long count(String sql, Object... args) {
        Long result = jdbc.queryForObject(sql, Long.class, args);
        return result == null ? 0 : result;
    }

    private static Timestamp todayStart() {
        return Timestamp.from(LocalDate.now(BUSINESS_ZONE).atStartOfDay(BUSINESS_ZONE).toInstant());
    }

    private static Timestamp tomorrowStart() {
        return Timestamp.from(LocalDate.now(BUSINESS_ZONE).plusDays(1).atStartOfDay(BUSINESS_ZONE).toInstant());
    }

    private record User(UUID id, boolean alertReview, boolean caseInvestigate) {}
}
