# 客户 KYC 模块任务手册

## 1. 目标与边界

本模块在已有客户资料上完成“保存脱敏草稿 → 提交 → 人工审核 → 通过或退回 → 修改再提交 → 后续复核”。不采集真实证件或原件；审核结论与客户资料风险等级、独立风险评分分开管理，KYC 通过不会自动降低风险等级或触发重新评分。演示数据必须是虚构或脱敏摘要，不构成正式监管结论。

## 2. 操作流程

1. 具有 `CUSTOMER_WRITE` 的人员在客户列表打开“KYC”，填写不超过 500 字的摘要并保存草稿。新草稿为 `DRAFT`，再次保存须使用当前资料版本；缺少摘要的草稿可以保存，但不能提交。
2. 填全摘要并提交，状态变为 `PENDING`；具有 `KYC_REVIEW` 的人员可从“查看待审核客户”进入。已有待审申请不能重复提交或编辑。
3. 审核人员填写意见，选择 `VERIFIED` 并设置未来到期时间，或选择 `REJECTED` 退回补充。已处理申请不能重复审核；同一客户的并发审核由数据库客户行锁串行化。
4. 退回后可新建草稿、修改并重新提交。已通过记录可由审核人员主动发起后续 KYC 复核，此时新一轮为 `DRAFT`，旧审核结论保留在历史中。已通过的姓名、证件类型、脱敏证件号或国家地区发生变化时，也会转为新草稿；待审期间变更这些字段会作废原申请。
5. 到期状态在查询时按有效期派生为 `EXPIRED`；下一次提交才写入过期历史。系统没有到期自动提醒或定时任务。客户页可查看风险评分历史和该客户的名单筛查记录；`SIMULATED` 筛查不得解释为真实制裁匹配。

## 3. 接口、权限和数据

基础路径 `/api`。`GET /customers/{id}/kyc`、`GET /customers/{id}/kyc/history` 要求 `CUSTOMER_READ`；`PUT /customers/{id}/kyc` 与 `POST /customers/{id}/kyc/submit` 要求 `CUSTOMER_WRITE`；`POST /customers/{id}/kyc/review`、`POST /customers/{id}/kyc/reassessment` 与 `GET /kyc/pending` 要求 `KYC_REVIEW`。`GET /screenings?customerId=...` 仅返回该客户的筛查记录，仍要求 `SCREENING_EXECUTE`。

`PUT` 的 `documentSummary` 最长 500 字；修改已有草稿须提供 `version`，旧版本被拒绝。审核请求使用既有 `decision`、`reason`、`expiresAt` 字段；退回意见非空，通过时到期时间须在未来。操作记录审核人、时间、原因和资料版本。`GET /kyc/pending` 当前最多返回 100 条，无完整分页。

Flyway V7 建立审核字段、`KYC_REVIEW` 与 `aml_customer_kyc_history`；V8 在不改写既有记录的前提下扩展 `DRAFT` 状态、历史资料版本和待审索引。`aml_customer_kyc` 与历史表保留原申请和结论；`aml_customer` 的风险等级不因 KYC 审核而自动变动。修改位置见 `backend/src/main/java/com/example/aml/customer/`、`frontend/src/views/CustomersView.vue`、`backend/src/main/resources/db/migration/V8__kyc_draft_and_review_version.sql`。

## 4. 验证与限制

2026-11-29 `KycAndRulePostgresIntegrationTest` 使用 Flyway 初始化的真实 PostgreSQL 覆盖草稿、必填校验、版本冲突、权限、通过/退回、再次提交、主动复核、资料变更、审核历史和并发二选一结论；完整后端测试与浏览器测试的实际命令和数量见 `docs/upgrade/v1.2/AML-UP-002-result.md`。浏览器流程使用一次性数据库与合成数据。

本系统仅以独立审核权限区分录入和审批，未强制提交人、审核人必须为不同自然人；无自动到期提醒、证件原件保存、真实名单服务验证、正式法规适配或生产合规验收。`VERIFIED` 不等于低风险；如需重算风险评分，应在独立风险评分页面明确执行并查看其历史。
