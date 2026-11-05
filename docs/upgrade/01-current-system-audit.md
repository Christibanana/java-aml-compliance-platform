# Java AML 当前系统审查报告

审查日期：2026-11-05。范围：仓库源码、Flyway V1–V7、Vue 页面、自动化测试、README/手册/LaTeX/PDF；未修改业务源码、数据库或既有文档，未提交 Git。工作区起始为干净状态，分支 `fix/auth-login-audit`。本报告中的“本轮通过”只指下文实际执行的命令，不继承 2026-10-30 的验收结果。

交付状态提示：本报告保留审查时点的 Docker 不可用、PostgreSQL 测试未通过结论，不代表后续最终状态。随后已实施 `AML-UPG-001`，并在同日另行完成 49/49 后端、3/3 隔离浏览器回归；以 `docs/upgrade/05-regression-test-report.md` 为后续证据，不覆盖本页历史执行记录。

## 1. 总体情况与证据口径

系统是教学/演示用模块化单体，已有虚构客户 KYC、账户、模拟交易、R001–R003 规则、预警升级案件的代码闭环。真实制裁名单、真实 Fineract 联调、正式监管报送及 R004–R008 算法不在已完成范围。仓库目录及约定见 `README.md:1`、`AGENTS.md:1`，历史闭环记录见 `docs/optimization/kyc-closure-report.md:1`。不能把旧截图、Mock 候选、H2 测试或存在数据库表直接等同于本轮 PostgreSQL/浏览器运行成功。

状态定义：**A** 已实现且相应的非 Docker 自动化检查本轮通过；**B** 已实现，但本轮关键 PostgreSQL/浏览器路径未验证（可有局部测试通过）；**C** 部分实现，仍缺该模块的重要业务环节；**D** 仅数据库元数据或页面展示；**E** 未实现。A 也不表示生产可用；每项的运行层次仍以第 5 节为准。

## 2. 实际技术架构

- 后端：`backend/pom.xml:6-39` 使用 Java 21、Spring Boot 3.5.7、Maven 3.9、Web/Security/Data JPA/Validation、JJWT、Drools 10.1.0、springdoc 2.8.13、Commons CSV、JUnit 5/Mockito/Testcontainers。客户、账户、交易部分采用 JPA Repository；规则、预警、案件、KYC、风险和统计大量使用 `JdbcTemplate`，不是独立微服务。
- 持久化：`backend/src/main/resources/application.yml:1-12` 指向 PostgreSQL，Flyway 启用、Hibernate `validate`，JDBC 时区设 UTC。`backend/src/main/resources/db/migration/` 有 V1–V7 共 35 条 `CREATE TABLE`，另有约束、索引和初始角色/规则；金额为 `numeric(19,4)`、事件时间多为 `timestamptz`。本轮未连接 PostgreSQL，因此未复验迁移。
- 安全与异常：`security/SecurityConfig.java:14-20` 配置无状态 JWT、BCrypt(12)、方法级鉴权；`auth/AuthController.java:14-30` 登录；`auth/LoginStateService.java:24-44` 独立事务；`audit/AuditService.java:10-15` 落库；`common/ApiExceptionHandler.java:18-55` 统一部分业务错误。日志未见主动输出明文密码或 JWT；默认演示密钥/口令仍在配置中，见风险节。
- 前端：`frontend/package.json` 为 Vue 3、TypeScript、Vite、Element Plus、Pinia、Vue Router、Axios、ECharts、Playwright。`frontend/src/api/http.ts:2-4` 通过 `/api`、Bearer JWT 通信并统一提示 API 错误；`frontend/src/router/index.ts:2-8` 定义业务路由。路由守卫仅检查本地 token，授权最终依赖后端。
- 部署与测试：`compose.yaml` 提供 PostgreSQL、后端、前端，`compose.e2e.yaml` 是隔离测试库；`backend/Dockerfile` 的镜像打包跳过测试，不能以构建成功替代宿主机测试。`backend/src/test/resources/application-test.yml:1-10` 的一般集成测试使用 H2、关闭 Flyway；只有 `AuthPostgresIntegrationTest` 与 `KycAndRulePostgresIntegrationTest` 用 Testcontainers PostgreSQL/Flyway。`frontend/playwright.config.ts` 和 `frontend/e2e/aml-workflows.spec.ts:54,63,103` 定义 3 条浏览器用例。

