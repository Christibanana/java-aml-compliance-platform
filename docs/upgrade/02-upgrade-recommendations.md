# Java AML 下一阶段升级建议

编制日期：2026-11-05。依据：`docs/upgrade/01-current-system-audit.md` 与本仓库现有源码。用途是课程展示与技术学习，不以商业银行生产系统为目标。以下均为**建议，不是已实现功能或已发布版本**；本阶段没有修改业务代码、数据库或现有手册。工作量按熟悉项目的 1 名开发者估计，不含 Docker 故障修复或外部依赖下载等待。

交付状态提示：编制后已实施其中的 `AML-UPG-001`（旧 JWT 状态校验），详见 `docs/upgrade/tasks/AML-UPG-001-result.md` 和 `docs/upgrade/05-regression-test-report.md`；其他建议仍为候选，不因本文件归档而视为完成。

分类：**A 真实缺陷**、**B 已有功能的完善**、**C 可选新功能**。P0 是已经由代码确认、影响安全或数据正确性的缺陷；P1 是可靠性/业务闭环问题；P2 是体验和演示改进；P3 是当前不必要的新功能。标注“代码确认、运行待复现”的问题不能冒称已在 PostgreSQL 上复现。路径前缀 `J/` 指 `backend/src/main/java/com/example/aml/`，`T/` 指 `backend/src/test/java/com/example/aml/`，`V/` 指 `frontend/src/views/`。

## 优先推荐表

| 排名 | 优化项目 | 证据 | 工作量 | 风险 | 推荐理由 |
|---|---|---|---|---|---|
| 1 | 旧 JWT 遵守锁定/禁用状态（A/P0） | `J/security/JwtAuthenticationFilter.java:20`、`PlatformUserDetailsService.java:17` | 0.5–1 天 | 中 | 安全边界缺口，改动集中，可用真实 PostgreSQL 验证 |
| 2 | RULE_HITS CSV 命中数去重（A/P0） | `J/dashboard/ReportExportService.java:64-73` | 0.5–1 天 | 低 | 多交易命中会放大报表数字，修正范围小、教学演示可直观看到 |
| 3 | 统一预警趋势日期时区（B/P1，先复现） | `J/dashboard/ReportRange.java:6-15`、`DashboardService.java:33-40` | 0.5–1 天 | 中 | 代码使用两套时区口径；先用 PostgreSQL 边界样本确认实际影响 |
| 4 | 预警分派/审核/升级并发保护（B/P1） | `J/alert/AlertService.java:32-60,64-77` | 1–2 天 | 中 | 保住既有状态机和历史链，不扩展新状态 |
| 5 | 客户/账户列表分页与持久错误状态（B/P2） | `V/CustomersView.vue:43-45`、`AccountsView.vue:19-26` | 1–2 天 | 低 | 数据超过 100 条后页面不完整；老师演示时更容易定位和恢复错误 |

推荐 1–5 为下一轮主线。它们各自可在 1–3 天内独立完成并验收；不要同时启动全部工作。其余候选项有价值，但在基础安全、统计正确性和 Docker 运行复验之前不应抢占主线。

## 推荐项的具体实施

### 1. 旧 JWT 遵守锁定/禁用状态（A / P0，推荐）

**当前问题与代码证据：** `J/security/PlatformUserDetailsService.java:13-17` 已将用户状态装入 `UserDetails`，但 `J/security/JwtAuthenticationFilter.java:18-21` 直接创建已认证 token，未检查 `isEnabled()`、`isAccountNonLocked()`；当前 `T/auth/AuthPostgresIntegrationTest.java:80-105` 只测锁定后重新登录。代码级缺陷已确认，旧 JWT 访问尚无在线复现记录。

**修改目标与方案：** 保持原有五次失败/15 分钟到期策略不变；每次 Bearer 请求加载用户后先检查 enabled、accountNonLocked、accountNonExpired、credentialsNonExpired，仅全部有效时写入 `SecurityContext`，否则保持匿名并返回现有 401，不泄露账户状态。不要把密码或 token 写入日志。

