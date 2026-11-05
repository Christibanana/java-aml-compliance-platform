# Java AML 小规模升级实施任务

编制日期：2026-11-05。依据：`docs/upgrade/01-current-system-audit.md`、`02-upgrade-recommendations.md`、`03-upgrade-roadmap.md`，并再次核对下列源码。本文件仅为待确认的开发任务，**未修改业务代码、未实施或验收任务**。项目为课程展示系统；所有测试使用虚构数据和隔离 PostgreSQL，不接触生产数据。

交付状态提示：以上“未实施”描述的是任务编制阶段；随后 `AML-UPG-001` 已按本任务单实施并通过 2026-11-05 独立回归，见 `docs/upgrade/tasks/AML-UPG-001-result.md`、`docs/upgrade/05-regression-test-report.md`。`AML-UPG-002/003` 仍未实施。

## 选择依据与边界

优先选两项已由代码确认的正确性/安全性缺陷，再选一项可直接由页面请求确认、无需数据库改动的展示缺口。路线图中的时区问题尚待 PostgreSQL 跨时区复现；预警并发竞态尚待专门并发测试，因此不把它们冒称本批三项已复现缺陷。第三项选择建议文档候选 5，而非按排名机械选择候选 3。三项均不改变 R001–R003 阈值、时间窗口、命中或预警语义，不引入新依赖或新技术。

工作区现有 `docs/upgrade/` 为未跟踪目录，包含前序审查和建议；实施时应先核对 Git 状态，只暂存各任务自己的文件，不能将其他未确认改动混入提交。每项单独开发、测试、记录和提交；文档任务本身不执行 Git 提交。

## AML-UPG-001：旧 JWT 遵守当前账号状态（A / P0）

1. **任务编号：** `AML-UPG-001`。
2. **当前问题：** `backend/src/main/java/com/example/aml/security/JwtAuthenticationFilter.java:18-21` 从 JWT 加载 `UserDetails` 后直接创建已认证对象，未检查启用/锁定状态。`PlatformUserDetailsService.java:13-17` 已提供这些标志；现有 `backend/src/test/java/com/example/aml/auth/AuthPostgresIntegrationTest.java:83-99` 只验证锁定后重新登录，未验证锁定前签发的 JWT。代码级缺陷明确，旧 JWT 的在线请求尚未在本轮 PostgreSQL 复现。
3. **修改目标：** 账号锁定或禁用后，已签发 JWT 不再取得受保护接口权限；正常账号和原有五次失败、15 分钟到期解锁策略不变。响应统一为 401，不区分用户不存在、锁定和禁用原因，不记录令牌或密码。
4. **涉及文件：** 必改 `backend/src/main/java/com/example/aml/security/JwtAuthenticationFilter.java`；新增 `backend/src/test/java/com/example/aml/security/JwtAuthenticationFilterTest.java` 或扩展同包测试；扩展 `backend/src/test/java/com/example/aml/auth/AuthPostgresIntegrationTest.java`。`SecurityConfig.java`、`PlatformUserDetailsService.java`、`frontend/src/api/http.ts` 先核对而非预设修改。
5. **API：** 不新增、不改路径或响应结构；沿用 `POST /api/auth/login` 和受保护的 `GET /api/customers`，由 `SecurityConfig.java:18-20` 的认证入口统一返回 401。原有 `CUSTOMER_READ` 权限仍由后端控制。
6. **数据库：** 不变更；使用已有 `sys_user`、角色/权限关系及 `sys_audit_log`。若实施中意外需要结构变化，另行评审并新增 Flyway 迁移，绝不改 V1–V7。
7. **开发步骤：** 先写“取令牌→锁定/禁用→旧令牌访问”失败测试；给测试用户绑定具 `CUSTOMER_READ` 的现有角色，避免把 403 权限不足误判为锁定；在过滤器读取当前用户后检查 `isEnabled()`、`isAccountNonLocked()` 等有效性标志，仅全部有效时写 `SecurityContext`，否则清理认证并继续由现有入口处理；保持现有 JWT 异常处理与统一错误行为，不扩大成完整认证重构。
8. **单元测试：** 用现有 JUnit 5/Mockito 测有效、锁定、禁用、无效签名/用户不存在等分支；断言只有有效用户能被放入 `SecurityContext`，敏感信息不出现在响应或日志。单元测试不替代 HTTP 401 验证。
9. **集成测试：** 扩展 Testcontainers PostgreSQL + Flyway 的 `AuthPostgresIntegrationTest`，用 MockMvc 登录取得真实 JWT，在独立请求后将账号锁定/禁用，重新用旧 JWT 调用 `/api/customers`，断言 401 且无业务写入；再验证正常令牌、到期解锁、失败计数及失败审计。测试不加外层 `@Transactional` 掩盖提交结果，必要时用 `JdbcTemplate` 新查询核对持久化。全量 `mvn -B test` 必跑；当前审查报告记录 Docker daemon 不可用，若仍如此标为待验证，不能宣称集成通过。
10. **前端验证：** 不预设修改 Vue。用现有 `frontend/src/api/http.ts:4` 核对 401 清理本地 token 并跳转登录页；隔离环境可用时运行 `scripts/run-frontend-e2e.ps1` 的登录流程及旧令牌场景，不在截图或控制台暴露 JWT。
11. **完成标准：** PostgreSQL 上锁定/禁用后旧 JWT 请求稳定返回 401，正常账号仍可访问；原登录失败计数、锁定/解锁和审计回归通过；后端完整测试和受影响浏览器检查有本轮记录。Docker/浏览器不可用时只能记录“代码已实现、运行待验证”。
12. **回滚方案：** 独立提交便于回退；但直接恢复旧过滤器会重新打开访问控制缺口。若上线后出现误拒，先暂停受影响共享环境的受保护 API 或修正状态判断并前向发布；仅在隔离演示环境、明确风险后才回退该提交。无数据库数据需回滚。
13. **预计工作量：** 0.5～1 个开发日，不含修复 Docker 环境。

