# 运行截图证据索引

以下均为历史隔离测试或演示环境中的真实页面，不是 2026-12-08 新拍摄；数据为合成数据。当前 Docker daemon 不可用，未能核对今天的页面渲染。`latex/figures/screenshots/` 中的旧图只作历史操作示意，页面细节应以当前前端为准。

| 图片 | 页面/功能 | 路径与重现步骤 | 时间及版本 | 本轮状态 |
|---|---|---|---|---|
| `docs/optimization/screenshots/frontend-e2e-login-dashboard.png` | 登录后仪表盘 | `/login` 登录后 `/dashboard` | 2026-11-30 前的隔离 E2E，合成账号 | 历史图，未重拍 |
| `docs/optimization/screenshots/frontend-e2e-customer-account.png` | 客户与账户 | `/customers` 创建虚构客户，再到 `/accounts` 关联 | 同上 | 历史图，未重拍 |
| `docs/optimization/screenshots/frontend-e2e-kyc.png` | KYC 审核 | 客户详情提交脱敏摘要，由审核角色处理 | 同上 | 历史图，未重拍 |
| `docs/optimization/screenshots/frontend-e2e-r001-alert.png` | 规则命中证据与预警 | `/rules` 执行默认三规则，再在 `/alerts` 查看 R001 | 同上 | 历史图，未重拍 |
| `docs/optimization/screenshots/frontend-e2e-case.png` | 案件 | 从预警升级后在 `/cases` 查看 | 同上 | 历史图，未重拍 |
| `docs/optimization/screenshots/aml-up-004-workbench.png` | 个人工作台 | `/workbench` 查看五类队列和历史任务 | 2026-11-30 历史演示，合成案件 | 历史图，未重拍 |

待人工/隔离环境截图：`/reports` 的筛选与 CSV、`/users` 的管理列表、`/profile` 的本人改密入口，以及当前版本工作台。先运行独立测试库和后端、确认无真实隐私或凭据显示，再替换相应历史图；不得使用静态原型或生成图片冒充运行证据。
