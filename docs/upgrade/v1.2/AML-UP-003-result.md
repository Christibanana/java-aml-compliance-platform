# AML-UP-003：预警命中解释与检测证据结果

日期：2026-11-29；分支：`feature/aml-v1.2`。仅增强现有 R001–R003 的命中证据，不改规则判断、Drools 模板、阈值、预警状态机或外部服务。

## 修改与依据

原 `RuleExecutionService` 的 `RuleEvaluationFact` 已计算指标、阈值和窗口，但 `aml_rule_hit` 只保存版本、文字解释与交易关系；预警详情无法可靠重现命中时参数。Flyway V9 为命中表新增 `metric`、`threshold_value`、`parameters_json`、`window_start`、`window_end`，只在新命中生成时写入。旧行保持空值，不从现行配置反推。

`RuleExecutionService.java` 在原命中事务内固化事实和当前规则版本参数；`AlertQueryService.java`、`AlertDetail.java` 从原命中、执行、规则、预警及关联交易表提供详情 `evidence`。检测时间取命中创建时间，`scope` 表示该次执行的规则/版本范围；规则名称来自现行规则表，指标、阈值、参数和窗口来自不可被规则版本编辑覆盖的命中快照。旧记录或无法解析的参数返回 `complete=false`。`AlertsView.vue` 按 R001 单笔金额、R002 窗口笔数、R003 窗口累计金额展示，旧证据提示不完整，并注明预警只是调查线索。

## 实际验证

| 命令 | 结果 |
|---|---|
| JDK 21、Docker/Testcontainers PostgreSQL：`mvn.cmd -B -Dmaven.repo.local=<本机仓库> -f backend/pom.xml '-Dtest=KycAndRulePostgresIntegrationTest' test` | **5/5 通过**；空库 Flyway 至 V9。十笔虚构交易核对三条指标/阈值、关联交易数、参数快照、重复执行、版本变更后历史不变、403、旧证据降级。 |
| 同环境：`mvn.cmd -B -Dmaven.repo.local=<本机仓库> -f backend/pom.xml test` | **52/52 通过**，0 失败/错误/跳过；日志 `backend/alert-evidence-test.log`（本地生成，不入库）。 |
| `frontend/`：`npm.cmd run build` | **通过**，含 vue-tsc；原有大 chunk 警告仍在。 |
| `scripts/run-frontend-e2e.ps1 -JavaHome <项目内 JDK 21>` | **3/3 通过**；一次性 PostgreSQL、随机凭据和合成数据。第三条实际打开预警并断言金额/参数。截图 `docs/optimization/screenshots/frontend-e2e-r001-alert.png`；日志 `backend/alert-evidence-e2e.log`（不入库）。 |
| 原有 XeLaTeX 工程双遍编译三份 PDF | **通过**：项目说明书 29 页、系统操作手册 26 页、系统部署手册 21 页；文本提取可查到 V9，操作手册的预警说明与实际截图已渲染抽检，最终日志无 overfull 或致命错误。文件位于 `latex/output/`。 |

首次全量测试时 Docker daemon 未运行，Testcontainers 初始化失败：52 项中 11 个环境错误，0 断言失败，不能算通过；启动 Docker Desktop 后重新执行上述专项和完整命令并通过。此失败未删除或覆盖为成功记录。

中断后继续验收时，又在最终源码上执行完整 `mvn.cmd ... test`，2026-11-29 22:26（Asia/Shanghai）再次 **52/52 通过**。首次重跑前端命令把日志误写到不存在的 `frontend/frontend/` 路径，PowerShell 在 npm 启动前报错，不能视为构建成功；改为在 `frontend/` 内输出到 `alert-evidence-build.log` 后 `npm.cmd run build` **通过**。三条浏览器用例与截图来自同日此前的隔离运行，源码未在该运行后再改业务行为。

## 边界与回退

V9 前历史命中没有结构化证据，页面明确提示，不回填猜测值。真实旧库原位迁移、并发规则执行压力、生产性能和法律监管适用性未验证。若需回退应用，应保留 V9 与旧命中历史，不改写已应用迁移；新字段可由旧版忽略，后续结构回退须用新迁移并评估已写入证据。此次不扩展 R004–R008，也不修复既有 RULE_HITS CSV 计数问题。

README、规则/预警任务手册、API 说明、功能矩阵、v1.2 管理记录及三份原有 LaTeX 源/PDF 已同步；运行截图来自隔离浏览器环境，不含真实金融数据。
