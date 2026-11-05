# Java AML 升级后回归验收报告

验收日期：2026-11-05，15:31–15:37（Asia/Shanghai）。代码分支：`fix/auth-login-audit`，本轮基线提交 `8f9db7e`（`AML-UPG-001`）。本报告仅记录本轮实测，不以历史测试替代。开始前已有未跟踪的 `docs/upgrade/01`–`04` 四份文档，本轮未修改它们；未修改业务源码、数据库或测试代码，未推送/合并。

## 环境与命令

- Windows 11；项目内 Microsoft OpenJDK 21.0.12.1、Maven 3.9.16；Docker Server 29.8.2；Testcontainers PostgreSQL 16.10；Node 24.15.0、npm 11.12.1、Edge 155.0.4283.45。
- 测试进程使用 `DOCKER_HOST=npipe:////./pipe/dockerDesktopLinuxEngine`、`TESTCONTAINERS_RYUK_DISABLED=true` 和仓库已有 `backend/src/test/resources/docker-java.properties`；这只是本机 Testcontainers 兼容设置。浏览器脚本使用随机演示账号/密码和独立、一次性 PostgreSQL，不接触生产库；退出后无 `aml-frontend-e2e` 容器仍在运行。
- 在项目根目录设置 `JAVA_HOME=.tools/jdk21/jdk-21.0.12.1+1` 并将其 `bin` 加入 `PATH`，然后执行 `mvn.cmd -B -f backend/pom.xml clean test`：**通过，49 项，0 失败、0 错误、0 跳过**。包含从零编译、Surefire 单元/集成测试；日志在未跟踪的 `backend/upgrade-regression-test.log`。POM 未配置 Failsafe，故未把 `verify` 当作额外集成测试。
- 在 `frontend/` 执行 `npm.cmd run build`：**通过**；实际脚本为 `vue-tsc -b && vite build`，因此同时覆盖类型检查与构建。Vite 报 ECharts/Element Plus 等 chunk 超过 500 kB 的非阻断警告。
- 在项目根目录执行 `scripts/run-frontend-e2e.ps1 -JavaHome <项目内 JDK 21 绝对路径>`：**3/3 通过**，单 worker，28.6 秒。脚本再次构建前端、启动独立 PostgreSQL/后端并检查 `/actuator/health`，用 Edge 运行 Playwright 后清理容器。三条测试分别为登录/仪表盘/退出，客户/KYC/账户，模拟交易/默认三规则/预警/案件。
- Flyway：真实 PostgreSQL 测试日志确认从空 schema 顺序应用 **V1–V7 共 7 个迁移**，停在 v7；隔离浏览器栈也成功启动并运行。**已有数据的原位升级、重复部署同一持久化库未单独执行**，不能据此称为已验证。

第一次 `clean test` **未进入编译/测试**：命令将日志重定向到 `backend/target/upgrade-regression-test.log`，Windows 占用使 Maven `clean` 无法删除该文件。改为重定向到 `backend/upgrade-regression-test.log` 后完整重跑通过。此为验收命令问题，不是业务测试失败，仍在此保留记录。

## 核心业务结果

下表的“通过”只表示列明的自动化断言通过，不等同生产环境验收。真实 PostgreSQL 集成测试为 `AuthPostgresIntegrationTest`（6 项）和 `KycAndRulePostgresIntegrationTest`（2 项）；`CoreWorkflowIntegrationTest` 使用 H2/MockMvc。

