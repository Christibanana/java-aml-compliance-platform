package com.example.aml.customer;

import com.example.aml.audit.AuditService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class KycService {
    public record KycRecord(UUID id, UUID customerId, String status, String documentSummary,
                            UUID submittedBy, Instant submittedAt, UUID reviewedBy, Instant reviewedAt,
                            String reviewReason, Instant expiresAt, long version) {}
    public record KycEvent(String fromStatus, String toStatus, UUID operatorId, String reason,
                           Instant occurredAt, Long dataVersion) {}
    public record KycDetail(KycRecord current, List<KycEvent> history) {}
    public record PendingKyc(UUID customerId, String customerNo, String fullName, UUID kycId, Instant submittedAt) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public KycService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public KycDetail get(UUID customerId) {
        requireCustomer(customerId, false);
        return detail(customerId);
    }

    @Transactional(readOnly = true)
    public List<PendingKyc> pending() {
        return jdbc.query("select c.id,c.customer_no,c.full_name,k.id,k.submitted_at from aml_customer c "
                        + "join lateral (select id,status,submitted_at from aml_customer_kyc "
                        + "where customer_id=c.id order by created_at desc,id desc limit 1) k on true "
                        + "where k.status='PENDING' order by k.submitted_at,c.id limit 100",
                (rs, row) -> new PendingKyc(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getObject(4, UUID.class), instant(rs.getTimestamp(5))));
    }

    @Transactional
    public KycDetail saveDraft(UUID customerId, String summary, Long expectedVersion) {
        requireCustomer(customerId, true);
        KycRecord current = latest(customerId);
        UUID actor = actorId();
        Instant now = Instant.now();
        if (current != null && current.status().equals("DRAFT")) {
            if (expectedVersion == null || expectedVersion != current.version())
                throw new IllegalArgumentException("KYC 资料版本已变化，请刷新后重试");
            jdbc.update("update aml_customer_kyc set document_summary=?,version=version+1,updated_at=? where id=?",
                    summary.trim(), Timestamp.from(now), current.id());
            event(current.id(), customerId, "DRAFT", "DRAFT", actor, "修改草稿", now);
        } else if (current == null || current.status().equals("REJECTED")) {
            UUID id = UUID.randomUUID();
            jdbc.update("insert into aml_customer_kyc(id,customer_id,status,document_summary,source,created_at) "
                            + "values(?,?,'DRAFT',?,'SYNTHETIC',?)",
                    id, customerId, summary.trim(), Timestamp.from(now));
            event(id, customerId, current == null ? null : "REJECTED", "DRAFT", actor, "保存草稿", now);
        } else throw new IllegalArgumentException("当前状态不能编辑草稿，请先发起复核");
        audit.record("SAVE_DRAFT", "CUSTOMER_KYC", customerId, "SUCCESS", Map.of("customerId", customerId.toString()));
        return detail(customerId);
    }

    @Transactional
    public KycDetail reassess(UUID customerId) {
        requireCustomer(customerId, true);
        KycRecord current = latest(customerId);
        if (current == null || !current.status().equals("VERIFIED"))
            throw new IllegalArgumentException("仅已通过的 KYC 可发起后续复核");
        UUID actor = actorId();
        Instant now = Instant.now();
        UUID id = UUID.randomUUID();
        jdbc.update("insert into aml_customer_kyc(id,customer_id,status,document_summary,source,created_at) "
                        + "values(?,?,'DRAFT',?,'SYNTHETIC',?)",
                id, customerId, current.documentSummary(), Timestamp.from(now));
        event(id, customerId, "VERIFIED", "DRAFT", actor, "发起后续复核", now);
        audit.record("REASSESS", "CUSTOMER_KYC", id, "SUCCESS", Map.of("customerId", customerId.toString()));
        return detail(customerId);
    }

    @Transactional
    public void invalidateForProfileEdit(UUID customerId) {
        requireCustomer(customerId, true);
        KycRecord current = latest(customerId);
        if (current == null || current.status().equals("DRAFT") || current.status().equals("REJECTED")) return;
        UUID actor = actorId();
        Instant now = Instant.now();
        if (current.status().equals("PENDING")) {
            jdbc.update("update aml_customer_kyc set status='REJECTED',review_reason=?,updated_at=? where id=?",
                    "关键客户资料已修改，申请作废", Timestamp.from(now), current.id());
            event(current.id(), customerId, "PENDING", "REJECTED", actor, "关键资料变更，待审申请作废", now);
        }
        UUID id = UUID.randomUUID();
        jdbc.update("insert into aml_customer_kyc(id,customer_id,status,document_summary,source,created_at) "
                        + "values(?,?,'DRAFT',?,'SYNTHETIC',?)",
                id, customerId, current.documentSummary(), Timestamp.from(now));
        event(id, customerId, current.status(), "DRAFT", actor, "关键客户资料变更", now);
        audit.record("INVALIDATE", "CUSTOMER_KYC", id, "SUCCESS", Map.of("customerId", customerId.toString()));
    }

    @Transactional
    public KycDetail submit(UUID customerId, String summary) {
        requireCustomer(customerId, true);
        UUID actor = actorId();
        KycRecord previous = latest(customerId);
        Instant now = Instant.now();
        String effectiveSummary = summary == null || summary.isBlank()
                ? previous == null ? "" : previous.documentSummary() : summary.trim();
        if (effectiveSummary == null || effectiveSummary.isBlank())
            throw new IllegalArgumentException("提交前必须填写 KYC 资料摘要");
        if (previous != null) {
            if (previous.status().equals("PENDING")) throw new IllegalArgumentException("已有待审核的 KYC 记录");
            if (previous.status().equals("DRAFT")) {
                jdbc.update("update aml_customer_kyc set status='PENDING',document_summary=?,submitted_by=?,"
                                + "submitted_at=?,version=version+1,updated_at=? where id=?",
                        effectiveSummary, actor, Timestamp.from(now), Timestamp.from(now), previous.id());
                event(previous.id(), customerId, "DRAFT", "PENDING", actor, "提交资料摘要", now);
                audit.record("SUBMIT", "CUSTOMER_KYC", previous.id(), "SUCCESS",
                        Map.of("customerId", customerId.toString()));
                return detail(customerId);
            }
            if (previous.status().equals("VERIFIED")) {
                if (previous.expiresAt() == null || previous.expiresAt().isAfter(now)) {
                    throw new IllegalArgumentException("当前 KYC 尚未到期");
                }
                jdbc.update("update aml_customer_kyc set status='EXPIRED',updated_at=? where id=?",
                        Timestamp.from(now), previous.id());
                event(previous.id(), customerId, "VERIFIED", "EXPIRED", actor, "有效期届满", now);
            }
        }
        UUID id = UUID.randomUUID();
        jdbc.update("insert into aml_customer_kyc(id,customer_id,status,document_summary,source,submitted_by,submitted_at) "
                        + "values(?,?,'PENDING',?,'SYNTHETIC',?,?)",
                id, customerId, effectiveSummary, actor, Timestamp.from(now));
        event(id, customerId, null, "PENDING", actor, "提交资料摘要", now);
        audit.record("SUBMIT", "CUSTOMER_KYC", id, "SUCCESS", Map.of("customerId", customerId.toString()));
        return detail(customerId);
    }

    @Transactional
    public KycDetail review(UUID customerId, String decision, String reason, Instant expiresAt) {
        requireCustomer(customerId, true);
        KycRecord current = latest(customerId);
        if (current == null) throw new NoSuchElementException("客户尚无 KYC 记录");
        if (!current.status().equals("PENDING")) throw new IllegalArgumentException("仅待审核记录可审核");
        if (!decision.equals("VERIFIED") && !decision.equals("REJECTED")) {
            throw new IllegalArgumentException("审核结论仅支持 VERIFIED 或 REJECTED");
        }
        Instant now = Instant.now();
        if (decision.equals("VERIFIED") && (expiresAt == null || !expiresAt.isAfter(now))) {
            throw new IllegalArgumentException("审核通过时须设置未来的到期时间");
        }
        if (decision.equals("REJECTED") && expiresAt != null) {
            throw new IllegalArgumentException("退回审核不得设置到期时间");
        }
        UUID actor = actorId();
        jdbc.update("update aml_customer_kyc set status=?,reviewed_by=?,reviewed_at=?,review_reason=?,expires_at=?," 
                        + "verified_at=?,version=version+1,updated_at=? where id=?",
                decision, actor, Timestamp.from(now), reason.trim(),
                expiresAt == null ? null : Timestamp.from(expiresAt),
                decision.equals("VERIFIED") ? Timestamp.from(now) : null, Timestamp.from(now), current.id());
        event(current.id(), customerId, "PENDING", decision, actor, reason.trim(), now);
        audit.record("REVIEW", "CUSTOMER_KYC", current.id(), "SUCCESS",
                Map.of("customerId", customerId.toString(), "decision", decision));
        return detail(customerId);
    }

    private KycDetail detail(UUID customerId) {
        KycRecord current = latest(customerId);
        if (current != null && current.status().equals("VERIFIED") && current.expiresAt() != null
                && !current.expiresAt().isAfter(Instant.now())) {
            current = new KycRecord(current.id(), current.customerId(), "EXPIRED", current.documentSummary(),
                    current.submittedBy(), current.submittedAt(), current.reviewedBy(), current.reviewedAt(),
                    current.reviewReason(), current.expiresAt(), current.version());
        }
        List<KycEvent> history = jdbc.query("select from_status,to_status,operator_id,reason,occurred_at,data_version "
                        + "from aml_customer_kyc_history where customer_id=? order by occurred_at desc,id desc",
                (rs, row) -> new KycEvent(rs.getString(1), rs.getString(2),
                        rs.getObject(3, UUID.class), rs.getString(4), rs.getTimestamp(5).toInstant(),
                        rs.getObject(6, Long.class)), customerId);
        return new KycDetail(current, history);
    }

    private KycRecord latest(UUID customerId) {
        return jdbc.query("select id,customer_id,status,document_summary,submitted_by,submitted_at,reviewed_by," 
                        + "reviewed_at,review_reason,expires_at,version from aml_customer_kyc "
                        + "where customer_id=? order by created_at desc,id desc limit 1",
                (rs, row) -> new KycRecord(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                        rs.getString(4), rs.getObject(5, UUID.class), instant(rs.getTimestamp(6)),
                        rs.getObject(7, UUID.class), instant(rs.getTimestamp(8)), rs.getString(9),
                        instant(rs.getTimestamp(10)), rs.getLong(11)), customerId).stream().findFirst().orElse(null);
    }

    private void requireCustomer(UUID customerId, boolean lock) {
        String sql = "select id from aml_customer where id=?" + (lock ? " for update" : "");
        if (jdbc.query(sql, (rs, row) -> rs.getObject(1, UUID.class), customerId).isEmpty()) {
            throw new NoSuchElementException("客户不存在");
        }
    }

    private UUID actorId() {
        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        return jdbc.query("select id from sys_user where username=?", (rs, row) -> rs.getObject(1, UUID.class),
                username).stream().findFirst().orElseThrow(() -> new IllegalStateException("操作用户不存在"));
    }

    private void event(UUID kycId, UUID customerId, String from, String to, UUID actor, String reason, Instant at) {
        jdbc.update("insert into aml_customer_kyc_history(id,kyc_id,customer_id,from_status,to_status,operator_id," 
                        + "reason,occurred_at,data_version) values(?,?,?,?,?,?,?,?,?)",
                UUID.randomUUID(), kycId, customerId, from, to, actor, reason, Timestamp.from(at),
                jdbc.queryForObject("select version from aml_customer_kyc where id=?", Long.class, kycId));
    }

    private static Instant instant(Timestamp timestamp) { return timestamp == null ? null : timestamp.toInstant(); }
}