```mermaid
flowchart LR
  UI[Vue/Pinia/Element Plus] --> HTTP[Axios /api + JWT]
  HTTP --> SEC[Spring Security + Controller 权限]
  SEC --> BIZ[客户/KYC/账户/交易]
  SEC --> RULE[规则/预警/案件]
  SEC --> AUX[筛查/风险/统计/报表/审计]
  BIZ --> DATA[(PostgreSQL + Flyway V1-V7)]
  RULE --> DATA
  AUX --> DATA
  RULE --> DRL[受控 DRL + Drools KIE]
  AUX --> MOCK[MockScreeningProvider]
  AUX -.显式启用、未实连.-> YENTE[Yente]
  BIZ -.显式启用、未实连.-> FIN[Fineract]
```

模块依赖主线：`customer → account → transaction → rule → alert → casework`；KYC 属于 customer 旁路，**不自动变更**客户风险等级；risk 读取客户/交易/规则/筛查结果；dashboard/report 汇总业务表；audit 被写操作调用。主要入口与调用可由 `AccountService.java:48-67`、`TransactionImportService.java:36-112`、`RuleExecutionService.java:41-98`、`AlertService.java:64-81`、`RiskScoringService.java:28-93` 核对。

## 3. 功能完成度矩阵

下表路径简写：`J/`=`backend/src/main/java/com/example/aml/`，`T/`=`backend/src/test/java/com/example/aml/`，`V/`=`frontend/src/views/`，`M/`=`backend/src/main/resources/db/migration/`。所有 Vue 路由均见 `frontend/src/router/index.ts:2-8`；“本轮测”指 36 项 H2/单测或前端构建，**不是** PostgreSQL/浏览器复验。

