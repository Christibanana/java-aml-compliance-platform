# AML-UP-006 独立 AML 统计报表中心：增量结果

日期：2026-11-30（Asia/Shanghai）。状态：**已实现，尚待最终 PostgreSQL 与浏览器复验；未标记验收通过**。本工作树原已包含未提交的 AML-UP-004/005；本任务未覆盖、清理或提交它们，也未修改历史 Flyway 迁移。

## 修改内容与依据

- 新增 `backend/src/main/java/com/example/aml/dashboard/ReportCenterController.java`、`ReportCenterService.java`。即时查询客户当前风险、交易、预警、案件与规则命中，不使用仅有表结构的 `aml_report` / `aml_report_generation`，也不生成监管报文。
- 客户风险是**当前快照**，不接受历史日期；交易按 `transaction_time`，预警新增按 `created_at`、关闭按 `aml_alert_history.occurred_at`，案件新增按 `created_at`、关闭按 `closed_at`，规则命中按 `aml_rule_hit.created_at`。日期在 Asia/Shanghai 选自然日，转换为 UTC 左闭右开边界，最长 366 天；“期间关闭”不冒充同期新增记录的完成率。案件平均调查小时仅统计已关闭且存在真实 `INVESTIGATING` 起点的案件。金额按币种各自 `sum(numeric)`，不跨币种相加；规则命中与其生成的预警分别计数。
- `frontend/src/views/ReportsView.vue` 加入独立导航与路由，按报表类型显示适用筛选、指标、图表、分页明细及 CSV，含加载、空数据、错误、403 和操作反馈。图表/明细均由同一筛选条件生成；客户风险没有日期控件，规则类型仅适用于预警/命中，状态仅适用于交易/预警/案件。
- 新旧 CSV 均复用 `CsvCell` 进行双引号转义和公式注入中和，UTF-8 BOM 输出，权限为后端 `REPORT_READ`，导出写审计；新中心 CSV 和明细共用查询条件，最多 5000 行，旧导出也限制为 5000 行。旧 `ReportExportService.ruleHits` 将关联多交易时放大的 `count(h.id)` 改为 `count(distinct h.id)`。
- 无新增数据库表或 Flyway 迁移。统计直接查询已有表。未改 R001–R003 语义、外部适配器或其他业务模块。

主要 API：`GET /api/reports/center/rule-types`、`GET /api/reports/center/{CUSTOMER_RISK|TRANSACTIONS|ALERTS|CASES|RULE_HITS}`、`GET /api/reports/center/{type}/csv`。具体参数和口径见 `docs/api/api-reference.md`。

## 实际测试与失败处理

| 项目 | 实际命令或方法 | 结果 |
|---|---|---|
| 后端编译 | `backend/` 执行 `mvn -q -DskipTests compile`（项目 JDK 21） | 通过；首次 `JdbcTemplate.query` lambda 重载歧义，显式指定 `RowCallbackHandler` 后通过。 |
| PostgreSQL 专项 | `mvn -q -Dtest=ReportCenterPostgresIntegrationTest test`，Testcontainers PostgreSQL 16.10，Flyway 空库 V1–V10 | **先前 2/2 通过**。此前三轮失败依次为测试夹具 `Instant` 无 JDBC 类型、SQL 别名 `day` 为保留字、误把旧规则 CSV 的 8 条规则行数预期成 1；均已修正后重跑。该通过发生于随后增加关闭预警去重查询及长偏移量之前。 |
| 非 PostgreSQL 回归 | `mvn -q '-Dtest=*,!AuthPostgresIntegrationTest,!KycAndRulePostgresIntegrationTest,!ReportCenterPostgresIntegrationTest,!UserAdministrationPostgresIntegrationTest' test` | **45/45 通过**，0 失败/错误/跳过；含新增筛选/上限单测 2 项，不等于全量后端测试。 |
| 前端类型与构建 | `frontend/` 执行 `npm run build`（含 `vue-tsc -b`） | 最新页面构建通过；Vite 有既有大分包警告，不是构建失败。 |
| Playwright 用例发现 | 隔离环境变量下 `npm run test:e2e -- --list` | 成功列出 3 个文件、5 条测试（含新报表用例）；仅证明可发现，不代表浏览器通过。 |
| 浏览器专项 | `scripts/run-frontend-e2e.ps1 -JavaHome <项目内 JDK 21> -TestSpec report-center.spec.ts` | **未执行用例**：Docker Compose 阶段长期无输出，后端打包与测试端口均未启动；手动终止后 `docker version` 仍无响应。新增用例尚无截图。 |
| 完整后端与完整浏览器回归 | 尚未实际完成 | **未执行**：Docker daemon 无响应，不能用 45 个非 PG 测试或此前 57/57、4/4 的历史记录替代。 |

PostgreSQL 专项使用唯一合成编号，验证两客户风险分布、上海时间边界、CNY 100 与 USD 5 分币种合计、预警新增 1 / 期间关闭 2、案件新增 1 / 关闭 2 / 平均调查 1.50 小时、规则命中 2 / 生成预警 1、旧规则汇总多交易去重、分页、CSV BOM/中文/公式中和、无权导出 403 和空数据。新增浏览器用例同样使用隔离库与随机虚构客户；尚未真正运行。

## 已知限制与后续验收

- 待 Docker 恢复后重新运行**最终代码**的 PostgreSQL 专项、完整 `mvn test` 和隔离浏览器脚本，核对新增截图；只有全量通过后再把矩阵状态提升为“本轮验证通过”。
- 现有 `aml_report` / `aml_report_generation` 仍未接入，系统只做即时内部统计与 CSV。无监管报送、定时报表、跨币种换算或历史客户风险重建。
- 客户风险快照包含当前记录，不能据其筛选过去日期；旧仪表盘四类 CSV 路由保持兼容，其客户风险导出也属于当前快照。
- 大范围导出已限制 5000 行和 366 天，但尚无大数据量性能基准；旧库原位升级、生产环境权限与审计合规性未验收。
- 同一报表请求中的指标、图表和明细以相同筛选执行多条聚合查询；高并发写入期间尚未使用统一快照隔离，数字可能短暂不完全同步，演示环境已知此边界。历史风险重建和多币种汇率换算均不在本任务范围。
- 由于工作树中已有 AML-UP-004/005 未提交修改，当前不创建混合提交，也不合并或推送。

## 文档与 PDF

已同步 README、API 参考、功能核验矩阵、进度/测试/已知问题、v1.2 记录，以及原有 `latex/project-report/main.tex` 和 `latex/user-manual/main.tex`。两份源码各以 XeLaTeX 双遍成功编译，输出到 `latex/output/01-项目说明书.pdf`（30 页）与 `latex/output/02-系统操作手册.pdf`（26 页）；部署手册未改。编译日志未见 overfull、缺字或未定义命令。当前 MiKTeX 的 PDF 查看/渲染命令提示初次安装尚未配置，因此本轮没有完成 PDF 文本抽取或逐页视觉抽检；此项也保留为待核验，不声称截图已更新。
