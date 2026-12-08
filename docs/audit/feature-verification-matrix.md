# 功能核验矩阵

状态严格使用：已实现且验证通过、已实现但未验证、部分实现、仅有设计或占位、未实现。历史 2026-10-30、2026-11-05 的结果保留原日期；2026-11-29 的 AML-UP-001 基线、AML-UP-002 与 AML-UP-003 增量分别见 `docs/upgrade/v1.2/05-test-results.md` 和对应任务结果报告，不能互相替代。

| 功能/描述 | 后端源码 | 前端源码 | 数据库表 | API | 测试代码 | 状态 | 运行验证 | 问题 |
|---|---|---|---|---|---|---|---|---|
| JWT 登录与 RBAC：BCrypt、JWT、方法权限及旧令牌状态校验 | `auth/`、`security/JwtAuthenticationFilter`、`user/` | `LoginView.vue`、`stores/auth.ts`、`AppLayout.vue` | `sys_user/role/permission` 及连接表 | `POST /auth/login`、受保护的 `GET /customers` | `JwtServiceTest`、`JwtAuthenticationFilterTest`、`CoreWorkflowIntegrationTest`、`AuthPostgresIntegrationTest` | 已实现且验证通过 | 2026-11-05 PostgreSQL 认证 6/6，覆盖旧令牌锁定/禁用后的 401；完整后端 49/49，隔离浏览器首轮 1/3、重跑 3/3 | 此行保留该日历史口径；2026-11-30 的管理增量见下行 |
| 用户/角色管理、个人改密与账号安全 | `user/UserAdministrationController`、`UserAdministrationService`、`security/JwtService` | `UsersView.vue`、`ProfileView.vue` | `sys_user`、`sys_role`、`sys_user_role`、`sys_role_permission`、`sys_audit_log` | `/users/**`、`GET /roles` | `UserAdministrationPostgresIntegrationTest`、`AuthDtoRedactionTest`、`UserDtoRedactionTest`、浏览器 `user-administration.spec.ts` | 已实现且历史验证通过，本轮 PG 环境阻塞 | 2026-11-30：PostgreSQL 3/3、完整后端 57/57、隔离浏览器最终 4/4；2026-12-08 PG 未运行 | 动态权限编辑器与全局 JWT 黑名单未实现；相关改动现已纳入 WIP 快照，仍非独立任务提交 |
| 客户管理：查询、新增、编辑、停用 | `customer/*` | `CustomersView.vue` | `aml_customer` | `/customers/**` | `CustomerServiceTest`、核心集成/E2E | 已实现且验证通过 | 单测、MockMvc、真实 HTTP | 无物理删除是设计；页面固定取最多 100 条，未做完整分页 UI |
| KYC 草稿、提交、审核、退回、主动复核与关键资料变更重审 | `customer/KycController`、`KycQueueController`、`KycService`、`CustomerService` | `CustomersView.vue` KYC 弹窗及待审入口 | `aml_customer_kyc`、`aml_customer_kyc_history`（V7、V8） | `GET/PUT /customers/{id}/kyc`、`history`、`submit`、`review`、`reassessment`、`GET /kyc/pending` | `KycAndRulePostgresIntegrationTest`、浏览器第 2/3 条 | 已实现且验证通过 | 2026-11-29：PostgreSQL 草稿版本、权限、非法/并发审核、历史、资料变更重审；Edge/Playwright 三条流程通过 | 无自动提醒或强制双人分离；不自动重算客户风险等级；只保存合成/脱敏摘要 |
| 账户及客户关系：开户、筛选、冻结/关闭 | `account/*` | `AccountsView.vue` | `aml_account`、`aml_account_customer` | `/accounts/**` | `AccountServiceTest`、核心集成/E2E | 已实现且验证通过 | 单测、MockMvc、真实 HTTP | 页面固定取最多 100 条 |
| 平台 CSV 交易导入：批次、校验、去重 | `transaction/TransactionImportService` 等 | `TransactionsView.vue` | `aml_transaction_import_batch`、`aml_transaction` | `/transactions/import`、查询、模板 | `TransactionImportServiceTest`、核心集成/E2E | 已实现且验证通过 | Commons CSV 支持字段内换行与引号；100 条有效记录分块；重复导入测试通过 | 10 MB 上限、无断点续传，跨块非整批原子性 |
| IBM AMLSim 交易 CSV | `AmlSimImportService` | `TransactionsView.vue` | 同交易表，source=`AMLSIM` | `/transactions/import/amlsim`、模板 | `AmlSimImportServiceTest`、核心集成 | 已实现且验证通过 | 本次真实端点返回 duplicates=1 | 只支持默认交易列；不导入图、账户和 SAR 结构 |
| Apache Fineract 储蓄流水 | `integration/fineract/*` | `TransactionsView.vue` | 同交易表，source=`FINERACT` | `/transactions/import/fineract/{id}`、状态 | 两个 Fineract 测试类 | 已实现但未验证 | 本地 stub 契约通过；运行状态 `available=false` | 没有真实 Fineract；无客户/贷款/增量同步；远程调用处在数据库事务中 |
| 规则配置与版本 | `rule/RuleConfigService`、参数校验 | `RulesView.vue` | `aml_rule`、`aml_rule_version` | `/rules`、版本、状态 | `RuleParameterValidatorTest`、核心集成 | 已实现且验证通过 | 版本创建、非法参数、启停约束通过 | 仅 R001–R003 参数白名单；无审批发布流程 |
| R001 单笔大额 | `RuleExecutionService`、`DroolsRuleEvaluator` | `RulesView.vue` | 执行、命中及交易关系表 | `/rules/execute`、hits/executions | Drools、`KycAndRulePostgresIntegrationTest`、浏览器 E2E | 已实现且验证通过 | 默认三规则联合执行通过；R001 命中与预警、重复执行幂等 | 阈值为教学配置 |
| R002 短时高频 | 同上 | `RulesView.vue` | 同上 | 同上 | Drools/核心集成/PostgreSQL | 已实现且验证通过 | 默认联合执行 API 与浏览器路径通过；窗口边界由既有测试验证 | 当前以账户+客户窗口聚合，无流式调度器 |
| R003 窗口累计金额 | 同上 | `RulesView.vue` | 同上 | 同上 | Drools/核心集成/PostgreSQL | 已实现且验证通过 | 默认联合执行 API 与浏览器路径通过；窗口边界由既有测试验证 | 当前为批量手工执行 |
| 定时自动规则检测（AML-UP-008） | 无调度服务或 `@Scheduled` | 无调度操作；现有执行记录表只展示手动执行 | 无调度进度/锁结构；`aml_rule_execution` 仅记录单次规则运行 | 无自动调度 API；保留 `/rules/execute` 手动入口 | 无调度专项测试 | 未实现 | 2026-11-30 完整后端 61 项中 16 项因 Docker 不可用报环境错误；非 PG 45/45，浏览器 0/5 实际执行 | 迟到交易补偿、窗口重叠去重和可靠互斥尚未设计完成，不能把手动检测视为自动检测 |
| R004–R008 高风险/新户/行为/图规则 | 仅迁移元数据；执行器明确拒绝 | 规则页可展示规划项 | `aml_rule/version` | 查询可见，不能启用/执行 | 参数拒绝有间接覆盖 | 仅有设计或占位 | 运行库确认 `PLANNED/disabled` | 算法未实现，尤其循环转账/图关系 |
| 预警查询、分派、审核及规则命中证据 | `alert/*`、`rule/RuleExecutionService` | `AlertsView.vue` | `aml_alert`、`aml_rule_hit`（V9 证据快照）、交易关系、历史 | `GET /alerts/{id}` 等 | `AlertServiceTest`、`KycAndRulePostgresIntegrationTest`、浏览器 E2E | 已实现且验证通过 | 2026-11-29 PostgreSQL 验证 R001–R003 指标、历史参数不变、幂等、权限及旧证据缺失降级 | 无 SLA、批量处置或通知；V9 前历史证据不能补造 |
| 案件升级、分派、笔记、状态机、关闭 | `casework/CaseService/QueryService` | `CasesView.vue` | `aml_case`、alert/note/history | `/cases/**`、alert escalate | `CaseServiceTest`、核心集成/E2E | 已实现且验证通过 | 本轮浏览器用例升级并打开案件；历史 HTTP E2E 验证关闭 | 一条预警最多一个案件；无手工多预警并案 |
| 证据文件：上传、下载、哈希、逻辑移除 | `CaseEvidenceService` | `CasesView.vue` | `aml_case_evidence` + 证据卷 | case evidence API | `CaseEvidenceServiceTest`、核心集成/E2E | 已实现且验证通过 | 类型/哈希/下载/移除和真实上传通过 | 无病毒扫描、对象存储、内容预览 |
| Mock 名单筛查与人工复核 | `screening/Mock*`、`ScreeningService` | `ScreeningView.vue` | screening 三表 | `/screenings/**` | Mock/Service/核心集成/E2E | 已实现且验证通过 | 本次 E2E 标记 `SIMULATED` 并复核 | 仅合成候选，不是制裁名单 |
| Yente/OpenSanctions 筛查 | `YenteScreeningProvider` | `ScreeningView.vue` | screening 三表 | 同筛查 API | `YenteScreeningProviderTest` | 已实现但未验证 | 本地 HTTP stub 契约通过；运行状态不可用 | 未连接真实服务或数据集，不能写“实连成功” |
| 客户风险评分与历史 | `risk/RiskScoringService` | `RiskScoresView.vue` | customer risk/current/history | `/risk-scores/customers/**` | 核心集成/E2E | 已实现且验证通过 | 本次评分 MEDIUM | 固定教学模型 V1；缺独立单元边界测试和模型管理 |
| 交易风险评分与历史 | 同上 | `RiskScoresView.vue` | transaction risk/current/history | `/risk-scores/transactions/**` | 核心集成/E2E | 已实现且验证通过 | 本次评分 HIGH | 页面要求手填 UUID；固定模型 V1 |
| AML 统计仪表盘 | `dashboard/DashboardService` | `DashboardView.vue` | 客户、交易、预警、案件、命中等 | `GET /dashboard` | 核心集成/E2E | 已实现且验证通过 | API、前端构建及浏览器登录进入仪表盘通过 | 按日趋势可能受 DB 会话时区影响；未做跨浏览器视觉验证 |
| 兼容旧即时 CSV 报表 | `ReportExportService`、`CsvCell` | 仪表盘导出 | 实时查询业务表 | `/reports/{type}/csv` | 核心集成、`CsvCellTest`；新 PG 专项检查 R001 去重 | 已实现且验证通过（旧接口） | 2026-11-30 专项 PostgreSQL 曾验证多交易命中去重；新代码随后小幅改动未重新做完整 PG 验收 | 旧接口仍为四类内部 CSV，不是监管报文 |
| 独立五类统计报表中心 | `dashboard/ReportCenterController`、`ReportCenterService` | `ReportsView.vue`、`/reports` | 客户风险、交易、预警/历史、案件/历史、规则命中、审计 | `/reports/center/**` | `ReportCenterPostgresIntegrationTest` 2 项、`ReportCenterFilterTest` 2 项、前端构建；新增浏览器用例未运行 | 已实现但最终端到端未验证 | PostgreSQL 专项先前 2/2、非 PG 45/45；最终关闭历史去重 SQL 未重跑，Docker 无响应 | 客户风险是当前快照；CSV 最多 5000 行；无监管报送或报表任务生命周期 |
| 报表任务/产物生命周期 | 无业务 Service/Controller | 无任务/产物管理页（统计中心不等于报表任务） | `aml_report`、`aml_report_generation` | 无 | 无 | 仅有设计或占位 | 未运行 | 两表没有实际调用 |
| 审计查询与导出 | `audit/*` | `AuditView.vue` | `sys_audit_log` | `/audit-logs/**` | 核心集成/E2E、`AuthPostgresIntegrationTest` | 已实现且验证通过 | 失败登录审计真实 PostgreSQL 持久化；查询、权限、CSV 既有测试通过 | 无防篡改存储/签名 |
| 前端 SPA 与权限导航 | 后端权限为最终边界 | router/store/layout、业务页面及 KYC 弹窗 | 无 | 调用上述 API | `frontend/e2e/aml-workflows.spec.ts` | 已实现且验证通过 | vue-tsc/Vite 构建、Edge/Playwright 三条隔离浏览器用例通过 | 路由守卫只看 token，细粒度仍依赖后端权限；未测其他浏览器 |
| Docker Compose 部署 | Dockerfile、配置 | Nginx | PostgreSQL + 两命名卷 | 健康/OpenAPI | Compose、迁移、E2E | 已实现且验证通过 | 三容器运行、健康 UP | backend/frontend 无 Compose healthcheck；配置是开发演示级 |

## 总体判定

2026-10-30 核心教学闭环由真实 PostgreSQL 与浏览器复验：虚构客户 KYC 审核→账户→交易→默认 R001–R003 联合执行→R001 预警→升级案件。案件关闭由既有 HTTP 集成测试覆盖；浏览器只验证案件打开，不冒称其关闭。2026-11-30 已增量验收用户/角色管理。真实名单/核心银行实连、高级规则及正式监管报表仍未完成。

2026-12-08 当前提交 `e8a5530` 复核：上述“已验证”列保留历史日期，不代表本轮通过。本轮全量后端 61 项中 16 项 Testcontainers 因 Docker 不可用报环境错误；非 PG 45/45、前端类型检查及构建通过；浏览器 5 项仅列出，实际执行 0 项。当前工作台、用户管理和报表代码在 WIP 快照提交中；V10 空库迁移、报表最终 SQL 和真实页面操作本轮均未验证。新旧截图时间见 `screenshot-evidence-index.md`。