**Java：** 修改 `J/security/JwtAuthenticationFilter.java`，必要时抽取状态判断方法；扩展 `T/auth/AuthPostgresIntegrationTest.java`。**Vue：** 无必须修改文件；`frontend/src/api/http.ts` 现有 401 清理令牌逻辑应继续工作。**数据库迁移：** 不需要。**新增 API：** 不需要。

**测试：** 真实 PostgreSQL 上先取得 JWT，再以错误密码锁定账号/将账号禁用，分别用旧 JWT 请求有权限的只读 API；到期自动解锁后验证既有登录规则；无效签名/过期 token 回归。**验收：** 锁定或禁用后旧 JWT 均为 401、不能写业务数据；正常账号仍可访问；失败计数与审计不回归。**预计工作量：** 0.5–1 天。**修改风险：** 中，可能误伤合法 token 或权限加载；需要真实 DB 复验。**对现有功能影响：** 旧 token 会按当前账号状态即时失效，属于预期安全行为，前端跳转登录页。

### 2. RULE_HITS CSV 命中数去重（A / P0，推荐）

**当前问题与代码证据：** `J/dashboard/ReportExportService.java:64-73` 关联 `aml_rule_hit_transaction` 后用 `count(h.id)`，而 R002/R003 单次命中会关联多笔交易（`J/rule/RuleExecutionService.java:180-191`），导致导出“命中数量”按关联行倍增。`T/CoreWorkflowIntegrationTest.java:106-113` 没有覆盖此多交易导出。

**修改目标与方案：** 只更正规则命中 CSV 的计数表达式为 `count(distinct h.id)` 或先按命中 ID 聚合；保持“涉及交易数”为 `count(distinct transaction_id)`，空规则显示 0，日期区间逻辑不变。无需重写报表模块。

**Java：** 修改 `J/dashboard/ReportExportService.java`；新增/扩展报表集成测试。**Vue：** 无需改 `V/DashboardView.vue`，既有下载入口可沿用。**数据库迁移：** 不需要。**新增 API：** 不需要，仍为 `GET /api/reports/RULE_HITS/csv`。

**测试：** 在隔离 PostgreSQL 中插入 1 条规则命中关联 3 条交易，再加 1 条单交易命中，对比 CSV 命中数=2、涉及交易数=4；验证空结果、日期边界和 CSV 转义。**验收：** CSV 数值与 `select count(distinct h.id)` 一致，其他三类导出不变。**预计工作量：** 0.5–1 天。**修改风险：** 低，查询局部改动；可能影响历史导出数字，需注明此前错误口径。**对现有功能影响：** 下载入口和字段不变，只修正错误数值。

### 3. 统一预警趋势日期时区（B / P1，先复现，推荐）

**当前问题与代码证据：** `J/dashboard/ReportRange.java:6-15` 用 `Asia/Shanghai` 生成日期区间，`J/dashboard/DashboardService.java:33-40` 用 `cast(created_at as date)` 按数据库会话时区分组。若数据库会话为 UTC 或其他时区，边界附近预警可能被计入错误日期；本轮未做跨时区运行复现。

**修改目标与方案：** 业务日期统一按 `Asia/Shanghai`；在 PostgreSQL 端明确转换后再分组，查询区间仍使用 UTC Instant。先用两个接近午夜的样本写失败测试，再选择与 H2 测试兼容的实现，不要为兼容 H2 把全量预警拉到 JVM 逐条聚合。保留既有响应结构。

**Java：** 修改 `J/dashboard/DashboardService.java`，必要时调整 `ReportRange.java`；新增跨时区集成测试。**Vue：** 无需改 `V/DashboardView.vue`。**数据库迁移：** 不需要；如性能实测显示索引问题再单独迁移。**新增 API：** 不需要，仍为 `GET /api/dashboard`。

