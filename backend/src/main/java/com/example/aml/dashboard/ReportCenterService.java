package com.example.aml.dashboard;

import com.example.aml.audit.AuditService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

@Service
public class ReportCenterService {
    public enum Type {CUSTOMER_RISK, TRANSACTIONS, ALERTS, CASES, RULE_HITS}
    public record Filter(ReportRange range, String riskLevel, String ruleType, String status) {}
    public record Column(String key, String label) {}
    public record Metric(String name, long value) {}
    public record CurrencyTotal(String currency, long transactions, BigDecimal amount) {}
    public record TrendPoint(String day, long created, long closed) {}
    public record RuleMetric(String code, long hits, long alerts) {}
    public record ReportData(Type type, LocalDate from, LocalDate to, Instant generatedAt,
                             String timeBasis, Map<String, Object> metrics, List<Metric> riskDistribution,
                             List<CurrencyTotal> currencyTotals, List<TrendPoint> trend,
                             List<RuleMetric> ruleHits, List<Column> columns,
                             List<Map<String, Object>> content, long total, int page, int size) {}

    private static final Set<String> RISK_LEVELS = Set.of("LOW", "MEDIUM", "HIGH");
    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public ReportCenterService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc; this.audit = audit;
    }

    public Filter filter(Type type, LocalDate from, LocalDate to, String riskLevel, String ruleType, String status) {
        String risk = normalized(riskLevel), rule = normalized(ruleType), state = normalized(status);
        if (risk != null && !RISK_LEVELS.contains(risk)) throw new IllegalArgumentException("无效风险等级");
        if (rule != null && !rule.matches("[A-Z0-9_]{1,40}")) throw new IllegalArgumentException("无效规则类型");
        if (type == Type.CUSTOMER_RISK && (from != null || to != null)) {
            throw new IllegalArgumentException("客户风险报表是当前快照，不接受历史日期筛选");
        }
        if (rule != null && type != Type.ALERTS && type != Type.RULE_HITS) {
            throw new IllegalArgumentException("此报表不支持规则类型筛选");
        }
        Set<String> states = switch (type) {
            case TRANSACTIONS -> Set.of("COMPLETED", "PENDING", "FAILED", "REVERSED");
            case ALERTS -> Set.of("NEW", "ASSIGNED", "IN_REVIEW", "CLOSED", "ESCALATED");
            case CASES -> Set.of("OPEN", "INVESTIGATING", "PENDING_REVIEW", "CLOSED");
            default -> Set.of();
        };
        if (state != null && !states.contains(state)) throw new IllegalArgumentException("此报表不支持该处理状态");
        return new Filter(type == Type.CUSTOMER_RISK ? null : ReportRange.of(from, to), risk, rule, state);
    }

    public List<String> ruleTypes() {
        return jdbc.query("select distinct rule_type from aml_rule where implementation_status='IMPLEMENTED' "
                + "order by rule_type", (rs, row) -> rs.getString(1));
    }

    public ReportData report(Type type, Filter filter, int page, int size) {
        int safePage = Math.max(0, page), safeSize = Math.min(100, Math.max(1, size));
        QuerySpec spec = spec(type, filter, false);
        long total = count(spec);
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("total", total);
        List<CurrencyTotal> currencyTotals = List.of();
        if (type == Type.TRANSACTIONS) {
            currencyTotals = jdbc.query("select t.currency,count(*) transactions,sum(t.amount) amount "
                            + spec.sql() + " group by t.currency order by t.currency",
                    (rs, row) -> new CurrencyTotal(rs.getString("currency").trim(),
                            rs.getLong("transactions"), rs.getBigDecimal("amount")), spec.args().toArray());
        }
        if (type == Type.ALERTS || type == Type.CASES) {
            QuerySpec closed = spec(type, filter, true);
            metrics.put("closedInPeriod", type == Type.ALERTS
                    ? jdbc.queryForObject("select count(distinct a.id)" + closed.sql(), Long.class,
                            closed.args().toArray()) : count(closed));
            if (type == Type.CASES) {
                BigDecimal hours = jdbc.queryForObject("select round(avg(extract(epoch from (c.closed_at - "
                                + "(select min(ch.occurred_at) from aml_case_history ch where ch.case_id=c.id "
                                + "and ch.to_status='INVESTIGATING')))/3600)::numeric,2) " + closed.sql(),
                        BigDecimal.class, closed.args().toArray());
                metrics.put("averageInvestigationHours", hours);
            }
        }
        if (type == Type.RULE_HITS) {
            metrics.put("generatedAlerts", jdbc.queryForObject("select count(a.id) " + spec.sql(),
                    Long.class, spec.args().toArray()));
        }
        List<Metric> riskDistribution = jdbc.query("select coalesce(" + riskExpression(type)
                        + ",'UNSCORED') name,count(*) value " + spec.sql()
                        + " group by coalesce(" + riskExpression(type) + ",'UNSCORED') order by name",
                (rs, row) -> new Metric(rs.getString("name"), rs.getLong("value")), spec.args().toArray());
        List<RuleMetric> ruleHits = type == Type.RULE_HITS ? jdbc.query(
                "select r.code,count(h.id) hits,count(a.id) alerts " + spec.sql() + " group by r.code order by r.code",
                (rs, row) -> new RuleMetric(rs.getString("code"), rs.getLong("hits"), rs.getLong("alerts")),
                spec.args().toArray()) : List.of();
        List<TrendPoint> trend = trend(type, filter, spec);
        return new ReportData(type, filter.range() == null ? null : filter.range().from(),
                filter.range() == null ? null : filter.range().to(), Instant.now(), timeBasis(type),
                metrics, riskDistribution, currencyTotals, trend, ruleHits, columns(type),
                rows(type, spec, safeSize, (long) safePage * safeSize), total, safePage, safeSize);
    }

    public ReportExportService.ExportedReport export(Type type, Filter filter) {
        QuerySpec spec = spec(type, filter, false);
        ReportExportService.requireWithinLimit(count(spec));
        List<Map<String, Object>> content = rows(type, spec, ReportExportService.MAX_EXPORT_ROWS + 1, 0);
        ReportExportService.requireWithinLimit(content.size());
        List<Column> columns = columns(type);
        StringBuilder csv = new StringBuilder("\uFEFF");
        ReportExportService.row(csv, columns.stream().map(Column::label).toArray());
        for (Map<String, Object> item : content) {
            ReportExportService.row(csv, columns.stream().map(column -> item.get(column.key())).toArray());
        }
        audit.record("EXPORT", "REPORT", type, "SUCCESS",
                Map.of("type", type.name(), "rows", content.size(), "riskLevel",
                        filter.riskLevel() == null ? "" : filter.riskLevel(), "ruleType",
                        filter.ruleType() == null ? "" : filter.ruleType(), "status",
                        filter.status() == null ? "" : filter.status()));
        String period = filter.range() == null ? "current" : filter.range().from() + "-" + filter.range().to();
        return new ReportExportService.ExportedReport("aml-center-" + type.name().toLowerCase(Locale.ROOT)
                + "-" + period + ".csv", csv.toString().getBytes(StandardCharsets.UTF_8), content.size());
    }

    private List<TrendPoint> trend(Type type, Filter filter, QuerySpec createdSpec) {
        if (type == Type.CUSTOMER_RISK) return List.of();
        String time = timeColumn(type, false);
        Map<String, long[]> values = new TreeMap<>();
        jdbc.query("select to_char((" + time + " at time zone 'Asia/Shanghai')::date,'YYYY-MM-DD') report_day,"
                        + "count(*) value " + createdSpec.sql() + " group by report_day order by report_day",
                (RowCallbackHandler) rs -> values.computeIfAbsent(rs.getString("report_day"), ignored -> new long[2])[0] = rs.getLong("value"),
                createdSpec.args().toArray());
        if (type == Type.ALERTS || type == Type.CASES) {
            QuerySpec closedSpec = spec(type, filter, true);
            String closedTime = timeColumn(type, true);
            jdbc.query("select to_char((" + closedTime + " at time zone 'Asia/Shanghai')::date,'YYYY-MM-DD') report_day,"
                            + (type == Type.ALERTS ? "count(distinct a.id)" : "count(*)")
                            + " value " + closedSpec.sql() + " group by report_day order by report_day",
                    (RowCallbackHandler) rs -> values.computeIfAbsent(rs.getString("report_day"), ignored -> new long[2])[1] = rs.getLong("value"),
                    closedSpec.args().toArray());
        }
        return values.entrySet().stream().map(item -> new TrendPoint(item.getKey(),
                item.getValue()[0], item.getValue()[1])).toList();
    }

    private QuerySpec spec(Type type, Filter filter, boolean closed) {
        String from = switch (type) {
            case CUSTOMER_RISK -> " from aml_customer c left join aml_customer_risk cr on cr.customer_id=c.id";
            case TRANSACTIONS -> " from aml_transaction t left join aml_transaction_risk tr on tr.transaction_id=t.id";
            case ALERTS -> " from aml_alert a join aml_rule_hit h on h.id=a.rule_hit_id "
                    + "join aml_rule r on r.id=h.rule_id left join aml_customer c on c.id=a.customer_id"
                    + (closed ? " join aml_alert_history ah on ah.alert_id=a.id and ah.to_status='CLOSED'" : "");
            case CASES -> " from aml_case c left join sys_user u on u.id=c.investigator_id";
            case RULE_HITS -> " from aml_rule_hit h join aml_rule r on r.id=h.rule_id "
                    + "left join aml_alert a on a.rule_hit_id=h.id";
        };
        StringBuilder sql = new StringBuilder(from).append(" where 1=1");
        List<Object> args = new ArrayList<>();
        if (filter.range() != null) {
            sql.append(" and ").append(timeColumn(type, closed)).append(">=? and ")
                    .append(timeColumn(type, closed)).append("<?");
            args.add(Timestamp.from(filter.range().startInclusive()));
            args.add(Timestamp.from(filter.range().endExclusive()));
        }
        if (closed && type == Type.CASES) sql.append(" and c.status='CLOSED'");
        if (filter.riskLevel() != null) {
            sql.append(" and ").append(riskExpression(type)).append("=?"); args.add(filter.riskLevel());
        }
        if (filter.ruleType() != null) { sql.append(" and r.rule_type=?"); args.add(filter.ruleType()); }
        if (filter.status() != null) {
            String statusColumn = switch (type) {
                case TRANSACTIONS -> "t.status";
                case ALERTS -> "a.status";
                case CASES -> "c.status";
                default -> throw new IllegalArgumentException("不支持状态筛选");
            };
            sql.append(" and ").append(statusColumn).append("=?"); args.add(filter.status());
        }
        return new QuerySpec(sql.toString(), args);
    }

    private List<Map<String, Object>> rows(Type type, QuerySpec spec, int size, long offset) {
        String select = switch (type) {
            case CUSTOMER_RISK -> "select c.customer_no \"customerNo\",c.full_name \"customerName\","
                    + "c.status,coalesce(cr.risk_level,c.risk_level) \"riskLevel\",cr.score,"
                    + "cr.model_version \"modelVersion\"";
            case TRANSACTIONS -> "select t.external_id \"transactionNo\",t.amount,t.currency,"
                    + "t.status,t.transaction_time \"transactionTime\",tr.risk_level \"riskLevel\"";
            case ALERTS -> "select a.alert_no \"alertNo\",a.risk_level \"riskLevel\",a.status,"
                    + "r.code \"ruleCode\",r.rule_type \"ruleType\",a.summary,a.created_at \"createdAt\","
                    + "(select min(ah.occurred_at) from aml_alert_history ah where ah.alert_id=a.id "
                    + "and ah.to_status='CLOSED') \"closedAt\"";
            case CASES -> "select c.case_no \"caseNo\",c.title,c.priority,c.status,"
                    + "u.username \"investigator\",c.created_at \"createdAt\","
                    + "(select min(ch.occurred_at) from aml_case_history ch where ch.case_id=c.id "
                    + "and ch.to_status='INVESTIGATING') \"startedAt\",c.closed_at \"closedAt\"";
            case RULE_HITS -> "select h.hit_key \"hitKey\",r.code \"ruleCode\","
                    + "r.rule_type \"ruleType\",r.severity \"riskLevel\","
                    + "a.alert_no \"alertNo\",h.created_at \"createdAt\"";
        };
        String order = switch (type) {
            case CUSTOMER_RISK -> "c.customer_no";
            case TRANSACTIONS -> "t.transaction_time desc,t.id";
            case ALERTS -> "a.created_at desc,a.id";
            case CASES -> "c.created_at desc,c.id";
            case RULE_HITS -> "h.created_at desc,h.id";
        };
        List<Object> args = new ArrayList<>(spec.args());
        args.add(size); args.add(offset);
        return jdbc.query(select + spec.sql() + " order by " + order + " limit ? offset ?", (rs, row) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            var metadata = rs.getMetaData();
            for (int index = 1; index <= metadata.getColumnCount(); index++) {
                Object value = rs.getObject(index);
                item.put(metadata.getColumnLabel(index), value instanceof Timestamp stamp ? stamp.toInstant() : value);
            }
            return item;
        }, args.toArray());
    }

    private long count(QuerySpec spec) {
        Long value = jdbc.queryForObject("select count(*)" + spec.sql(), Long.class, spec.args().toArray());
        return value == null ? 0 : value;
    }

    private static String riskExpression(Type type) {
        return switch (type) {
            case CUSTOMER_RISK -> "coalesce(cr.risk_level,c.risk_level)";
            case TRANSACTIONS -> "tr.risk_level";
            case ALERTS -> "a.risk_level";
            case CASES -> "c.priority";
            case RULE_HITS -> "r.severity";
        };
    }

    private static String timeColumn(Type type, boolean closed) {
        return switch (type) {
            case CUSTOMER_RISK -> throw new IllegalArgumentException("当前风险快照没有时间序列");
            case TRANSACTIONS -> "t.transaction_time";
            case ALERTS -> closed ? "ah.occurred_at" : "a.created_at";
            case CASES -> closed ? "c.closed_at" : "c.created_at";
            case RULE_HITS -> "h.created_at";
        };
    }

    private static String timeBasis(Type type) {
        return switch (type) {
            case CUSTOMER_RISK -> "当前客户风险快照；不代表历史分布";
            case TRANSACTIONS -> "交易发生时间；金额按币种分别汇总";
            case ALERTS -> "新增按创建时间；关闭按真实关闭历史时间；两者不是同一批预警的完成率";
            case CASES -> "新增按创建时间；关闭按完成时间；平均调查时长仅含有真实调查开始与关闭时间的已完成案件";
            case RULE_HITS -> "规则命中创建时间；命中数与其生成的预警数分别统计";
        };
    }

    private static List<Column> columns(Type type) {
        return switch (type) {
            case CUSTOMER_RISK -> List.of(new Column("customerNo", "客户编号"), new Column("customerName", "客户名称"),
                    new Column("status", "客户状态"), new Column("riskLevel", "当前风险等级"),
                    new Column("score", "当前评分"), new Column("modelVersion", "模型版本"));
            case TRANSACTIONS -> List.of(new Column("transactionNo", "交易编号"), new Column("amount", "金额"),
                    new Column("currency", "币种"), new Column("status", "状态"),
                    new Column("transactionTime", "交易时间"), new Column("riskLevel", "交易风险等级"));
            case ALERTS -> List.of(new Column("alertNo", "预警编号"), new Column("riskLevel", "风险等级"),
                    new Column("status", "状态"), new Column("ruleCode", "规则编码"),
                    new Column("ruleType", "规则类型"), new Column("summary", "摘要"),
                    new Column("createdAt", "创建时间"), new Column("closedAt", "关闭时间"));
            case CASES -> List.of(new Column("caseNo", "案件编号"), new Column("title", "标题"),
                    new Column("priority", "优先级"), new Column("status", "状态"),
                    new Column("investigator", "调查员"), new Column("createdAt", "创建时间"),
                    new Column("startedAt", "调查开始时间"), new Column("closedAt", "完成时间"));
            case RULE_HITS -> List.of(new Column("hitKey", "命中键"), new Column("ruleCode", "规则编码"),
                    new Column("ruleType", "规则类型"), new Column("riskLevel", "风险等级"),
                    new Column("alertNo", "生成预警编号"), new Column("createdAt", "命中时间"));
        };
    }

    private static String normalized(String value) {
        return value == null || value.isBlank() ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    private record QuerySpec(String sql, List<Object> args) {}
}
