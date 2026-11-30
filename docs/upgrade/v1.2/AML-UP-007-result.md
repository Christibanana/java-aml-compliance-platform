# AML-UP-007：R004/R005 教学规则执行前核查

日期：2026-11-30。状态：**准备阶段，未实施 R004/R005；未验收、未提交**。

## 当前代码事实

- `backend/src/main/java/com/example/aml/rule/RuleExecutionService.java` 的执行白名单、交易查询与事实构造只支持 R001–R003；`backend/src/main/resources/rules/transaction-monitoring.drl` 只有三条受控 Drools 规则。`RuleParameterValidator.java` 也只校验三条规则。
- Flyway V1 已创建 R004/R005 的规划元数据和教学参数；V3 只将 R001–R003 标记为 `IMPLEMENTED`，V4 停用规划规则。R004/R005 尚未参与执行，不应把规则列表上的记录视为已实现。
- 现有交易查询仅带账户归属客户、金额和交易发生时间，不带币种、方向、客户当前评分和账户 `opened_at`。R004 必须明确只针对本方账户归属客户，不能用自由文本对手账号推定对手客户；R005 应以业务开户时间和交易发生时间计算，不能以导入时间替代。
- `aml_rule_hit` 已保存规则版本、参数、指标、阈值和时间窗口；预警与命中一对一并使用命中键去重。新增规则的客户风险/账户年龄等检测时信息必须进入持久化解释或结构化证据，不能在查看历史时用当前数据反推。
- 规则页面 `frontend/src/views/RulesView.vue` 的参数表单与兼容性文案只覆盖 R001–R003；默认执行按钮会调用全部已支持且启用的规则。

## 已执行基线测试

| 命令 | 结果 | 边界 |
|---|---|---|
| `backend/`：`mvn -q '-Dtest=RuleExecutionReliabilityTest,DroolsRuleEvaluatorTest,RuleParameterValidatorTest' test` | 6/6 通过，0 失败/错误 | H2/单测；含 R001–R003 窗口、幂等、失败记录和 Drools 评估。 |
| `backend/`：`mvn -q -Dtest=CoreWorkflowIntegrationTest test` | 1/1 通过，0 失败/错误 | H2/MockMvc 核心 HTTP 闭环。 |
| `docker version --format '{{.Server.Version}}'` | 无响应，手动中断 | 未执行本轮真实 PostgreSQL、Flyway 或浏览器回归；历史通过记录不替代本轮。 |

## 阻塞与后续顺序

当前分支 `feature/aml-v1.2` 含 AML-UP-004～006 的大量未提交变更，其中 `backend/src/main/resources/db/migration/V10__workbench_lookup_indexes.sql` 尚未跟踪。若直接将 R004 迁移作为 V11 独立提交，之后再提交 V10，会形成既有部署上的 Flyway 乱序风险；不得覆盖或改写现有 V10，也不得将多个任务混合提交。Docker 服务无响应，无法满足本任务“先独立验收 R004，再开发 R005”的真实 PostgreSQL 验证条件。

待确认前序工作树与 V10 的归属并恢复 Docker 后，先设计 R004 的币种、完成状态、本方收付方向和客户风险快照，使用新迁移将其从规划状态启用，完成独立 PostgreSQL/页面回归并单独提交。只有 R004 验收通过，再为 R005 单独定义开户天数、交易窗口、次数阈值与延迟导入语义，开发、测试并单独提交。R006–R008 不在范围内。
