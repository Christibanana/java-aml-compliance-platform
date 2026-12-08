# 现有文档补充与运行验证报告

## 1. 基线与环境

检查日期：2026-12-08（Asia/Shanghai）。基线：`feature/aml-v1.2`，`e8a553024000079080814fe1c0a8cf58980e9ea9`；开始时 `git status --short` 为空。此提交是多项 v1.2 改动的 WIP 快照，不能等同每项独立验收。当前源码使用 Java 21、Spring Boot 3.5.7、Maven、Drools 10.1.0、PostgreSQL 16.10、Flyway V1–V10、Vue 3、Element Plus、Vite、Playwright/Edge 和三份现有 XeLaTeX 工程。Maven POM 配 Surefire，没有 Failsafe 集成测试阶段；PostgreSQL 用例由 Surefire 调用 Testcontainers。

## 2. 原文档缺口及更新

完整逐项清单见 `docs/audit/documentation-gap-analysis.md`。主要问题是项目/部署 LaTeX 仍写 V1–V9，工作台与管理员账号治理未在手册完整呈现，API 清单缺工作台，历史测试数字与当前状态容易混淆；个人工作台有历史截图但未纳入说明书。规则 R004–R008、自动调度和真实外部名单连接仍未实现，不能补写为已完成。

| 补充内容 | 更新位置 | 源码证据 |
|---|---|---|
| 工作台五类队列、后端身份过滤、历史截图 | 项目说明书、操作手册、API 清单、架构图 | `workbench/WorkbenchController.java`、`WorkbenchService.java`、`WorkbenchView.vue`、V10 |
| 用户/角色管理、本人改密、旧 JWT 失效和最后管理员保护 | 项目说明书、操作手册、README | `user/UserAdministrationController.java`、`UserAdministrationService.java`、`security/JwtService.java` |
| V8–V10 迁移和本轮数据库验证边界 | 项目说明书、部署手册、数据库设计 | `backend/src/main/resources/db/migration/V8*` 至 `V10*` |
| 报表统计口径与最终 SQL 待验收状态 | 报表任务手册、README、说明书测试节 | `dashboard/ReportCenterService.java`、`ReportsView.vue` |
| 当前测试结果、截图日期与缺失清单 | 三份 LaTeX、测试记录、功能矩阵、截图索引 | Surefire XML、`frontend/e2e/`、`docs/optimization/screenshots/` |

未新增业务源码、接口、数据库迁移或模拟数据。旧升级报告保留原日期，不改写其当时结论。

## 3. 实际运行与业务验证

`docker info --format '{{.ServerVersion}}'` 在受限环境提示配置读取拒绝且找不到 daemon；获准权限下 `docker desktop start` 返回“already running”，但 `docker info` 仍找不到 `dockerDesktopLinuxEngine` pipe。未执行 Compose 启动，也未连接生产或既有演示库；后端健康、前端实时页面、Flyway V10、完整 AML 业务链、最近新增页面均**环境阻塞**。本轮没有新运行截图，未以历史图冒充当天验证。当前历史图与待补图见 `docs/audit/screenshot-evidence-index.md`；原图中的日期和合成数据应随图片说明保留。

## 4. 实际测试

| 命令与环境 | 结果 | 证据 |
|---|---|---|
| `backend/` 项目 JDK 21，`mvn -q clean verify` | Surefire 61 项：0 断言失败、16 环境错误、0 跳过；四个 Testcontainers PostgreSQL 类均无法找到 Docker 环境，完整 verify **失败** | `backend/target/surefire-reports/` |
| `mvn -q '-Dtest=*,!AuthPostgresIntegrationTest,!KycAndRulePostgresIntegrationTest,!ReportCenterPostgresIntegrationTest,!UserAdministrationPostgresIntegrationTest' verify` | 45/45 通过，0 失败/错误/跳过；仅非 PostgreSQL 基线 | 同上 |
| `frontend/`，`npm.cmd run build` | 受限执行首次因读取 Vite 配置 Access denied；获准权限重跑后 `vue-tsc -b && vite build` 通过，只有大 chunk 警告 | 命令输出；`frontend/dist/` 为本地构建产物 |
| `npm.cmd run test:e2e -- --list` | 首次未带隔离标志被配置安全门禁拒绝；补齐隔离环境标志后仅列出 5 项，用例实际执行 0 项 | `frontend/playwright.config.ts`、`frontend/e2e/` |

本轮非 PG 测试覆盖已有核心流程、规则单元/H2、CSV 等，但不是实际部署 HTTP 或真实 PostgreSQL 的替代。认证计数/锁定、KYC 审核、默认 R001–R003 联合执行、工作台、账号治理、报表最终 SQL 的本轮 PostgreSQL 结果均为“环境阻塞”。R004–R008、自动定时规则检测为“未实现”，真实 Yente/Fineract 联调不适用本轮。历史 2026-11-29/30 的通过数仅作带日期参考。

## 5. 截图与 PDF

本轮**新增或替换真实运行截图 0 张**。复用 `docs/optimization/screenshots/aml-up-004-workbench.png` 这一张 2026-11-30 历史合成数据截图，并在正文标明时间；其他现有截图未替换。报表中心、账号管理和当前版本页面截图仍待独立数据库恢复后补拍。

| 文档 | 源码 | 输出 PDF | 更新前/后页数 | 更新与检查 |
|---|---|---|---|---|
| 项目说明书 | `latex/project-report/main.tex` | `latex/output/01-项目说明书.pdf` | 30 / 32 | 增个人工作台、账号治理、V10、当前测试边界与历史工作台图 |
| 系统操作手册 | `latex/user-manual/main.tex` | `latex/output/02-系统操作手册.pdf` | 26 / 27 | 增用户/本人账号、工作台步骤及手动规则边界 |
| 系统部署手册 | `latex/deployment-manual/main.tex` | `latex/output/03-系统部署手册.pdf` | 21 / 21 | 改 V10、5 条 E2E 与 Docker 阻塞处理 |

沿用原工程，每份 `xelatex -interaction=nonstopmode -halt-on-error main.tex` 双遍编译；`pdfinfo` 确认三份 A4 PDF 可解析，文本抽取可见中文，目录/页码及新增章节做了抽样渲染检查。初版项目说明书一处 overfull 已修正，最终三份日志未检出 overfull、缺字或未定义命令。没有逐页视觉检查，不能保证所有历史截图与当前页面完全一致。LaTeX 临时文件不应提交。

## 6. 剩余问题与交付判断

- 恢复获准的 Docker daemon 后，用隔离 PostgreSQL 重新执行 16 项测试、Flyway V1–V10 和 5 条浏览器测试，再更新本报告与功能矩阵。
- 在隔离演示环境补拍报表中心、用户管理及当前版本工作台；未验证前不使用新截图或宣称实时操作已通过。
- 旧库原位迁移、真实外部服务、生产镜像及所有页面逐页视觉核验不在本轮证据范围。
- 当前文档可供老师了解**实现内容与明确限制**，但不宜将它称为“当前版本完整运行验收通过”。本轮不提交、不推送、不合并，等待用户检查文档差异后确认 Git 操作。