## AML-UPG-002：RULE_HITS CSV 命中数去重（A / P0）

1. **任务编号：** `AML-UPG-002`。
2. **当前问题：** `backend/src/main/java/com/example/aml/dashboard/ReportExportService.java:64-68` 在 `aml_rule_hit` 左连接 `aml_rule_hit_transaction` 后使用 `count(h.id)`；一次 R002/R003 命中可关联多笔交易，因此导出的“命中数量”被连接行放大。现有 `CoreWorkflowIntegrationTest.java:106-113` 未覆盖这种导出。
3. **修改目标：** “命中数量”严格等于日期区间内不同 `aml_rule_hit.id` 数；“涉及客户数”“涉及交易数”、CSV 列名/顺序及其他三类报表不变。R001–R003 的规则执行和预警生成逻辑完全不动。
4. **涉及文件：** 必改 `backend/src/main/java/com/example/aml/dashboard/ReportExportService.java`；新增 `backend/src/test/java/com/example/aml/dashboard/ReportExportServiceTest.java` 和 PostgreSQL 专项集成测试，或扩展现有 `CoreWorkflowIntegrationTest.java` 与 `KycAndRulePostgresIntegrationTest.java`。`ReportController.java`、`frontend/src/views/DashboardView.vue` 仅作回归核对。
5. **API：** 不新增、不改接口；仍为 `GET /api/reports/RULE_HITS/csv?from=YYYY-MM-DD&to=YYYY-MM-DD`，沿用 `REPORT_READ` 权限及现有 CSV 响应。`X-Report-Rows` 表示输出规则行数，不应误改为命中总数。
6. **数据库：** 不变更。现有 `aml_rule`、`aml_rule_hit`、`aml_rule_hit_transaction` 足够；若后续因性能需要索引，应另开任务并新增 Flyway 迁移，不编辑历史脚本。
7. **开发步骤：** 先写一条命中对应多交易的失败测试；局部将命中聚合改为 `count(distinct h.id)` 或等价子查询；核对零命中规则、日期范围和其他计数字段；不扩展导出架构，不修改 Drools 或 R001–R003 的执行路径。
8. **单元测试：** 使用现有 JUnit 5/Mockito 对模拟查询结果检查 CSV 表头、列顺序、UTF-8/BOM 与转义，以及导出审计调用；SQL 聚合正确性必须留给真实数据库集成测试，不能用模拟结果宣称已修复。
9. **集成测试：** Testcontainers PostgreSQL + Flyway 中建立一条命中关联三笔交易、另一条命中关联一笔交易的隔离样本，调用真实导出 API 并解析 CSV，断言命中数 2、涉及交易数 4；再测零命中规则、日期边界、`REPORT_READ`/403 和导出审计。运行现有默认 R001–R003 联合执行测试，确认规则结果/幂等预警不变；最后运行完整 `mvn -B test`。
10. **前端验证：** 不预设修改 `DashboardView.vue`；在隔离环境点击现有“规则命中报表”下载入口，打开 CSV 核对数字、中文及文件名，并回归其他三类导出。浏览器环境不可用则只记录未验证，不用静态页面代替。
11. **完成标准：** CSV 命中数与 PostgreSQL `count(distinct h.id)` 一致；多交易关系不再放大数字，涉及交易数仍按交易去重；接口、权限、审计及 R001–R003 联合执行回归均通过并留下命令和结果。
12. **回滚方案：** 独立提交，可回退该局部查询改动而不触及业务数据；但旧口径错误会重新出现，实际优先前向修正。已下载的历史 CSV 不应改写或删除，文档标明历史口径差异。无需数据库回滚。
13. **预计工作量：** 0.5～1 个开发日，不含 Docker 环境恢复。

## AML-UPG-003：客户/账户分页与错误状态（B / P2）

