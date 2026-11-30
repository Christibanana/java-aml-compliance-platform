# AML-UP-008：自动规则检测可行性核查与阻塞记录

日期：2026-11-30。状态：**未实现、未验收、未提交**。本记录不把分析或历史手动检测视为自动调度功能。

## 真实现状

- `backend/src/main/java/com/example/aml/AmlApplication.java` 未启用 Spring 调度；后端源码中无 `@Scheduled`、定时任务配置或自动检测入口。现有 `POST /api/rules/execute` 仅供具有 `RULE_EXECUTE` 权限的用户手动执行，应保留。
- `RuleExecutionService.execute` 已复用 Drools、启用规则配置、版本、命中和预警。`RuleExecutionStateService` 把单次规则执行的 RUNNING、COMPLETED、FAILED 及起止时间、处理数、命中数写入 `aml_rule_execution`，失败状态通过独立事务保留。每条规则在业务事务内 `select ... for update`，命中键与数据库唯一约束防止**相同事实集合**的重复命中。这些机制可复用，但不是调度任务的游标、租约或跨实例协调。
- `GET /api/rules/executions` 与 `frontend/src/views/RulesView.vue` 已有最近执行记录表；本任务不应再创建一套重复页面。若实施自动调度，可在原表补执行来源、结束时间和非敏感失败摘要。
- R001 查询截至执行时刻的历史大额交易；R002/R003 只查询以 `asOf` 为终点的分钟/小时窗口。交易持久化保留 `transaction_time` 与 `created_at`，可区分业务发生时间和入库时间，但当前规则服务没有基于入库时间的补偿游标。导入很晚的交易落在现时窗口外时，单纯定时执行会漏检。
- R002/R003 命中键含窗口内交易 ID 集合的哈希。窗口重叠或迟到数据改变集合后，重跑可能产生新的命中和预警；现有唯一约束只防**完全相同**集合，不保证同一异常活动只出现一条预警。因此不能宣称简单 `@Scheduled` 已满足并发和重复预警要求。

## 本轮测试

`backend/` 使用项目 JDK 21 执行 `mvn -q '-Dtest=RuleExecutionReliabilityTest,DroolsRuleEvaluatorTest,RuleParameterValidatorTest' test`：6/6 通过，0 失败/错误，属于现有手动规则 H2/单元基线，**没有自动调度测试**。`docker version --format '{{.Server.Version}}'` 超时无响应后手动中断；本轮未运行 PostgreSQL 锁、并发、迟到数据或浏览器测试。此前测试通过数字不替代本轮自动任务验收。

## 实施前必须确定的边界

建议维持**单应用实例**，自动检测默认关闭，周期和迟到补偿范围由环境变量控制；使用现有规则服务和 `aml_rule_execution` 记录每次运行，补持久化进度、数据库互斥及崩溃后失败恢复。成功后才推进游标；失败保留错误类别并允许重试。若要保证任意历史时间的晚到交易不漏检，则必须设计事件时间回放及同一活动的命中/预警归并，不能以有限天数回看冒充无限保障。采用有限补偿期时，超期数据必须显式标记为待人工重检，不能静默略过。

当前工作树仍混有 AML-UP-004～007 未提交记录，V10 迁移尚未跟踪；如新增进度/锁表，需先确定迁移顺序，不能改写已有 V10。Docker 无响应时也无法验收可靠数据库锁。待确认迟到交易保障范围、整理前序迁移并恢复隔离 PostgreSQL 后，再实施并测定时、手动/自动并发、重复执行、失败恢复和窗口重叠；自动任务不得关闭预警、认定违法或提交监管报告。

## 独立验收复核（2026-11-30）

- 任务编号：AML-UP-008。代码搜索再次确认没有调度入口、调度配置、进度游标或调度专项测试；本任务没有新增 API、Flyway 迁移、业务 Java/Vue 文件或调度按钮。手动执行和执行记录页面属于原有功能，不计为本任务交付。
- `git diff --check` 通过；暂存区为空。工作树已有 AML-UP-004～007 及其他未提交文件，不能把 `git diff --stat` 的 41 个已跟踪文件变化或未跟踪 V10 迁移归于 AML-UP-008。抽查认证、预警、工作台和规则路由未发现本任务新引入的权限、事务或占位逻辑；这不等于对混合工作树完成全面安全验收。源码范围未检出私钥头或常见云密钥标记，未发现本任务新增敏感文件。
- 项目 JDK 21 下在 `backend/` 执行 `mvn -q clean verify`：Surefire 共运行 **61 项，0 项断言失败、16 项环境错误、0 跳过**；16 项均属四个 Testcontainers PostgreSQL 测试类，原因是 `Could not find a valid Docker environment`。编译已执行，但完整验证失败，Flyway、真实 PostgreSQL 事务/锁和本任务数据库行为均未验收。POM 只有 Surefire、没有 Failsafe 阶段配置，不能另称集成测试已由 Failsafe 执行。
- 排除四个 PostgreSQL 类后执行 `mvn -q '-Dtest=*,!AuthPostgresIntegrationTest,!KycAndRulePostgresIntegrationTest,!ReportCenterPostgresIntegrationTest,!UserAdministrationPostgresIntegrationTest' verify`：**45/45 通过，0 失败/错误/跳过**。包括既有核心流程与规则单元/H2 回归，但不覆盖自动调度，也不能替代 PostgreSQL。
- `frontend/` 执行 `npm run build`：类型检查与 Vite 构建通过；仅有大包体警告。`npm run test:e2e -- --list` 发现 **5 项**浏览器用例，但 Docker 无法提供隔离数据库及后端，实际执行 **0 项**。项目没有独立前端单元测试脚本；本轮没有重新安装依赖。

| 核心业务回归项 | 本轮结论 | 证据边界 |
|---|---|---|
| 登录与权限、客户、账户、CSV 交易导入 | 通过（非 PG）；PG 未执行 | 45 项非 PG 测试含 `CoreWorkflowIntegrationTest`，不是实际部署的 HTTP/浏览器复验 |
| R001–R003、预警、案件 | 通过（非 PG）；PG 未执行 | 规则单元/H2 与核心流程覆盖；真实 PostgreSQL 锁和联合执行本轮未重跑 |
| 模拟名单筛查、风险评分、CSV 导出 | 通过（非 PG）；PG 未执行 | 核心流程的模拟提供者和内部导出路径；真实名单服务不适用 |
| AML-UP-008 自动检测 | 未实现 | 无调度代码、API、进度表或自动任务测试，不能标为通过 |

- 三份现有 LaTeX 工程经 XeLaTeX 双遍重编译，分别生成 30、26、21 页可解析的 A4 PDF；抽取文本可见中文和目录，抽看目录页排版正常。此次无调度功能、无新页面和新截图，故不改写三份正文，也不覆盖此前工作树中已修改但未提交的交付 PDF。未做逐页视觉检查，不能宣称所有旧截图仍与当前页面一致。
- Git 分支为 `feature/aml-v1.2`，当前 HEAD `b18f7b6`；包含既有有效认证修复分支的提交，但当前工作树并不干净。**本任务未提交、未推送、未合并，也不建议进入下一功能任务或合并 main。**先确定迟到数据保障策略，恢复 Docker/隔离 PostgreSQL，整理前序未提交迁移，再实施并独立测试自动调度。