| 模块 | 状态 | Java/页面/主 API/表 | 测试、历史与本轮 | 问题及小规模完善方向 |
|---|---|---|---|---|
| 1 登录、认证、权限 | C | `J/auth/AuthController.java:14`、`LoginStateService.java:24`，`J/security/*`、`J/user/UserRepository.java`；`V/LoginView.vue`；`POST /api/auth/login`；`sys_user/role/permission`、关系表、`sys_audit_log` | `T/security/JwtServiceTest` 本轮通过；`T/auth/AuthPostgresIntegrationTest` 历史 4/4，**本轮 4 项环境错误** | 无用户/角色 CRUD、手工解锁；已有 JWT 对锁定/禁用状态未强制失效，优先修复并补测试 |
| 2 客户管理 | A | `J/customer/CustomerController.java:17-32`、`CustomerService.java:23-54`、`CustomerRepository.java`；`V/CustomersView.vue`；`GET/POST/PUT /api/customers`；`aml_customer` | `T/customer/CustomerServiceTest`、`T/CoreWorkflowIntegrationTest` 本轮通过；历史 HTTP/E2E 有记录 | 页面固定首 100 条（`CustomersView.vue:44`）；补分页和失败空态 |
| 3 账户管理 | C | `J/account/AccountController.java:16-31`、`AccountService.java:29-67`、`AccountRepository.java`/`AccountCustomerRepository.java`；`V/AccountsView.vue`；`/api/accounts`、状态接口；`aml_account`、`aml_account_customer` | `T/account/AccountServiceTest`、核心 H2 测试本轮通过；历史浏览器客户到账户有记录 | 创建接口只建一条客户关系（`AccountService.java:48-60`），无后续关联客户 API，联名账户业务未闭环；补关联/解除关联与持份约束 |
| 4 KYC 状态与客户风险 | C | `J/customer/KycController.java:24-37`、`KycService.java:32-105`（JDBC，无专用 Repository）；`V/CustomersView.vue`；`/api/customers/{id}/kyc[/submit|/review]`；`aml_customer_kyc/history`、`aml_customer.risk_level` | `T/customer/KycAndRulePostgresIntegrationTest` 历史通过，**本轮 2 项环境错误**；前端编译通过 | 到期仅查询派生/再次提交时写历史，无提醒、强制双人审核；摘要任意文本却统一标 `SYNTHETIC`，补数据分类/校验与到期提醒 |
| 5 交易流水管理 | C | `J/transaction/TransactionController.java:30-58`、`TransactionService.java`、`TransactionRepository.java`；`V/TransactionsView.vue`；`GET /api/transactions`、导入接口；`aml_transaction`/`aml_transaction_import_batch` | 核心 H2 与导入测试本轮通过；历史真实导入有记录 | 查询有分页但无独立交易详情/人工状态流程；补必要详情、筛选与来源追踪，不应擅改原始流水 |
| 6 CSV 交易导入 | A | `J/transaction/TransactionImportService.java:36-112`、`CsvInput.java:15-27`、`ImportChunkWriter.java:24-48`、批次 Repository；`V/TransactionsView.vue`；`POST /api/transactions/import`；交易及批次表 | `T/transaction/TransactionImportServiceTest` 本轮通过；历史 PostgreSQL/浏览器导入有记录 | Commons CSV 支持 UTF-8/BOM/引号/换行，100 条分块，`source+external_id` 唯一（`M/V1:63-70`）；10 MB 限制、无断点续传；补真实 PG 大批量/并发回归 |
| 7 AML 规则管理 | A | `J/rule/RuleController.java:26-39`、`RuleConfigService.java:31-82`、参数校验（JDBC）；`V/RulesView.vue`；`GET /api/rules`、版本/启停；`aml_rule/version` | `T/rule/RuleParameterValidatorTest`、核心 H2 测试本轮通过；历史 PostgreSQL 版本接口有记录 | 只允许受控参数和 R001–R003；无审批发布、灰度与回退 UI，可按需要补版本审批 |
| 8 R001–R003 执行 | B | `J/rule/RuleExecutionService.java:41-207`、`DroolsRuleEvaluator.java:17-39`、`RuleExecutionStateService.java:20-37`；`V/RulesView.vue`；`POST /api/rules/execute`、executions/hits；`aml_rule_execution/hit/hit_transaction`、`aml_alert*` | `T/rule/DroolsRuleEvaluatorTest`、`RuleExecutionReliabilityTest` 本轮通过（H2）；`T/customer/KycAndRulePostgresIntegrationTest` 与浏览器历史通过，**本轮真实 PG/浏览器未跑** | DRL 真实 `fireAllRules`，Java 负责窗口聚合；R001 仍加载所有历史大额交易（`RuleExecutionService.java:119-136`），优先做分页/增量与等价回归 |
| 9 R004–R008 | D | `M/V1__initial_schema.sql:181-186` 元数据、`M/V4__disable_planned_rules.sql:1-6` 禁用；`V/RulesView.vue` 仅展示；执行器 `SUPPORTED` 排除（`RuleExecutionService.java:19,45-49`） | 无算法测试或本轮运行；参数拒绝有间接测试 | 不是可执行功能；暂不投入，尤其循环转账需图路径和专门验证 |
| 10 预警生成与处理 | A | 生成在 `J/rule/RuleExecutionService.java:195-207`；`J/alert/AlertController.java:31-66`、`AlertService.java:15-81`、`AlertQueryService.java`（JDBC）；`V/AlertsView.vue`；`/api/alerts`、assign/transition/escalate；`aml_alert/transaction/history` | `T/alert/AlertServiceTest`、核心 H2 本轮通过；历史浏览器升级案件有记录 | 状态机存在，但更新前无行锁（`AlertService.java:32-60`）；补并发流转测试和锁/版本检查 |
| 11 案件调查 | A | `J/casework/CaseController.java:40-99`、`CaseService.java:30-83`、`CaseEvidenceService.java:50-150`、`CaseQueryService.java`（JDBC）；`V/CasesView.vue`；`/api/cases`、note/transition/evidence；`aml_case/alert/note/evidence/history` | `T/casework/CaseServiceTest`、`CaseEvidenceServiceTest`、核心 H2 本轮通过；历史 HTTP 验证关闭、浏览器验证打开 | 历史与状态机已落库；复核人不强制独立，文件只核对声明 MIME/扩展名，无内容/病毒扫描，先完善证据安全 |
| 12 名单筛查 | C | `J/screening/ScreeningController.java:35-55`、`ScreeningService.java:31-128`、`ScreeningProvider`、Mock/Yente Provider（JDBC）；`V/ScreeningView.vue`；`/api/screenings`、review/providers；`aml_screening_request/match/review` | `T/screening/*Test` 本轮通过；历史 Mock 闭环和 Yente HTTP stub 通过，真实 Yente 未实连 | Mock 明示 `SIMULATED`（`MockScreeningProvider.java:10-23`）；候选不等于违法结论；暂不把适配器写成真实名单服务 |
| 13 风险评分 | A | `J/risk/RiskScoringController.java:21-46`、`RiskScoringService.java:28-140`（JDBC）；`V/RiskScoresView.vue`；`/api/risk-scores/customers|transactions/...`；客户/交易风险现值及历史表 | 核心 H2 本轮通过；历史 HTTP 评分有记录 | 固定 `*_RULE_V1` 教学模型，因素可解释但无模型审批/校准；别作生产风险决策 |
| 14 统计仪表盘 | A | `J/dashboard/DashboardController.java:16-20`、`DashboardService.java:14-62`（JDBC）；`V/DashboardView.vue`；`GET /api/dashboard`；客户/交易/预警/案件/命中表 | 核心 H2 与前端构建本轮通过；历史浏览器进入页面有记录 | 数字来自 DB，不是硬编码；日趋势分组使用数据库会话时区，与业务上海时区可能错日，补跨时区测试 |
| 15 报表导出 | C | `J/dashboard/ReportController.java:18-25`、`ReportExportService.java:21-86`（JDBC）；`V/DashboardView.vue` 导出，无独立报表页；`GET /api/reports/{type}/csv`；业务表；`aml_report/generation` 仅空结构 | `T/common/CsvCellTest`、核心 H2 本轮通过；历史 CSV HTTP 有记录 | 四类即时 CSV 可用，但报表任务/草稿/审批未实现；RULE_HITS 聚合计数错误（见第 6 节），导出全量内存构造也需限流 |
| 16 审计日志 | B | `J/audit/AuditController.java:22-40`、`AuditService.java:10-15`、`AuditQueryService.java`（JDBC）；`V/AuditView.vue`；`GET /api/audit-logs[/export]`；`sys_audit_log` | 核心 H2 本轮通过；失败登录 PostgreSQL 持久化历史 4/4，**本轮因 Docker 未复验** | 事务内写入失败会报错而非假成功；无防篡改、留存策略与独立审计归档 |

