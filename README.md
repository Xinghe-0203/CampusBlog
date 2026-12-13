# CampusBlog

校园博客和校友圈。登录后可以写文章、存草稿、参加话题、关注同学、发送私信；管理员可处理举报和管理内容。它是多用户社区，不是单作者博客。

[单 JAR 快速启动](#单-jar-快速启动) · [部署与备份](edu_project/DEPLOY.md) · [开发与验证](docs/development.md) · [更新日志](CHANGELOG.md)

## 单 JAR 快速启动

已有 `campus-blog.jar` 时，只需 Java 21；**运行不需要 Node.js 或单独启动前端**。在固定的可写运行目录放置 JAR。首次新建站点，将 [`.env.example`](edu_project/.env.example) 复制成**运行目录**下的 `.env`，设置自己的 `ADMIN_DEFAULT_PASSWORD`，再执行：

```sh
java -jar campus-blog.jar
```

打开 <http://localhost:8825/>。管理界面是 <http://localhost:8825/admin>，首个账号是 `admin`。初始密码自行设定，不存在通用默认密码；账号建好后可以移除配置中的初始密码，后续启动继续使用原数据库。没有配置 SMTP 也能启动，普通用户注册和密码找回需要配置真实 SMTP。

## 配置最常用的几项

| 想调整 | 改哪里 |
| --- | --- |
| 端口 | `SERVER_PORT`，默认 8825 |
| SQLite 文件位置 | `DB_URL_SQLITE`，默认 `jdbc:sqlite:campus_blog.db`；相对路径从运行目录解析 |
| 使用 MySQL | `DB_TYPE=mysql`，补齐 `DB_HOST`、`DB_PORT`、`DB_NAME`、`DB_USERNAME`、`DB_PASSWORD` |
| SMTP | `MAIL_HOST`、`MAIL_PORT`、`MAIL_USERNAME`、`MAIL_PASSWORD`；按服务商选择 STARTTLS 或隐式 TLS |
| 全新站点管理员 | `ADMIN_DEFAULT_PASSWORD`，只在新建 `admin` 时使用 |

`.env` 是可选配置来源，也可以用系统环境变量。默认 SQLite、端口以及 JWT 密钥不需要手工填。改配置后重启；换数据库文件不会迁移旧数据。细节见[部署与备份](edu_project/DEPLOY.md)。

## 从源码构建

构建需要 JDK 21、Maven 和首次联网下载依赖。Maven 会使用固定版本的 Node 和 npm 构建 Vue，再将静态文件打进 JAR。

```sh
git clone https://github.com/Xinghe-0203/CampusBlog.git
cd CampusBlog/edu_project
mvn clean package -DskipTests
```

产物是 `edu_project/target/campus-blog.jar`。这份指南描述重构分支的代码；从该分支构建时先切换到 `refactor/campusblog-next`。两端仍可独立运行用于开发，参见[前后端联调](docs/development.md)。

## 项目结构

- [`edu_project/`](edu_project/README.md)：Java 21、Spring Boot、MyBatis Plus，支持 SQLite 与 MySQL。
- [`edu_project_vue/`](edu_project_vue/README.md)：Vue 3、TypeScript、Vite、Pinia。
- [`scripts/`](scripts/)：数据库测试与单 JAR 启动检查。