| 功能 | 结果 | 本轮证据与边界 |
|---|---|---|
| 登录与权限 | 通过 | PostgreSQL 认证 6/6；H2/MockMvc 验证未登录 401、审计角色访问仪表盘 403；浏览器登录/退出通过。 |
| 客户管理 | 通过 | `CustomerServiceTest`、`CoreWorkflowIntegrationTest` 与浏览器创建/查询虚构客户。 |
| 账户管理 | 通过 | `AccountServiceTest`、H2/MockMvc 闭环与浏览器账户关联查询。 |
| KYC 审核 | 通过 | PostgreSQL 提交/审核/到期及审计测试，浏览器虚构摘要审核；无真实证件。 |
| 交易 CSV 导入 | 通过 | `TransactionImportServiceTest` 覆盖坏表头、引号/换行/BOM、重复及分块；H2/MockMvc 与浏览器导入通过。 |
| R001–R003 | 通过 | PostgreSQL 默认三规则联合执行、Flyway V7；规则边界/幂等/失败记录测试；浏览器默认按钮确认返回 R001–R003 并产生 R001 命中。 |
| 预警生成与处理 | 通过 | H2/MockMvc 规则预警与状态处理，`AlertServiceTest`，浏览器查看/审核/升级；未做外部通知验证。 |
| 案件调查 | 通过 | H2/MockMvc 分派、笔记、证据、关闭与历史约束，`CaseServiceTest`/`CaseEvidenceServiceTest`；浏览器升级后查看案件。 |
| 名单筛查 | 通过（模拟范围） | H2/MockMvc 的 Mock 候选/人工复核、Provider 失败审计及 Yente 本地 HTTP 契约测试；真实 Yente 和真实名单数据**未执行**。 |
| 风险评分 | 通过（测试环境） | H2/MockMvc 客户和交易计算/历史断言；未单独在 PostgreSQL/浏览器做风险评分流程。 |
| CSV 导出 | 通过（测试环境） | H2/MockMvc 断言预警、客户风险及审计 CSV 的状态、内容与行数；未做浏览器下载或 PostgreSQL 导出专项。 |
| R004–R008 规则 | 不适用 | 本次仅回归现有 R001–R003；不把规划规则记为通过。 |

## AML-UPG-001 专项矩阵

| 检查项 | 结果 | 实测依据 |
|---|---|---|
| 正常输入 | 通过 | `JwtAuthenticationFilterTest.activeUserIsAuthenticated`；PostgreSQL 中旧令牌在账号状态正常时访问 `/api/customers` 返回 200。 |
| 非法/失效账号状态 | 通过 | 锁定、禁用、账号过期、凭据过期的过滤器单测均保持匿名；PostgreSQL 锁定/禁用后同一令牌返回 401。**伪造签名 JWT 的独立 HTTP 用例未执行**。 |
| 边界 | 通过（现有边界） | PostgreSQL 第 5 次失败锁定、到期解锁；令牌状态切换前 200、切换后 401。毫秒级并发锁定/解锁边界未专项压测。 |
| 重复操作 | 通过 | PostgreSQL 连续失败及并发失败计数不丢失；规则重复执行不重复生成命中/预警；CSV 重复导入计为 duplicate。 |
| 权限 | 通过（现有角色路径） | 未登录 401、审计角色无仪表盘权限 403；禁用/锁定后的有权限旧令牌变为 401。未穷举全部角色与全部 API。 |
| 数据一致性 | 通过（测试范围） | PostgreSQL 中失败次数、锁定与审计持久化；KYC 历史/规则执行迁移；H2/MockMvc 中交易、预警、案件和风险历史断言。没有生产数据迁移验证。 |

## 剩余问题与合并建议

1. 本轮无失败的测试断言、无确认的严重功能回归。前次任务中浏览器首轮曾出现账户表单/Vite 偶发失败，本轮 3/3 一次通过，**尚未定位偶发根因**；仍建议在合并前或合并后持续关注，并保留失败 trace。旧令牌在账号解锁后、未过期前可再次使用，这是现有无全局撤销机制的设计边界。
2. Flyway 只验证空库初始化至 V7；已有数据升级、真实 Yente、生产部署、全角色授权矩阵、风险评分/CSV 导出的 PostgreSQL 专项与浏览器专项均**未执行**。前端大 chunk 是性能提示，非构建失败。
3. **建议有条件合并到 `main`**：本任务已满足课程演示范围内的认证修复与核心回归；合并前由维护者复核未跟踪文档和浏览器偶发问题的接受程度。若目标是生产级发布，则不建议仅凭本次验收合并/上线。此次未自动推送或合并。
