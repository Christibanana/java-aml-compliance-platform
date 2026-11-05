# AML-UPG-001 实施结果：旧 JWT 遵守当前账号状态

日期：2026-11-05。分支：`fix/auth-login-audit`。本次仅处理认证过滤器对锁定/禁用账号的访问控制；未修改数据库、Flyway、登录失败阈值、15 分钟到期解锁策略或 R001–R003 语义。开始前工作区已有未跟踪的 `docs/upgrade/01`–`04` 四份文档；本任务未覆盖、暂存或提交它们，也未新建分支。

## 原因与前后对比

原 `JwtAuthenticationFilter.java:20` 验签并加载 `UserDetails` 后，未检查 `isEnabled()`、`isAccountNonLocked()` 等状态就直接建立认证上下文。账号在登录后锁定或禁用时，旧 JWT 仍可能访问有权限的接口。修复前新增过滤器测试 3 项中 2 项按预期失败：锁定和禁用用户仍被认证；有效用户用例通过。

现每次 Bearer 请求都从用户仓库取得当前状态，只有启用、未锁定、账号未过期且凭据未过期时才写入 `SecurityContext`；否则清理上下文，由现有 Spring Security 入口返回 401。未知用户及无效 JWT 继续采用既有处理。未增加账号状态差异化响应、日志或新 API。旧令牌在账号恢复有效后仍遵守其原有签名和过期时间；本次不是全局撤销或令牌黑名单机制。

## 修改文件

- 业务代码：`backend/src/main/java/com/example/aml/security/JwtAuthenticationFilter.java`。
- 测试：新增 `backend/src/test/java/com/example/aml/security/JwtAuthenticationFilterTest.java`；扩展 `backend/src/test/java/com/example/aml/auth/AuthPostgresIntegrationTest.java`，为测试用户绑定现有 `SYSTEM_ADMIN` 权限，分别检查旧令牌在锁定/禁用后的 401。
- 说明：`README.md`、`docs/manuals/06-用户权限模块任务手册.md`、`docs/api/api-reference.md`、`docs/audit/feature-verification-matrix.md`、`latex/common-settings.tex`、`latex/project-report/main.tex`、`latex/user-manual/main.tex`；重编译 `latex/output/01-项目说明书.pdf`、`latex/output/02-系统操作手册.pdf`。公共 LaTeX 模板只增加可覆盖日期，未修改部署手册日期或内容。
- 本报告：`docs/upgrade/tasks/AML-UPG-001-result.md`。浏览器测试生成的旧截图已恢复，不属于提交范围。

## 测试命令与结果

测试均在项目内 JDK 21、Maven 3.9 环境执行；PostgreSQL 由 Testcontainers 使用独立的 `postgres:16.10-alpine` 容器，Flyway V1–V7 自动执行。Docker Desktop 最初未启动，`docker version` 无法连接；运行 `docker desktop start` 后 daemon 可用。PostgreSQL 测试沿用仓库既有 `docker-java.properties` API 1.44 设置，进程环境使用 `DOCKER_HOST=npipe:////./pipe/dockerDesktopLinuxEngine`、`TESTCONTAINERS_RYUK_DISABLED=true`；后者仅为当前测试环境兼容设置，并非生产部署建议。

| 阶段 | 实际命令（项目根目录，除特别说明） | 结果 |
|---|---|---|
| 修复前复现 | `mvn -B -f backend/pom.xml '-Dtest=JwtAuthenticationFilterTest' test` | 3 项，2 failures，0 errors；锁定/禁用账号被认证，符合缺陷预期 |
| 修复后定向单测 | `mvn -B -f backend/pom.xml '-Dtest=JwtAuthenticationFilterTest,JwtServiceTest' test` | 7/7 通过，0 failures/errors |
| 真实 PostgreSQL 认证 | `mvn -B -f backend/pom.xml '-Dtest=AuthPostgresIntegrationTest' test` | 6/6 通过，含新增两项旧令牌 401 与原有失败计数、锁定、审计、并发 |
| 完整后端回归 | `mvn -B -f backend/pom.xml test` | 49/49 通过，0 failures/errors/skipped；日志 `backend/target/aml-upg-001-full-test.log` |
| 前端构建 | `frontend/` 执行 `npm run build` | vue-tsc 与 Vite 成功；存在非阻断的大 chunk 警告 |
| 隔离浏览器首轮 | `scripts/run-frontend-e2e.ps1 -JavaHome <项目内 JDK 21 路径>` | 1/3：登录/仪表盘/退出通过；客户到账户用例在保存账户后弹窗未关闭，第三条因 Vite 连接被拒失败 |
| 隔离浏览器重跑 | 同上，脚本重新启动临时数据库、后端和 Edge | 3/3 通过；客户—账户、模拟交易—默认三规则—预警—案件路径均通过 |
| LaTeX 与 PDF | 项目说明书、操作手册各执行两次 `xelatex -interaction=nonstopmode -halt-on-error main.tex` | 两份编译成功；29/26 页，`pdfinfo`/`pdftotext` 与页面渲染核对中文、新章节、目录和 11 月日期；项目说明书首次排版溢出已缩短引用后消除 |

第一次尝试定向测试时 JDK 路径误从 `backend/` 解析，Maven 因无 JDK 编译器中止；改用项目根目录解析 JDK 后正常执行。第一次尝试完整后端测试时，PowerShell `ErrorActionPreference=Stop` 把 JVM 非致命 stderr 警告视为命令错误并中断；改为允许警告输出后完整重跑成功。这两次中断不计作测试通过，也不隐去。浏览器首轮失败未稳定复现；从后端日志看，账户保存失败当时未发送 `POST /api/accounts`，不能据此归咎于本次过滤器修改，也不能宣称已找到根因。相关 Playwright 失败 trace 位于忽略提交的 `frontend/test-results/`，重跑后测试目录会更新。

## 验收结论与已知风险

**本任务功能验收通过。** 锁定和禁用后的旧 JWT 在真实 PostgreSQL + MockMvc 路径均返回 401；正常令牌仍访问成功；原失败计数、锁定/解锁、审计和默认规则等后端回归均通过，前端构建和浏览器最终重跑通过。接口和数据库结构不变，对正常业务的预期影响仅是账号状态变更后旧令牌即时失去访问权。

已知风险：浏览器首轮出现未定位的账户表单/开发服务器偶发失败，重跑通过不等于稳定性已充分验证；建议后续独立排查而不混入本安全修复。系统尚无用户管理后台、手工解锁、JWT 全局撤销或生产级会话治理，本次修复不宣称实现这些能力。LaTeX 部署手册 PDF 仍为原有 2026-10-30 版本，因为部署流程未变。本次没有真实外部系统或生产环境验证。

回滚：仅回退本任务独立提交即可恢复代码，但这会重新暴露旧令牌访问缺口；共享环境优先前向修正或暂时停用受影响 API。无数据迁移或业务历史需要回滚。