**测试：** PostgreSQL 会话分别设 UTC/Asia-Shanghai，在上海时间 00:00 前后插入预警，比较每天计数与区间总数；运行原 H2 测试验证 SQL 兼容或为该查询改用 PostgreSQL 专项测试。**验收：** 不论会话时区，返回日期和计数相同且与业务区间一致。**预计工作量：** 0.5–1 天。**修改风险：** 中，SQL 方言/H2 兼容和既有图表口径变化。**对现有功能影响：** 图表结构不变，边界日期统计可能被纠正。

### 4. 预警分派/审核/升级并发保护（B / P1，推荐）

**当前问题与代码证据：** `J/alert/AlertService.java:32-60,64-77` 先读状态再更新，读取没有 `FOR UPDATE` 或版本条件；`J/casework/CaseService.java:81-91` 已示范行锁。单线程状态机存在，但两人同时分派/升级的结果未专项验证。

**修改目标与方案：** 对分派、流转和升级统一锁定预警行，在同一事务内重读状态、校验、写历史与审计；保留 `aml_case_alert.alert_id` 唯一约束兜底。避免在同类内部调用 `@Transactional` 方法时误以为有新的代理事务；本项不改变预警状态或权限定义。

**Java：** 修改 `J/alert/AlertService.java`，必要时调整 `AlertQueryService.java`；新增真实 PostgreSQL 并发测试。**Vue：** `V/AlertsView.vue` 只需在冲突时刷新详情/显示明确失败提示，不新增按钮。**数据库迁移：** 原则上不需要；若采用乐观锁版本条件，沿用 `aml_alert.version`，不另建表。**新增 API：** 不需要。

**测试：** 两线程同时将同一预警转为不同状态、同时升级；断言只有一个合法最终状态/一个案件，历史与审计和最终状态一致；重跑现有 `AlertServiceTest`、核心流程。**验收：** 无覆盖写、无重复案件，失败方收到可解释的业务冲突；既有单人操作顺序不变。**预计工作量：** 1–2 天。**修改风险：** 中，锁顺序与等待时间需验证；避免扩大事务到外部调用。**对现有功能影响：** 正常流程不变，并发冲突会被明确拒绝而不是静默覆盖。

### 5. 客户/账户列表分页与持久错误状态（B / P2，推荐）

**当前问题与代码证据：** `V/CustomersView.vue:43-45`、`V/AccountsView.vue:19-26` 固定请求 `size:100`，未向用户暴露翻页；加载失败只触发 `frontend/src/api/http.ts:4` 的短暂 toast，旧列表可能仍留在屏幕。后端 `J/customer/CustomerController.java:17-22`、`J/account/AccountController.java:16-22` 已返回分页结果。

**修改目标与方案：** 复用后端 `page/size/totalElements`，加入统一分页、查询重置页码、加载/空数据/持久错误+重试状态；请求失败时保留或清空旧数据须明确标示“数据未更新”。不改路由和全局视觉语言。

**Java：** 预计无需改 Controller/Service，仅在测试中核实分页契约。**Vue：** 修改 `V/CustomersView.vue`、`V/AccountsView.vue`，必要时抽取已有样式组件而非重构全站。**数据库迁移：** 不需要。**新增 API：** 不需要。

**测试：** 前端构建；后端分页 MockMvc/现有服务测试；在隔离浏览器库生成超过 100 条合成客户/账户，验证翻页、搜索、空态、403/网络失败后重试。可在原 3 条 E2E 中扩展断言，不增加复杂测试平台。**验收：** 第 101 条记录可查询，失败不误显示“加载成功”，成功操作反馈仍在 API 返回后出现。**预计工作量：** 1–2 天。**修改风险：** 低，主要是分页参数与列表状态同步。**对现有功能影响：** 现有新增/编辑/开户入口不变，列表展示更完整。

## 其他候选（有依据，但不进入本轮前五）

### 6. KYC 到期复核清单（B / P2，可后做）