## 4. 主要 API 与数据库结构

API 分组与方法权限以各 Controller 的 `@RequestMapping`/`@PreAuthorize` 为准：`/api/auth/login`；`/api/customers` 与 `/{id}/kyc`；`/api/accounts`；`/api/transactions` 与 `/import`、`/import/amlsim`、`/import/fineract/{id}`；`/api/rules` 与版本/启停/执行/命中；`/api/alerts`；`/api/cases`；`/api/screenings`；`/api/risk-scores`；`/api/dashboard`、`/api/reports/{type}/csv`、`/api/audit-logs`。`docs/api/api-reference.md` 有人工整理清单；本轮未启动服务，**没有**重新抓取 OpenAPI，不能声称现时路径总数或健康状态。

数据库分为权限（`sys_*`）、主体（`aml_customer`/KYC/风险、`aml_account*`）、流水（`aml_transaction*`）、监测（`aml_rule*`、`aml_alert*`）、处置（`aml_case*`）、筛查（`aml_screening*`）和审计/报表（`sys_audit_log`、`aml_report*`）。结构与索引见 `M/V1__initial_schema.sql:3-168`、`M/V3__rule_engine_and_alerts.sql:1-29`、`M/V5__case_investigation.sql:1-18`、`M/V6__screening_and_risk_scoring.sql:1-85`、`M/V7__rule_scope_and_kyc_workflow.sql:1-34`。V7 的 `scope varchar(160)` 和 KYC 历史属于已提交迁移；**本轮未在空 PostgreSQL 重放**，只可引用 2026-10-30 的历史集成结果。`aml_report`/`aml_report_generation` 目前无业务 Service/Controller，不能视为报表生命周期功能。

