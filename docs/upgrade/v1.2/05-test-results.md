# v1.2 本轮测试记录

日期：2026-11-29（Asia/Shanghai）；工作区为 `C:\Users\86152\Desktop\Cpp\java-aml-platform`。所有结论仅属于本轮；历史 2026-11-05 的 49/49、3/3 见旧报告，不替代下表。

| 范围 | 实际命令/环境 | 结果 |
|---|---|---|
| Docker 检查 | `docker version --format '{{.Server.Version}}'` | 初次 daemon 未运行；`docker desktop start` 后 Server 29.8.2 可用。 |
| 后端初次受限执行 | `mvn.cmd -B -f backend/pom.xml ... clean test` | Maven 默认仓库指向不可写 `C:\.m2`；指定现有仓库后受限环境拒绝清理 `backend/target`，未进入测试。 |
| 非 Docker 后端受限执行 | `mvn.cmd -B -Dmaven.repo.local=<现有本机仓库> -f backend/pom.xml '-Dtest=*,!AuthPostgresIntegrationTest,!KycAndRulePostgresIntegrationTest' test` | 41 项，0 断言失败、1 环境错误：`CaseEvidenceServiceTest` 的 JUnit 临时目录清理 `AccessDeniedException`；改项目内临时目录仍复现。 |
| 非 Docker 后端受控环境外 | 同上，使用 `clean test` | **41/41 通过**，0 失败/错误/跳过；日志 `backend/v12-baseline-test.log`（本地生成，不纳入版本库）。 |
| 完整后端与 PostgreSQL | `DOCKER_HOST=npipe:////./pipe/dockerDesktopLinuxEngine`、`TESTCONTAINERS_RYUK_DISABLED=true`、JDK 21、显式 Maven 仓库下 `mvn.cmd -B -f backend/pom.xml test` | **49/49 通过**，0 失败/错误/跳过；含 `AuthPostgresIntegrationTest` 6 项、`KycAndRulePostgresIntegrationTest` 2 项；日志 `backend/v12-full-test.log`。Flyway 空库 V1–V7 由 PG 测试执行；既有数据原位迁移未测。 |
| 前端 | `frontend/` 执行 `npm.cmd run build` | 初次受限环境在 Vite 读取配置时报 `Access is denied`；受控环境外重跑 **通过**（`vue-tsc -b && vite build`），仍有 >500 kB chunk 警告。 |
| 浏览器 E2E 首轮 | `scripts/run-frontend-e2e.ps1 -JavaHome <项目内 JDK 21>`，随机凭据/一次性 PG | **环境阻塞，0/3 实际执行**：Docker 无法绑定旧固定端口 `127.0.0.1:55432`，Windows 排除范围 `55346–55445` 覆盖该端口；脚本在浏览器前终止。 |
| 浏览器 E2E 修复后 | 同一命令；隔离库端口可配置、默认 `56432`，`MAVEN_OPTS` 显式指向现有本机仓库 | **3/3 通过**：登录/退出、客户/KYC/账户、模拟交易/默认三规则/预警/案件；生产端口与数据库未改。 |

测试失败原因与处理：前四类 AccessDenied 是受限执行环境的文件权限问题，受控环境外同类构建/测试已通过，不改业务代码。E2E 固定端口通过仅修改隔离脚本、Compose 和 Playwright 配置解决；首轮 0/3 与重跑 3/3 属不同执行，不得抹去首轮失败。脚本沿用已有端口空闲检查，但对未来宿主保留端口需在运行时选择可用的 `-DatabasePort`，不能宣称所有环境的默认端口都可用。

## AML-UP-002 增量（2026-11-29）

JDK 21 与 Testcontainers PostgreSQL 下，`mvn.cmd -B -Dmaven.repo.local=<现有本机仓库> -f backend/pom.xml test` 为 **51/51 通过**，0 失败/错误/跳过；Flyway 空库执行至 V8。`npm.cmd run build` 通过。隔离脚本 `scripts/run-frontend-e2e.ps1 -JavaHome <项目内 JDK 21>` 最终 **3/3 通过**，使用一次性数据库。首次增量浏览器运行第 2 条因 KYC 弹窗加载竞态失败，修复后重跑通过；一次错误 JDK 路径调用在启动前中止，均不算成功用例。日志及覆盖范围见 `AML-UP-002-result.md`。旧库原位升级未测试。

## AML-UP-003 增量（2026-11-29）

首次 `mvn.cmd ... -f backend/pom.xml test` 因 Docker daemon 未运行，Testcontainers 初始化后出现 **11 个环境错误**，未得到 PostgreSQL 验收。启动 Docker Desktop 后，专项 PostgreSQL 5/5、完整后端 **52/52** 通过，Flyway 空库迁移至 V9；`npm.cmd run build` 和隔离 Edge/Playwright **3/3** 通过。截图和准确命令见 `AML-UP-003-result.md`；旧库原位升级未验证。

中断后于同日再次执行完整后端测试 **52/52 通过**。前端首次重跑的日志路径错误导致 npm 未启动，改用当前 `frontend/` 目录内日志路径后构建通过；这次命令错误不计入通过结果。

## AML-UP-005 增量（2026-11-30）

项目内 JDK 21、Docker Desktop 29.8.2、Testcontainers PostgreSQL 16.10 下 `backend/` 执行 `mvn -q test`，最终 **57/57 通过**（0 失败/错误/跳过）；新管理专项 PostgreSQL 3/3、认证及管理 DTO 脱敏各 1/1。Flyway 在一次性数据库空库执行至工作树的 V10，V10 属于未提交 AML-UP-004，不是本任务新迁移。`frontend/` 的 `npm run build` 通过。隔离 Edge/Playwright 最终 **4/4 通过**，含新增管理员 UI；首次全量 2/4、专项首轮 0/1、第二次全量 1/4、第三次全量 3/4 的连接重置与遮挡问题见 `AML-UP-005-result.md`，均不冒充成功运行。测试工作树包含未提交的 AML-UP-004，不能作为独立干净分支验收。

## AML-UP-006 增量（2026-11-30，尚待验收）

先前隔离 PostgreSQL 专项 `ReportCenterPostgresIntegrationTest` **2/2 通过**，Flyway 空库至工作树 V10；随后又增加关闭历史去重与分页偏移修正，最终代码未能再跑 PostgreSQL。最新代码的非 PG 回归 **45/45**、`npm run build` 通过。隔离 Edge 脚本在 Docker Compose 阶段无响应，浏览器用例**未执行**；完整后端测试亦未执行。具体失败链和待验收事项见 `AML-UP-006-result.md`；此前 AML-UP-005 的 57/57、4/4 不代替本轮。

## AML-UP-008 独立验收（2026-11-30，未实现）

本轮 `backend/` 执行 `mvn -q clean verify`：Surefire **61 项，0 断言失败、16 环境错误、0 跳过**；四个 Testcontainers PostgreSQL 类因 Docker 环境不可用而失败，不能证明 Flyway 或数据库行为通过。排除这四类执行 `mvn -q '-Dtest=*,!AuthPostgresIntegrationTest,!KycAndRulePostgresIntegrationTest,!ReportCenterPostgresIntegrationTest,!UserAdministrationPostgresIntegrationTest' verify`，非 PG **45/45 通过**。`frontend/` 的 `npm run build` 通过，Playwright `npm run test:e2e -- --list` 仅发现 5 项，实际执行 **0/5**。当前没有自动调度代码或专项用例；详细边界见 `AML-UP-008-result.md`。以上不覆盖或抹去此前各日期的历史通过记录。
