# v1.2 增量升级计划

本文件为计划，不代表任务已实施。以 `01-baseline.md` 和当前源码为准，保留模块化单体、既有 API 语义、Flyway 历史迁移；不引入微服务或消息队列。优先级先安全/数据正确性，再业务解释与操作体验。每项独立提交，新增功能须有后端、必要页面及测试。

| 任务 | 当前实现与实际缺口 | 代码位置及预计改动 | 迁移/API/前端 | 依赖、风险与回滚 |
|---|---|---|---|---|
| AML-UP-001 基线 | 已有认证、CSV、规则、KYC 闭环；旧固定 E2E 端口冲突已修复 | 既有测试与 `scripts/run-frontend-e2e.ps1`、`compose.e2e.yaml`、`frontend/playwright.config.ts` | 无业务迁移/API/页面；仅测试端口可配置 | 独立；仅影响隔离测试。回滚测试配置将重现端口阻塞，不动业务数据。 |
| AML-UP-002 KYC 客户审核深化 | `KycService` 已实现提交、审核、退回、到期再审；缺到期提醒/复核职责约束 | `customer/KycService.java`、`KycController.java`、`CustomersView.vue`；先确定是否需要主动提醒而非再造审核接口 | 可能需新 Flyway 提醒状态；如新增只读到期列表 API，需权限和页面 | 依赖完整 E2E 基线；涉及提醒时区/重复发送风险。回滚禁用提醒，保留 KYC 历史。 |
| AML-UP-003 预警命中解释 | `AlertQueryService` 已返回 `hit_key`/`explanation`、规则版本和关联交易；缺更清晰的参与交易/阈值解释展示 | `alert/AlertQueryService.java`、`AlertsView.vue`、必要时 `RuleExecutionService.java` | 优先无迁移、复用详情 API；若字段不足再加兼容 DTO | 依赖 001；风险是误把规则候选当违法结论。回滚前端展示，不删命中记录。 |
| AML-UP-004 预警与案件工作台 | 列表、分派、状态机、案件笔记/证据已有；并发处理和筛选体验不足 | `AlertService.java`、`CaseService.java`、`AlertsView.vue`、`CasesView.vue` | 优先现有 API；必要时分页筛选；迁移只用新版本 | 依赖 003 的解释口径；并发锁风险。回滚 UI 与服务改动，保留历史。 |
| AML-UP-005 用户与角色管理 | 已有 `sys_user/role/permission`、JWT/RBAC，缺维护 API/UI | `user/`、`security/`、新增受控 Controller、Vue 用户/角色页 | 需要新增 API/UI；表可复用，必要约束用新 Flyway | 依赖权限矩阵；高安全风险。回滚禁用管理 API，不删除账号审计。 |
| AML-UP-006 独立报表中心 | `ReportController` 已提供内部 CSV，仪表盘有导出；RULE_HITS 计数存在真实缺陷 | 先修 `ReportExportService.java:64-67` 的去重并加 PG 回归，再考虑 `ReportsView.vue` | 复用 CSV API；页面新增；通常无需迁移 | 数据正确性修复应优先于展示开发。回滚页面；计数修复若有问题前向修正。 |
| AML-UP-007 R004–R005 | V4 标为 PLANNED/disabled，没有实际规则执行 | `rule/`、受控 DRL/事实模型、`RulesView.vue` | 规则版本/参数需新 Flyway，现有执行 API 可扩展 | 依赖 001/006；语义与误报风险高。每条单独验收，回滚停用规则，不删历史命中。 |
| AML-UP-008 自动化规则检测 | 当前主要通过手工执行 API，无调度闭环 | `rule/RuleExecutionService.java`、新调度适配、`RulesView.vue` | 需配置/状态查询 API，可能新迁移 | 依赖幂等及并发验证；避免重复预警。回滚停用调度，保留执行记录。 |
| AML-UP-009 最终测试与文档 | 当前验收有宿主端口阻塞，PDF/手册需随实现更新 | 测试、`README.md`、`docs/manuals/`、`docs/audit/`、现有 LaTeX | 无业务 API/迁移；仅按实际改动编译 PDF | 依赖已实施任务；测试未通过不得宣称发布。文档可独立回退，不抹历史测试。 |

特别顺序：001 的测试端口与三条 E2E 已复验通过；下一项优先处理旧 `AML-UPG-002` 对应的 RULE_HITS 计数（可作为 006 的首个独立修复），之后才考虑 002/003 的业务深化。上述任务编号是新阶段规划，旧 `AML-UPG-*` 编号不重新解释为已完成。