1. **任务编号：** `AML-UPG-003`。
2. **当前问题：** `frontend/src/views/CustomersView.vue:42-45`、`AccountsView.vue:18-26` 均固定请求 `size:100` 且没有翻页；账户页还将客户筛选和开户选择器固定为前 100 位客户（`AccountsView.vue:44,55`）。超过 100 条时，较早记录无法从列表/选择器找到。失败时只有 `frontend/src/api/http.ts:4` 的瞬时 toast，页面可能继续显示过期列表。后端 `CustomerController.java:17-21`、`AccountController.java:16-20` 已支持 `page/size`。
3. **修改目标：** 客户与账户列表可翻页、搜索和重试；空数据与请求失败明确区分。开户客户选择器能通过已有客户搜索 API 找到第 101 位以后客户，且从客户页跳转的预选客户不丢失。新增/编辑/状态变更只在 API 成功后提示成功。
4. **涉及文件：** 必改 `frontend/src/views/CustomersView.vue`、`frontend/src/views/AccountsView.vue`；扩展 `frontend/e2e/aml-workflows.spec.ts`。后端 `CustomerController.java`、`CustomerService.java`、`AccountController.java`、`AccountService.java` 原则上只核对契约；可扩展 `backend/src/test/java/com/example/aml/customer/CustomerServiceTest.java`、`account/AccountServiceTest.java`。不重构全局 `http.ts`。
5. **API：** 不新增、不修改后端；复用 `GET /api/customers?keyword=&page=&size=`、`GET /api/customers/{id}`、`GET /api/accounts?customerId=&page=&size=`。前端读取已有 Spring `Page` 的 `content`、`totalElements` 等字段；`size` 保持后端允许的 1～100，不伪装一次加载全量。
6. **数据库：** 不变更；使用现有 `aml_customer`、`aml_account`、`aml_account_customer`。若发现索引性能瓶颈，先测量，再另立新 Flyway 迁移任务，不修改 V1–V7。
7. **开发步骤：** 为两页增加页码、页大小、总数、加载和持久错误状态；搜索或客户筛选变化时回到第一页，避免旧请求覆盖新结果；账户页把账户列表加载与客户候选加载分开，客户选择改为带关键字的远程搜索，并通过已有详情 API 保留路由预选客户；失败时显示“数据未更新/重试”，不得把旧数据当新结果。保持原有页面风格、路由和业务按钮。
8. **单元测试：** 项目 `frontend/package.json:6-10` 只有构建和 Playwright，没有前端单测框架；本任务不为此引入 Vitest。可扩展现有 Java `CustomerServiceTest`、`AccountServiceTest` 验证分页参数、筛选和最大页大小契约；Vue 状态交互由现有 Playwright 断言承担。
9. **集成测试：** 隔离 PostgreSQL 中以虚构编号建立至少 101 位客户及足够账户，验证 `page=0/1`、`totalElements`、关键字查询与客户关联筛选的 API 结果；权限仍按 `CUSTOMER_READ`、`ACCOUNT_WRITE` 校验。现有客户—KYC—账户主流程继续通过；无须改 Flyway。若 Docker 不可用，先跑不依赖 Docker 的服务测试，PostgreSQL 验收保持待验证。
10. **前端验证：** `frontend/` 运行 `npm run build`；通过项目已有 `scripts/run-frontend-e2e.ps1` 启动隔离 PostgreSQL/后端/Edge，在现有三条浏览器测试中增加第 101 位客户与账户的翻页/搜索、开户选择、空态、403/网络失败及重试断言。用随机虚构编号防重复，保留现有三条主流程，不能连接生产库。`playwright.config.ts:3-6` 的隔离环境守卫不得绕过。
11. **完成标准：** 第 101 位客户/账户可在界面找到并正确关联；筛选、翻页、返回与预选客户稳定；加载失败不显示伪成功，重试恢复；前端构建、后端分页检查、隔离浏览器主流程有实际本轮记录。
12. **回滚方案：** 将本任务的独立 Vue/测试提交回退即可恢复旧界面，不影响已写入客户和账户数据；但前 100 条限制会重新出现，回退后应在已知问题中明确标注。无数据库结构或数据回滚。
13. **预计工作量：** 1～2 个开发日；若 Edge/Docker 环境不可用，等待时间另计。

## 推荐执行顺序与验证纪律

**建议顺序：`AML-UPG-001` → `AML-UPG-002` → `AML-UPG-003`。** 第一项修访问控制，影响安全边界；第二项修报表错误数字，范围局部；第三项改善大于 100 条数据时的可用性。三者无代码依赖，可以各自提交；顺序只是风险优先级。PostgreSQL/Docker 是前两项完整验收和第三项浏览器验收的共同环境前提，不是任务之间的依赖。若环境暂不可用，先完成可执行的单元测试与构建，但不将任一项标为“已验收”。

每项开始前记录 `git status`，只修改本任务列出的文件；每项完成后运行定向测试、`backend/` 的 `mvn -B test`（JDK 21）、`frontend/` 的 `npm run build`，受影响时用 `scripts/run-frontend-e2e.ps1` 验证隔离浏览器流程。当前 `backend/pom.xml:41-47` 仅配置 Surefire，未见 Failsafe；若后续配置变化再补 `verify`。把命令、测试数量、失败原因与环境阻塞写进对应验收记录；只在测试真实通过后更新完成状态。与每项直接相关的说明书状态随提交同步，历史验收日期保留。
