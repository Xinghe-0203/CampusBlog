# CampusBlog 后端

Java 21、Spring Boot 3 和 MyBatis Plus。启动命令、配置和备份见[部署指南](DEPLOY.md)；三库回归和单 JAR 构建见[开发与验证](../docs/development.md)。

- REST 在 `/api` 下，Vue 页面和静态资源由同一端口提供。健康检查在 `/actuator/health`。
- `controller/` 按账号、文章、校友圈、社交与管理分工，`service/` 封装查询、写入和交互；修改业务先核对对应 mapper、关联表与事务边界。
- MySQL 初始化用 [`schema.sql`](schema.sql)，SQLite 用 [`schema-sqlite.sql`](src/main/resources/schema-sqlite.sql)，H2 测试用 [`schema.sql`](src/test/resources/schema.sql)。数据库特有语句应放到对应 mapper 分支，并保留 H2 测试分支。
- 新增公开接口时同时核对 MVC 前缀、安全规则、限流与调用方。不要通过开放整个 API 模块解决前端访问问题。