**当前问题与代码证据：** `J/customer/KycService.java:42-56,94-99` 到期状态只在读取时派生、下次提交才写入历史；`V/CustomersView.vue:140-152` 可看单个客户到期时间，没有待复核列表。**修改目标与方案：** 增加只读的“未来 30 天到期/已到期”分页清单，经理可筛选并进入现有 KYC 弹窗；不自动改变风险等级、不发送外部通知。**Java：** 扩展 `KycController.java`/`KycService.java` 或新增小型查询 Service。**Vue：** `CustomersView.vue` 增加清单入口/标签。**数据库迁移：** 先不需要，数据量实测后再考虑 `expires_at` 索引。**新增 API：** 建议 `GET /api/kyc/due?days=30&page=0&size=20`，须 `KYC_REVIEW`。**测试：** PostgreSQL 过期/临期边界、权限和分页；浏览器页面导航。**验收：** 虚构客户到期后出现在清单，审核历史不丢失。**预计工作量：** 2–3 天。**修改风险：** 中，时区与“到期”定义需先固定。**对现有功能影响：** 只读扩展，不改现有提交/审核状态机。当前不推荐的原因是现有单客户复审已可演示，先修安全和统计更划算。

### 7. KYC 演示来源标记纠偏（A / P1，先做数据约定）

**当前问题与代码证据：** `J/customer/KycService.java:54-57` 接收任意摘要，却无条件写 `source='SYNTHETIC'`；`V/CustomersView.vue` 的文字提示不能保证输入为合成信息，见审查报告第 6 节。**修改目标与方案：** 不再把用户输入自动宣称为“已验证的合成数据”；新记录用明确的“用户声明用于演示、未技术核验”来源标记，并更新提示与历史数据解释。不能靠正则宣称识别所有真实身份信息。**Java：** `KycService.java`、必要时 `KycController.java`。**Vue：** `CustomersView.vue` 加简短输入提示/确认。**数据库迁移：** `source` 已为文本列，不必为新增标记迁移；若统一历史值，必须新 Flyway 迁移且保留可追溯解释，不能直接改写历史事实。**新增 API：** 不需要。**测试：** 提交后查来源标记、历史记录和审计；恶意/真实样式文本不被记录为“已核验合成”。**验收：** 页面、API、数据库和手册均不对数据真实性作虚假保证。**预计工作量：** 1–2 天。**修改风险：** 中，命名与历史语义需项目负责人确定。**对现有功能影响：** 审核流程不变，数据模式文案更诚实；待定数据约定后实施。

### 8. R001 大额交易增量/分批执行（B / P1，测量后做）

**当前问题与代码证据：** `J/rule/RuleExecutionService.java:119-136,73-85` 的 R001 按金额阈值查询截至执行时的所有历史交易并整体建事实/ID 集；R002/R003 已有时间下界，不应误改它们。**修改目标与方案：** 在保持相同命中集合和幂等键的前提下，对 R001 做数据库游标/分页或已处理增量扫描；先用合成大量交易量化内存和耗时，再确定方案。**Java：** `RuleExecutionService.java`、`RuleExecutionStateService.java`（若需进度）。**Vue：** `RulesView.vue` 只显示已有执行状态，原则上无需修改。**数据库迁移：** 取决于测量结果，可能新增索引/高水位字段，不能预先承诺无需迁移。**新增 API：** 原则上不需要。**测试：** 与旧算法对同一数据集逐条比较 R001 命中、重复执行预警和 FAILED 记录；PostgreSQL 大样本。**验收：** 结果一致，内存/时长改善只填写实测数字。**预计工作量：** 2–3 天起，超过则单独排期。**修改风险：** 中高，错误高水位会漏扫回填交易。**对现有功能影响：** 不应改变 R001 教学阈值或 R002/R003 窗口；本轮不推荐直接开工。

### 9. 验收文档与演示脚本同步（B / P2，随每版必做）

