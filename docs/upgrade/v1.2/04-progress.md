# v1.2 进度

## 2026-11-29：AML-UP-001

已核对当前分支与最近 15 条提交、README/AGENTS、项目计划/进度/决策/问题/测试记录、审计/手册/优化/升级文档、LaTeX 源文件及源码/迁移/测试目录。起始工作区干净；`main` 未包含 `fix/auth-login-audit` 上的六个提交。没有 fetch、合并、变基、推送或改动业务源码。

在确认基线提交后，从 `fix/auth-login-audit` 创建 `feature/aml-v1.2` 用于本阶段后续独立任务；未改变 `main`。

本轮后端非 Docker 41/41、含 Testcontainers PostgreSQL 的完整 49/49 通过；前端类型检查及构建通过。浏览器测试首次因宿主固定端口 55432 落入 Windows 排除区间，在测试库启动阶段失败；将隔离测试端口改为可配置、默认 56432 后，三条 Edge/Playwright 用例 3/3 通过。首次受限环境下 Maven 仓库、JUnit 临时目录与 Vite 配置访问被拒，改在受控环境外重跑验证后不再复现；详细结果见 `05-test-results.md`。

当前阶段：基线已建立并完成本轮回归。下一步优先修复 RULE_HITS 导出计数，再准备 AML-UP-002 的增量需求，不重复现有 KYC 审核。