## 5. 测试与部署的实际执行

| 项目 | 本轮命令/依据 | 实际结果 |
|---|---|
| 环境 | `java -version`、`mvn -version`、`node --version`、`docker version` | 默认 Java **8**，Maven 3.9.16，Node 24.15；项目内 JDK 21 可用；Docker CLI/Compose 可用但 daemon pipe 不存在 |
| 后端完整测试 | `backend/`，显式设置 `.tools/jdk21/jdk-21.0.12.1+1` 为 `JAVA_HOME` 后 `mvn -B test` | **42 tests，0 failures，6 errors，BUILD FAILURE**；4 项认证 PG + 2 项 KYC/默认规则 PG 在 Testcontainers 初始化时报告 `Could not find a valid Docker environment`，未执行业务断言；日志 `backend/target/audit-2026-11-05.log` |
| 不依赖 Docker 的后端测试 | `mvn -B '-Dtest=*,!AuthPostgresIntegrationTest,!KycAndRulePostgresIntegrationTest' test` | **36/36，0 failures/errors/skipped，BUILD SUCCESS**；日志 `backend/target/audit-nondocker-2026-11-05.log`。其中 `CoreWorkflowIntegrationTest` 用 H2 手工 schema，`application-test.yml` 关闭 Flyway；不是 PostgreSQL 迁移验收 |
| 前端类型检查与构建 | `frontend/` 的 `npm run build` | `vue-tsc -b` 与 Vite **通过**，2300 modules；Element/ECharts 产物存在大于 500 kB 的非阻断警告 |
| Compose 静态配置 | `docker compose config --quiet` | **通过**；不等于容器启动或健康检查 |
| PostgreSQL/Flyway、浏览器 3 条、服务健康 | `docker version` 已显示 daemon 不可连接；检查 `T/auth/AuthPostgresIntegrationTest`、`T/customer/KycAndRulePostgresIntegrationTest`、`frontend/e2e/aml-workflows.spec.ts` | **本轮未运行验证**，未接触现有数据库或生产数据；2026-10-30 报告记载 PG 42/42、Edge 3/3，仅作历史证据 |

后端测试执行失败属于环境阻塞，不等于六项业务断言失败；也不能把本轮全量测试写成通过。前端构建验证类型和打包，不验证按钮到后端的真实调用。当前没有可报告的本轮运行截图或服务健康响应。

## 6. 已确认缺陷与潜在风险

**已由源码确认，运行复现/修复仍需后续测试：**

