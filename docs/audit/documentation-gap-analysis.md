# 文档缺口分析（2026-12-08）

基线：`feature/aml-v1.2` / `e8a553024000079080814fe1c0a8cf58980e9ea9`，检查前工作树干净。状态区分源码存在、历史测试和本轮运行；本轮 Docker daemon 不可用，不能把以前的 PostgreSQL 或浏览器通过结果写成本轮通过。

| 功能模块 | 当前实际实现 | 文档现有描述 | 缺失或错误内容 | 源码依据 | 验证方式 | 建议补充位置 |
|---|---|---|---|---|---|---|
| 登录与账户安全 | 登录失败独立事务、行锁、审计；管理员维护账号角色与个人改密 | 说明书仅简述旧 JWT 修复，操作手册缺少管理步骤 | 密码变更令旧 JWT 失效、启停/解锁/重置、最后有效管理员保护未完整呈现 | `auth/LoginStateService.java`、`user/UserAdministrationService.java`、`security/JwtService.java` | `AuthPostgresIntegrationTest`、`UserAdministrationPostgresIntegrationTest` 历史；本轮 PG 阻塞 | 项目说明书安全节、操作手册账户节 |
| KYC | 草稿、提交、审批、退回、复核与历史；风险等级独立 | 已有专节与历史截图 | 增强流程与风险等级分离说明，截图注明历史日期 | `customer/KycService.java`、V7/V8、`CustomersView.vue` | 非 PG 核心测试；本轮 PG/浏览器阻塞 | 项目说明书业务节、操作手册 KYC 节 |
| 交易导入 | Commons CSV 流式解析、100 条有效记录分块提交、重复键约束 | 已有正常导入介绍 | 坏行不抹去已提交块、失败数和重复数需写清 | `transaction/TransactionImportService.java`、`ImportChunkWriter.java` | `TransactionImportServiceTest` 本轮非 PG 通过 | 操作手册导入节 |
| R001–R003 | Drools 执行、版本化参数、命中证据快照、FAILED 状态 | 规则与预警已有描述 | 需突出历史阈值不随版本变化；不得把手动执行写成定时 | `rule/RuleExecutionService.java`、`RuleExecutionStateService.java`、V9 | 规则单元/H2 本轮通过；PG 阻塞 | 项目说明书规则节、操作手册预警节 |
| R004–R008 与自动检测 | 执行器只支持 R001–R003；无 `@Scheduled` | 部分历史计划提及扩展 | 必须明确未实现，不能把规划项写成能力 | `RuleExecutionService.SUPPORTED`、`AmlApplication.java` | 源码搜索，未做运行验证 | 说明书完成情况、部署边界 |
| 预警与案件工作台 | 个人队列、未分派、待复核、今日处理、后端身份过滤与分页 | LaTeX 缺独立操作说明；项目说明书仅旧案件截图 | V10 索引、队列口径、历史工作台截图与当前未复验边界 | `workbench/WorkbenchController.java`、`WorkbenchService.java`、`WorkbenchView.vue`、V10 | 源码与前端构建；本轮 PG/浏览器阻塞 | 两份 LaTeX；API 文档及证据映射 |
| 独立报表中心 | 五类数据库统计、分币种、上海日期边界、权限 CSV | 两份 LaTeX 已描述 | 先前 2 项 PG 通过发生在最后 SQL 修订前，当前版本未完整验收；无报表页运行截图 | `dashboard/ReportCenterService.java`、`ReportsView.vue` | 非 PG 回归与构建；本轮 PG/浏览器阻塞 | 测试节、截图清单 |
| 数据库迁移 | V1–V10；V10 为工作台查询索引 | 项目与部署 LaTeX 仍写 V1–V9 | 当前迁移清单过时；V10 仅历史空库证据，当前未重跑 | `db/migration/V10__workbench_lookup_indexes.sql` | 文件存在；本轮 Flyway PG 阻塞 | 项目说明书数据节、部署手册 |
| 测试与截图 | Surefire 61 项；Playwright 5 项；既有 11 月真实截图 | 多处仍以 42/42、3/3 为最近结果 | 历史数字必须保留日期；2026-12-08 61 项中 16 项环境错误，浏览器 0/5；工作台截图为历史，不是今日 | `backend/target/surefire-reports/`、`frontend/e2e/`、`docs/optimization/screenshots/` | 本轮命令与报告 | 三份 LaTeX、测试记录、截图索引 |

当前不能新增真实运行截图：Docker Desktop 的 Linux engine pipe 不存在。已有截图只按原拍摄时点和合成数据复用；报表中心、管理员管理的当前页面截图待隔离环境恢复后采集。
