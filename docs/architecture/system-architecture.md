# 系统总体架构设计

```mermaid
flowchart LR
  UI[Vue 3 / Element Plus] -->|JWT REST| API[Spring Boot 模块化单体]
  API --> AUTH[认证与权限]
  API --> CORE[客户/账户/交易]
  CORE --> RULE[规则执行]
  RULE --> ALERT[预警]
  ALERT --> CASE[案件]
  API --> WORK[个人工作台]
  WORK --> ALERT
  WORK --> CASE
  API --> REPORT[仪表盘与五类内部报表]
  REPORT --> DB
  API --> SCREEN[ScreeningProvider]
  SCREEN -.可选.-> YENTE[Yente]
  API --> DB[(PostgreSQL / Flyway)]
  API --> AUDIT[审计]
```

模块按业务包隔离，共享部分仅包含基础实体、异常和配置。最小闭环使用单库事务保证命中、预警及状态历史一致性。外部 Fineract/Yente/AMLSim 位于 `integration` 边界，默认不参与核心启动。

2026-12-08 源码还包含管理员账号治理与个人改密、V10 工作台查询索引，以及数据库即时聚合的报表中心；这些是当前 WIP 提交中的实现，不等于本轮 PostgreSQL/浏览器验收通过。规则执行仍由授权用户手动触发，R004–R008 与定时自动检测未实现。

## 安全

Spring Security 使用无状态 JWT；密码为 BCrypt cost 12。权限既映射角色，也作为细粒度 authority 在 `@PreAuthorize` 校验。登录连续失败 5 次锁定 15 分钟。生产必须提供随机 JWT 密钥、关闭 dev 初始化并限制 CORS。

## 规则设计

规则定义、版本和执行/命中分表。业务参数保存 JSON，但用户不能提交任意 DRL。当前 AML-R001 由受控 Java 执行器实现；Drools 依赖已验证解析，后续只允许加载应用内受审查模板。