1. **高：锁定/禁用用户的旧 JWT 可能继续获得权限。** `J/security/PlatformUserDetailsService.java:13-17` 返回含 `disabled/accountLocked` 标志的 `UserDetails`，但 `JwtAuthenticationFilter.java:18-21` 直接用它构造已认证 token，未检查 `isEnabled()`/`isAccountNonLocked()`；`SecurityConfig.java:18-20` 只要求 authenticated。现有 `AuthPostgresIntegrationTest.java:80-105` 只测锁定后的**重新登录**，未测旧 JWT 访问受保护 API。此为代码级缺陷判断，尚未在本轮在线服务复现。
2. **中：规则命中 CSV 计数会被多交易关系放大。** `J/dashboard/ReportExportService.java:64-73` 在 `aml_rule_hit` 左连接 `aml_rule_hit_transaction` 后使用 `count(h.id)`；R002/R003 一个命中可关联多笔交易（`RuleExecutionService.java:180-191`），因此导出的“命中数量”按关联行数而非命中 ID 计，需 `count(distinct h.id)` 或先聚合；当前 `CoreWorkflowIntegrationTest.java:106-113` 未覆盖 RULE_HITS 的多交易情形。
3. **中：仪表盘按日预警趋势存在时区错日条件。** `J/dashboard/ReportRange.java:7-17` 用 `Asia/Shanghai` 构造日期边界，`DashboardService.java:33-40` 却用数据库会话的 `cast(created_at as date)` 分组；若 DB 会话时区不是上海，跨日边界的计数会落到不同日期。未见专项跨时区测试。
4. **中：KYC 数据模式声明不由服务端保证。** `J/customer/KycService.java:54-57` 接受任意 500 字摘要并无条件写 `source='SYNTHETIC'`；`KycController.java:17-18` 仅作长度/非空校验。页面警示不能阻止真实敏感信息被填入，故文档不能把所有已存记录保证为合成数据；需要输入治理、最小化和保留策略。

**潜在风险或未完成项，不冒称已发生故障：**

- R001 的 `loadTransactions` 仅按金额阈值与截至时间筛选，结果整体载入内存，`RuleExecutionService.java:119-136,73-85` 还把所有 ID 放入集合；随着历史交易增长有容量风险。R002/R003 **已有时间下界**，不能笼统称三条规则全量扫描。
- `AlertService.java:32-60,64-77` 查询状态后更新未加行锁/乐观版本条件；并发分派、审核、升级可能竞态。数据库对一条预警只能关联一个案件的唯一约束会阻止部分重复写入，但不能代替状态并发测试。
- 规则运行 `state.start()` 在 `try` 外（`RuleExecutionService.java:57-66`）；预检或执行记录插入失败不会生成 FAILED 行。执行中失败由独立事务 `RuleExecutionStateService.java:20-37` 留痕；不能写成“所有失败都有记录”。
- KYC 到期只在读取时派生、下次提交才写 EXPIRED 历史（`KycService.java:42-56,94-99`）；无提醒/强制提交人与审核人分离。`CaseService.java:57-80` 也未强制复核人与提交人分离。案件证据校验依赖扩展名与请求 MIME（`CaseEvidenceService.java:132-145`），没有内容检测或杀毒。
- `ReportExportService.java:25-41,47-85` 一次查全量并拼完整 CSV；大报表可能占用较多内存。`frontend/src/views/CustomersView.vue:44` 固定首 100 条，且列表加载失败主要由全局 toast 提示，没有持久错误面板；`frontend/src/api/http.ts:4` 会弹错误消息，成功提示位于 `await http...` 后，未发现“失败却明确显示成功”的通用路径，但不能替代本轮浏览器验证。
- `backend/src/main/resources/application.yml:4-5,17-19,34-35` 含公开演示用数据库/JWT/Fineract 默认值，`config/DemoDataInitializer.java:7-18` 在 dev profile 建演示账户。它们不是实际秘密，但若误用于共享/正式环境会造成安全风险；需强制环境注入与密钥治理。

## 7. 文档一致性与可保留设计

