# v1.2 版本基线（AML-UP-001）

日期：2026-11-29；基线分支 `fix/auth-login-audit`，提交 `944e6b9`。本文件是课程演示系统的增量升级基线，不代表 v1.2 已发布。开始时 `git status --short --branch` 干净；`main..HEAD` 含 `05844af`（CSV/规则可靠性）、`cab3fa6`/`09feec4`（登录审计）、`8f9db7e`（旧 JWT 账号状态）和 `944e6b9`（交付文档）。未执行 fetch、合并、变基或推送。

## 真实结构与已完成能力

Java 21、Spring Boot 3.5.7、Maven、PostgreSQL/Flyway V1–V7、Spring Security/JWT、Drools；Vue 3/TypeScript/Vite/Element Plus。核心模块及证据：`backend/src/main/java/com/example/aml/{auth,security,customer,account,transaction,rule,alert,casework,screening,risk,dashboard,audit}/`，`frontend/src/views/`，`backend/src/main/resources/db/migration/`。历史完整验收见 `docs/upgrade/05-regression-test-report.md`（2026-11-05，49/49 后端、3/3 浏览器）；它不替代本轮结果。

| 检查项 | 本轮分类 | 代码/测试证据及边界 |
|---|---|---|
| 登录失败计数、五次锁定、到期解锁、失败审计 | 已修复且本轮测试通过 | `auth/LoginStateService.java`、`AuthPostgresIntegrationTest.java`；真实 PostgreSQL 纳入 49/49。无管理员手工解锁。 |
| 旧 JWT 对锁定/禁用账号失效 | 已修复且本轮测试通过 | `security/JwtAuthenticationFilter.java`、`JwtAuthenticationFilterTest.java`、`AuthPostgresIntegrationTest.java`；无全局令牌撤销。 |
| CSV 引号/换行/BOM、分块、重复检测 | 已修复且本轮测试通过 | `transaction/TransactionImportService.java`、`TransactionImportServiceTest.java`、`CoreWorkflowIntegrationTest.java`。 |
| R001–R003、时间窗口、重复执行、失败记录 | 已修复且本轮测试通过 | `rule/RuleExecutionService.java`、`RuleExecutionStateService.java`、`RuleExecutionReliabilityTest.java`、`KycAndRulePostgresIntegrationTest.java`；Flyway V7 的 scope 扩容仍有效。 |
| 预警去重、状态流转与案件历史 | 已修复且本轮测试通过（自动化范围） | `rule/RuleExecutionService.java`、`alert/AlertService.java`、`casework/CaseService.java` 及核心/服务测试；并发预警流转未专项验证。 |
| KYC 提交、人工审核、到期复核 | 已修复且本轮测试通过（现有流程） | `customer/KycController.java`、`KycService.java`、Flyway V7、`KycAndRulePostgresIntegrationTest.java`；无自动提醒、强制双人复核。 |
| 前端类型检查/构建 | 本轮测试通过 | `frontend/package.json` 的 `vue-tsc -b && vite build` 成功；大 chunk 警告仍在。 |
| 三条浏览器 E2E | 已修复且本轮测试通过 | 首次因固定 `55432` 被宿主保留而未启动浏览器；测试端口改为可配置、默认 `56432` 后独立 PostgreSQL/Edge 三条 **3/3 通过**。 |
| R004–R008、自动周期执行、用户角色维护页面 | 尚未修复/未实现 | 规划规则由 V4 禁用；当前无对应完整接口与页面。与已实现 R001–R003、RBAC 基础模型区别对待。 |

## 本轮环境与结果

Windows 11，项目内 JDK 21、Maven 3.9.16、Node/npm、Docker Server 29.8.2。受限执行环境内 `docker version` 最初无 daemon；`docker desktop start` 后可用。运行 `mvn.cmd -B -f backend/pom.xml test`（显式本机 Maven 仓库、`DOCKER_HOST=npipe:////./pipe/dockerDesktopLinuxEngine`、`TESTCONTAINERS_RYUK_DISABLED=true`）**49/49 通过、0 失败/错误/跳过**，含两类真实 PostgreSQL 集成测试和 Flyway 空库 V1–V7。此前排除 PostgreSQL 的 `clean test` 在受限环境出现 JUnit 临时目录 `AccessDeniedException`（41 项，0 断言失败、1 环境错误）；在受控环境外同命令 **41/41 通过**。`npm.cmd run build` 最初因 Vite 读取配置被拒，受控环境外重跑通过。

E2E 命令为 `scripts/run-frontend-e2e.ps1 -JavaHome <项目内 JDK 21>`；首轮 Docker 报 `ports are not available`，`netsh interface ipv4 show excludedportrange protocol=tcp` 显示 `55346–55445`，包含旧固定端口 `55432`。仅修改 `compose.e2e.yaml`、测试脚本和 Playwright 配置，让隔离库端口可配置、默认 `56432`；未改生产数据库或宿主保留规则。重跑三条 Edge/Playwright 用例 **3/3 通过**。详细执行记录见 `05-test-results.md`。

## 仍需处理

已确认数据正确性问题：`dashboard/ReportExportService.java:64-67` 在 `aml_rule_hit_transaction` 左连接后用 `count(h.id)`，一个规则命中关联多笔交易时会放大 RULE_HITS CSV 命中数；原 `docs/upgrade/04-implementation-tasks.md` 的 `AML-UPG-002` 已指出，当前未修复。其余风险：预警并发流转未专项测试；不同宿主可能仍需选用其他空闲 E2E 端口；真实 Yente/Fineract、旧库原位迁移和生产安全验收未执行。没有证据表明首轮端口冲突源自业务代码回归。

**基线结论：** 后端 49/49、前端构建、隔离浏览器 3/3 均在本轮通过；不等同真实外部服务或生产验收。`RULE_HITS` 计数修复是下一项优先的真实正确性缺陷。AML-UP-002 不再重复建设已实现的 KYC 小流程，只考虑到期提醒/复核约束等明确缺口；进入实现前先完成对应需求与隔离测试设计。