**当前问题与代码证据：** `docs/audit/feature-verification-matrix.md:31` 的 Compose“已验证”与 `docs/optimization/kyc-closure-report.md` 的镜像构建待验证并列；`README.md:12` 的 42/42 和 3/3 是 2026-10-30 历史结果，不是 2026-11-05 本轮结果。**修改目标与方案：** 将每项声明附日期、测试层次和截图来源；按“登录→虚构客户/KYC→账户→CSV→默认规则→预警→案件”保留一页演示清单，不重写全部手册。**Java：** 无业务 Java 修改。**Vue：** 无业务 Vue 修改。**数据库迁移：** 不需要。**新增 API：** 不需要。**测试：** 核对源码路径、实际命令、PDF 编译/文字抽取、截图与独立测试库。**验收：** README、矩阵、手册、LaTeX/PDF 同一版本口径，不把历史通过写成当日通过；演示步骤可复现。**预计工作量：** 0.5–1 天，随每个版本收尾。**修改风险：** 低，主要防止遗漏历史记录。**对现有功能影响：** 不改运行行为，提高老师验收可读性。它是各版本的交付门槛，而非独立抢占修复优先级的功能开发。

### 10. 演示默认配置防误用（B / P1，部署前做）

**当前问题与代码证据：** `backend/src/main/resources/application.yml:4-5,17-19,34-35` 及 `J/config/DemoDataInitializer.java:7-18` 有公开演示默认值；`README.md:56` 已限定本地使用。它们不是泄露的真实秘密，但若共享部署沿用会有风险。**修改目标与方案：** 使非 dev 环境缺少 JWT/数据库凭据时启动失败；演示初始化仅在 dev/test 可用，README 明确生成随机值步骤。**Java：** `J/config/DemoDataInitializer.java`、必要时 `security/JwtProperties.java`。**Vue：** 无需修改 `V/LoginView.vue`，仅保留安全登录提示。**数据库迁移：** 不需要。**新增 API：** 不需要。**测试：** dev 可启动，非 dev 缺配置拒启，显式配置后启动；验证日志不回显密钥。**验收：** 教学演示方便，但共享环境不能默默使用公开默认凭据。**预计工作量：** 1–2 天。**修改风险：** 中，会改变现有 Compose 默认启动体验，须先确认课程演示方式。**对现有功能影响：** 本地 dev 不变，共享部署需显式配环境变量；不在当前五项内强推。

### 11. 联名账户后续关联（C / P3，需求明确后做）

**当前问题与代码证据：** `J/account/AccountService.java:48-60` 开户时只建一条 `aml_account_customer` 关系，`AccountController.java:16-31` 无后续添加共同持有人 API；这不是当前单人账户演示的故障。**修改目标与方案：** 若课程确实要求联名账户，增加关联/解除关系与持份总和规则，保持交易归属语义明确。**Java：** `AccountController.java`、`AccountService.java`、`AccountCustomerRepository.java`。**Vue：** `V/AccountsView.vue` 增加关联客户交互。**数据库迁移：** 既有关系表可用，可能需要约束迁移，先定持份规则。**新增 API：** 需 `POST/DELETE /api/accounts/{id}/customers`。**测试：** 多客户关联、持份/权限、交易筛选与审计的 PostgreSQL 测试。**验收：** 两位虚构客户可查询同一账户且统计不重复。**预计工作量：** 2–3 天以上。**修改风险：** 中高，会影响交易按客户归集与风险评分。**对现有功能影响：** 单人账户不变，但聚合口径需要同步审查；当前不推荐为凑功能数量实施。

## 取舍原则

六方面覆盖：**功能完善**看预警并发及 KYC 到期（候选 4、6）；**可靠性**看 JWT 状态、并发和 R001 容量（1、4、8）；**安全性**看旧 JWT、KYC 来源标记与演示配置（1、7、10）；**性能**看列表分页和 R001 分批（5、8）；**前端体验**看分页、空态与错误恢复（5）；**文档与演示**看历史证据口径和演示脚本（9）。上述编号为建议文档候选号，不表示这些事项已实施。

本轮不建议建设用户管理后台、完整监管报送、R004–R008 图规则、微服务拆分或真实名单/核心银行集成。这些属于新的需求和验收体系，不是修复当前教学闭环的必要条件。所有新功能都必须同时具备数据库/接口/页面/测试；若 Docker 不可用，PostgreSQL 和浏览器验收只能标“待验证”，不能以 H2 或历史截图代替。路线与退出条件见 `docs/upgrade/03-upgrade-roadmap.md`。