核对了 `README.md`、`docs/manuals/06-用户权限模块任务手册.md`、`07-客户KYC模块任务手册.md`、`10-规则引擎模块任务手册.md`、`docs/audit/feature-verification-matrix.md`、`documentation-source-map.md`、`docs/api/api-reference.md`，及 `latex/{project-report,user-manual,deployment-manual}/main.tex` 和 `latex/output/` 三份 PDF（28/26/21 页，文本可提取中文、R003、KYC）。规则手册对 R002/R003 的 Java 窗口聚合与 Drools 阈值匹配、版本接口和 R004–R008 规划状态总体符合代码；认证手册把 2026-10-30 PostgreSQL 结果与更早失败记录分开。当前证据映射使用真实 `com/example/aml` 路径，未发现仍生效的 `com/aml/platform` 源码指向。

仍需在下一轮文档维护中纠正/澄清：

1. `docs/audit/feature-verification-matrix.md:31` 把 Docker Compose 部署写成“已实现且验证通过/三容器健康 UP”，但 `docs/optimization/kyc-closure-report.md` 末段明确记载 2026-10-30 后端镜像构建中止、待验证；本轮 daemon 又不可用。历史某次健康通过不能代表当前镜像已验收。
2. `docs/audit/feature-verification-matrix.md:8` 的“只保存合成/脱敏摘要”是演示约束，不是服务端技术保证；`KycService.java:54-57` 无条件标 `SYNTHETIC`。建议改成“演示应只输入合成/脱敏资料；系统未强制识别真实敏感信息”。
3. `README.md:5-12`、`docs/manuals/07-客户KYC模块任务手册.md:19`、三份 LaTeX 的 42/42、3/3 均是 **2026-10-30** 结果；本轮 2026-11-05 的全量后端为 42 项中 6 个环境错误，浏览器未跑。旧数字可保留日期，但不得转写为本轮通过。
4. `docs/audit/feature-verification-matrix.md:9` 对账户客户关系的表述较宽；目前仅能开户时关联一位客户，无后续联名账户关联接口。`docs/api/api-reference.md:82-86` 对现有开户流程的描述较准确。

值得保留：模块化单体和 Flyway 演进；真实 Drools 受控 DRL 而非任意输入执行；CSV 流式解析、分块事务及数据库唯一键；失败登录独立事务与行锁；规则执行状态独立事务；筛查 Mock/真实 Provider 明确标记；KYC、预警、案件与审计历史分离。这些设计分别见 `CsvInput.java:15-27`、`ImportChunkWriter.java:15-47`、`LoginStateService.java:24-44`、`RuleExecutionStateService.java:20-37`、`ScreeningService.java:31-77`、`M/V7__rule_scope_and_kyc_workflow.sql:16-27`。

## 8. 下一阶段建议与简答

优先做**小规模可靠性修复**：先补“锁定/禁用后旧 JWT 访问”回归并修过滤器，再修 RULE_HITS CSV 计数与仪表盘跨时区测试；随后在 Docker 可用的隔离环境复跑 42 项、Flyway V1–V7 和三条浏览器测试。第二步才考虑 R001 增量处理、预警并发状态保护和 KYC 摘要保护/到期提醒。暂不投入 R004–R008 图规则、真实外部系统或监管报送，避免在基础安全与运行验收未闭环时扩大范围。

- **目前能做什么？** 在教学环境维护客户、账户和 KYC，导入模拟交易，运行 R001–R003 并形成预警/案件，查询筛查候选、评分、统计和内部 CSV/审计；其中各层验证范围见矩阵与第 5 节。
- **哪些还不完整？** 用户/角色管理、联名账户后续关联、KYC 到期治理、正式报表任务、真实 Yente/Fineract、R004–R008 和监管报送。
- **什么影响可靠性？** 旧 JWT 的锁定/禁用绕过、规则命中 CSV 计数、趋势时区边界、R001 历史加载及预警并发；本轮 Docker 不可用导致 PostgreSQL/浏览器未复验。
- **适合小升级的是？** 优先修鉴权与两个统计正确性问题，并补对应 PostgreSQL/浏览器测试，再处理数据量与敏感信息治理。
- **暂不值得投入的是？** 大规模微服务拆分、复杂图规则、生产外部名单联调和自动监管报送，当前证据与安全基础尚不支持。
