# 部署校园圈

运行需要 Java 21 和一个 `campus-circle.jar`。建议在独立的可写目录运行 JAR；不需要在生产服务器安装 Maven、Node 或 npm。

**已在使用本重构分支？** 先停服、备份，在原运行目录替换 JAR 并更新启动命令。沿用原 `.env`、`campus_blog.db`、`data/.campus-blog/jwt.key` 和 `uploads/`；MySQL 继续用原库，Compose 保持原项目名与持久卷。不要因改名而创建新库、重导初始化脚本或重置密钥。这不代表支持重构前的旧版库表。

## 从空目录启动

1. 放入 JAR，复制 [`.env.example`](.env.example) 为同目录的 `.env`。
2. 设置 `ADMIN_DEFAULT_PASSWORD`。它用于初始化 `admin`，要求 12–50 字符且最多 72 个 UTF-8 字节，大小写字母、数字、符号至少三类；已经有管理员时不会重置。
3. 根据需要修改下面几组参数，再运行 `java -jar campus-circle.jar --spring.profiles.active=prod`。
4. 在服务器上检查 `/actuator/health`，然后打开首页与 `/admin`。对公网开放前先配置 HTTPS。

`.env` 使用 UTF-8 的 Java Properties 格式，每行一个 `KEY=VALUE`。不要用 `export`、包裹引号或行内注释。命令行和系统环境变量优先，只读取**启动目录**的 `.env`。Windows 路径可写成 `jdbc:sqlite:D:/data/campus_blog.db`，避免反斜杠被当作转义。

## 端口与数据库

- `SERVER_PORT` 默认 8825，可用环境变量设置，也可用命令行 `--server.port=9000` 临时覆盖。
- SQLite 默认使用 `jdbc:sqlite:campus_blog.db`；指向另一文件会打开另一套站点，不会复制旧库。和 SelfBlog 一起测试时，两者要在各自目录启动、各用各的数据库；如果 SelfBlog 用 8825，可在校园圈的 `.env` 设置 `SERVER_PORT=8826`。
- MySQL 需先由管理员创建空库并授权，再对该**空库**执行 [`schema.sql`](schema.sql)。设置 `DB_TYPE=mysql`，填写主机、端口、库名、账号和密码。主机与库不在本机时按实际需求配置 TLS；不要把初始化脚本用于已有库。
- 本轮只支持从空库安装验证，未提供旧版本数据库迁移。旧站先完整备份，在隔离环境确认数据方案，不要直接把新 JAR 对准现网库。

## 邮件

未配置 SMTP 时，主站和管理员登录可以照常运行；邮件验证码注册、找回密码不可用。非测试环境用服务商的 SMTP 授权码，不要提交真实密码。典型参数：

| 服务商要求 | 端口 | `MAIL_STARTTLS_ENABLED` | `MAIL_SSL_ENABLED` |
| --- | --- | --- | --- |
| STARTTLS | 587 | true | false |
| 隐式 TLS | 465 | false | true |

须同时配置 `MAIL_HOST`、`MAIL_USERNAME`、`MAIL_PASSWORD`。需要另指定发件人时填 `MAIL_FROM`。应用健康检查默认不依赖邮件服务。验证码与发送频控暂存本进程；多实例需让同一次验证的请求命中同一实例。

## Docker Compose（可选）

在 `edu_project/` 复制并填写 `.env`。默认 Compose 是 SQLite；单个应用容器已经包含前端。可按需叠加 MySQL 配置：

```sh
docker compose up -d --build
# 或先设置非 root 的 DB_USERNAME 和 DB_PASSWORD，再使用 MySQL
docker compose -f docker-compose.yml -f docker-compose.mysql.yml up -d --build
```

两套方案都把 `SERVER_PORT` 映射到宿主机回环，容器内部固定 8825。SQLite、密钥和上传通过持久卷保存；不要为普通升级而用 `down -v`。首次选择一种数据库，不能把另一个引擎的旧数据直接接到空库。

## 公网部署、备份与回退

- HTTPS 代理指向同一个应用端口，保留根页面、`/assets/`、`/uploads/` 和 `/api/` 的原始路径。健康端点是 `/actuator/health`。同源部署不需额外 CORS 白名单。
- 停服后一起备份 SQLite 文件或 MySQL 一致性导出、`uploads/`、`data/.campus-blog/jwt.key` 和部署配置。如果显式配置 `JWT_SECRET`，请另行安全保留。配置含机密，不要放进网页目录。
- 升级后用测试账号核对登录、草稿、公开文章、校友圈、消息和上传。异常时先停服，再恢复成套备份；不要用旧 JAR 配上已变更的数据做盲目回退。

## 本次动态收藏的数据库变更

新的 MySQL 安装已在 `schema.sql` 包含 `blog_circle_bookmark` 表。已经部署本轮重构旧 JAR 的 MySQL 环境，先备份，再对正确的现有数据库执行 [`001_circle_bookmarks.sql`](migrations/mysql/001_circle_bookmarks.sql)。脚本可重复执行，不会删除文章、动态或现有收藏。SQLite 默认初始化会补齐该表。本文不承诺任意历史版跨版迁移。
