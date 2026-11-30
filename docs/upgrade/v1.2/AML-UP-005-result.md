# AML-UP-005 用户、角色与账户安全管理结果

日期：2026-11-30（Asia/Shanghai）。状态：**工作区已实现并完成本轮自动化验证，尚未单独提交**。任务开始时 `feature/aml-v1.2` 已留有中断的 AML-UP-004 未提交改动；本任务未清理或覆盖它们，所有构建/测试均运行于包含两项改动的工作树。V10 工作台索引属于 AML-UP-004，本任务**没有数据库迁移**，复用 `sys_user`、`sys_role`、`sys_user_role`、`sys_role_permission` 与 `sys_audit_log`。

## 实际实现

- `UserAdministrationController`、`RoleCatalogController`、`UserAdministrationService`：管理员分页查询/创建/编辑用户，启停账户、分配现有角色、重置密码、查看锁定并手工解锁、查询用户安全审计；普通用户仅能查看本人信息并验证原密码改密。用户名不允许编辑，以保持现有 JWT subject 稳定；没有动态权限编辑器。
- 管理接口同时要求 `SYSTEM_ADMIN` 和 `USER_MANAGE`。管理写操作在事务中锁定 `SYSTEM_ADMIN` 角色行、再次核验操作人及目标用户；禁用/降权最后一个有效管理员被拒，并发管理员操作串行化。审计失败则操作回滚。响应不包含 `password_hash`，审计详情不包含明文密码或令牌。
- `JwtService`、`JwtAuthenticationFilter`、`AuthController`：新 JWT 带有服务端密钥化的当前密码哈希标记；每次请求从数据库重新加载账号、权限与密码哈希。密码重置/本人改密后，旧令牌返回 401；禁用/锁定旧令牌返回 401；角色变更对旧令牌的权限即时生效。登录请求与响应 DTO 的调试字符串对密码/JWT 脱敏。
- `UsersView.vue`、`ProfileView.vue`、登录页和既有导航：管理员列表、分页、表单、状态标签、角色选择、确认弹窗、审计查询；普通用户个人资料与改密。登录页不再预填演示口令。后端权限为最终边界，菜单隐藏不替代鉴权。
- `scripts/run-frontend-e2e.ps1` 增加可选 `-TestSpec`，`playwright.config.ts` 直接启动 Vite 的 Node 进程，避免 Windows `npm` 包装进程中途退出；不改变业务接口。

## API 与边界

详见 `docs/api/api-reference.md`。本次新增 `GET/POST /api/users`、`GET/PUT /api/users/{id}`、`PUT /api/users/{id}/enabled|roles`、`POST /api/users/{id}/password-reset|unlock`、`GET /api/users/{id}/audit`、`GET /api/roles`、`GET /api/users/me`、`POST /api/users/me/password`。密码重置不自动解除锁定，需单独解锁。当前只有系统管理员可管理角色，低权限管理员授权路径不存在。

限制：未提供 JWT 全局会话黑名单；禁用账号后若再次启用、且密码未改变，原令牌在有效期内可恢复使用。密码变更会使旧令牌失效，但不能撤销已复制到外部系统的任何数据。未做生产级身份治理、MFA 或动态权限编辑。

## 测试记录

环境：项目内 Java 21、Maven、Docker Desktop 29.8.2、Testcontainers PostgreSQL 16.10、Node/Vite、Edge/Playwright；测试数据均为虚构账号与一次性数据库。

| 命令/范围 | 本轮结果 |
|---|---|
| `backend/` 下配置项目内 JDK 21、现有 Maven 仓库及 `DOCKER_HOST=npipe:////./pipe/dockerDesktopLinuxEngine` 后执行 `mvn -q test` | **57/57 通过**，0 失败、0 错误、0 跳过；25 个 Surefire 报告；真实 PostgreSQL/Flyway V1–V10 空库迁移。日志位于忽略目录 `backend/target/aml-up-005-final-test.log`。 |
| `UserAdministrationPostgresIntegrationTest` | **3/3 通过**：创建/分页/编辑/角色授予与撤权、普通用户 403、禁用旧令牌 401、重置旧密码及旧令牌失效、锁定状态/解锁、本人改密、最后管理员及并发保护、审计与响应脱敏。 |
| `AuthDtoRedactionTest` | **1/1 通过**，调试字符串不含明文密码或 JWT。 |
| `UserDtoRedactionTest` | **1/1 通过**，新增/重置/个人改密请求的调试字符串不含密码。 |
| `frontend/` 下 `npm run build` | 通过，`vue-tsc -b` 和 Vite 构建成功；仍有既存的大 chunk 警告。 |
| `scripts/run-frontend-e2e.ps1 -JavaHome <项目内 JDK 21>` | 最终 **4/4 通过**，含新增管理员页面用例；每次使用独立 PG，浏览器与后端服务实际启动。 |

浏览器失败过程未抹去：首次全量 2/4，Vite 代理连接中途重置，后续页面拒绝连接；专项管理用例首轮 0/1，角色多选下拉遮挡“保存”，关闭下拉后 1/1；第二次全量 1/4，追踪仍显示 Vite 代理 `ERR_CONNECTION_RESET`；改用 Node 直接启动 Vite 后全量 3/4，剩余失败是案件抽屉遮罩阻挡侧栏测试点击；先关闭抽屉，最终全量 4/4。以上均为隔离测试环境/测试交互问题；首轮并非业务验收通过。

## 文件与验收结论

本任务业务代码位于 `backend/src/main/java/com/example/aml/user/`、`auth/AuthController.java`、`security/JwtService.java`、`security/JwtAuthenticationFilter.java` 与 `frontend/src/views/UsersView.vue`、`ProfileView.vue`、`LoginView.vue`；测试位于 `backend/src/test/java/com/example/aml/user/`、`auth/AuthDtoRedactionTest.java`、`security/`、`frontend/e2e/user-administration.spec.ts`。导航/路由文件已含先前 AML-UP-004 未提交改动，不应把整份文件归为本任务独占变更。

本轮需求的接口、前端和自动化测试已完成；但**Git 独立提交未完成**，因为开始时已存在未提交 AML-UP-004 变更，不能把两个任务混成一个提交。后续应先明确并提交/隔离 AML-UP-004，再按文件或补丁将 AML-UP-005 单独提交；不自动合并 `main`。旧数据库原位升级和生产部署未验证。
