# AML-UP-002：KYC 客户审核与后续复核结果

日期：2026-11-29。分支：`feature/aml-v1.2`。本任务仅增量完善已有 KYC，不重做客户管理、规则或外部系统。

## 修改前后

此前已有 KYC 提交、人工通过/退回、到期后再次提交、历史和审计，但不能保存编辑草稿，没有待审入口或主动复核；关键客户资料变更后仍可能显示旧的 `VERIFIED`。现在新增 `DRAFT` 和资料版本、待审列表、主动开启新一轮复核，姓名/证件类型/脱敏证件号/国家地区变化会使当前审核失效并进入草稿。原有 `PENDING`、`VERIFIED`、`REJECTED`、`EXPIRED` 含义保留。客户风险等级和 KYC 审核状态始终分开，审核通过不自动重算风险分。

## 实现与接口

- `backend/src/main/java/com/example/aml/customer/KycService.java`：草稿保存及版本校验、提交、审核、待审查询、主动复核、关键资料失效；客户行 `FOR UPDATE` 串行化同一客户审核，状态和历史/审计在同一事务提交。
- `KycController.java`、`KycQueueController.java`：新增 `PUT /api/customers/{id}/kyc`、`GET /api/customers/{id}/kyc/history`、`POST /api/customers/{id}/kyc/reassessment`、`GET /api/kyc/pending`；原 `GET`、`submit`、`review` 接口兼容。读需 `CUSTOMER_READ`，草稿/提交需 `CUSTOMER_WRITE`，审批/待审/发起复核需 `KYC_REVIEW`。
- `CustomerService.java`：关键客户资料变更时同事务创建新草稿，不覆盖旧审核历史。`screening/ScreeningController.java`、`ScreeningService.java`：GET 筛查列表支持 `customerId` 筛选，供客户 KYC 详情显示。
- `frontend/src/views/CustomersView.vue`：草稿、待审列表、审核、历史、后续复核、独立风险评分历史与该客户筛查记录；弹窗在详情加载完成后显示，避免异步返回清空刚输入的摘要。`RiskScoresView.vue` 支持从客户页带入 UUID。
- Flyway `V8__kyc_draft_and_review_version.sql`：扩展 KYC/历史状态约束，历史增加 `data_version`，增加待审索引。不修改 V1–V7，不把历史客户默认认定为通过。旧历史 `data_version` 保持空值，新增事件写入版本。

## 测试证据

| 命令/环境 | 实际结果 |
|---|---|
| `mvn.cmd -B -Dmaven.repo.local=<本机现有仓库> -f backend/pom.xml test`，JDK 21、Docker/Testcontainers PostgreSQL | **51/51 通过**，0 失败/错误/跳过；其中 `KycAndRulePostgresIntegrationTest` 4/4。Flyway 空库 V1–V8 执行并验证约束、权限、状态、历史版本、退回再提交、主动复核、关键资料变化和并发审核。日志 `backend/kyc-full-test.log`（本地生成，不入库）。 |
| `npm.cmd run build`（`vue-tsc -b && vite build`） | **通过**；现有大 chunk 警告仍在。 |
| `scripts/run-frontend-e2e.ps1 -JavaHome <项目内 JDK 21>`，一次性 PostgreSQL、随机测试凭据、Edge/Playwright | **3/3 通过**：登录/退出、客户 KYC/账户、交易/默认三规则/预警/案件。日志 `backend/kyc-e2e.log`（本地生成，不入库）。 |
| 原有 XeLaTeX 工程双遍编译三份 PDF | **通过**：项目说明书 29 页、系统操作手册 26 页、系统部署手册 21 页；`pdfinfo`/`pdftotext` 可读取，KYC 页面与两份封面已渲染抽检，中文、目录、页码正常；最终编译日志无 overfull 或致命错误。PDF 位于 `latex/output/`。 |

浏览器首次增量运行曾在“保存草稿→提交”失败：弹窗先显示、异步 KYC 读取随后清空摘要；调整为读取完成后展示弹窗，重跑 3/3 通过。另一次命令误把 JDK 上级目录作为 `JavaHome`，脚本在启动前明确拒绝；改为项目内实际 JDK 目录后重跑。失败记录未作为通过计数。

已同步 `README.md`、API 手册、功能核验矩阵、KYC 任务手册和三份原有 LaTeX 源/PDF；KYC 截图来自本次真实隔离浏览器运行。其他业务截图为历史材料，不以本次测试覆盖声明替代。

## 验收与限制

草稿保存、缺项拒绝提交、通过、退回再提交、权限 403、非法/重复状态、并发审核只接受一次、历史持久化、关键资料变更重审和客户/账户原链路均有 PostgreSQL 或浏览器证据，本任务范围内满足验收。测试数据均为虚构与脱敏摘要，无证件原件。

未做强制双人分离、自动到期提醒、超过 100 条待审分页、KYC 通过后的自动风险评分或真实制裁名单联调。现有数据库原位执行 V8、生产并发负载与跨浏览器行为尚未单独验证；这些不能称为已验收。回滚不得改写已应用的 V8 或删除历史记录；需先停用新入口/回退应用版本，并为已使用 `DRAFT` 的数据库设计新的兼容迁移。后续业务模块需独立任务验收，本报告不代表 v1.2 全部完成。
