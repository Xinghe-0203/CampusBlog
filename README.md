# 校园圈 · CampusCircle

**让校园里的消息容易看见，也容易参与。** 校园圈是一个可以自行部署的多用户社区：短动态用来交流，长文章用来沉淀。一张首页就能跟同学聊互助、社团和日常，也能找到值得慢慢读的笔记。

[快速启动](#单-jar-快速启动) · [校园圈怎么用](#校园圈怎么用) · [部署与备份](edu_project/DEPLOY.md) · [开发与验证](docs/development.md) · [更新日志](CHANGELOG.md)

![校园圈首页实拍：左侧为动态和发帖，右侧为文章与话题](docs/images/campus-circle-wall.webp)

*截图来自独立演示站点，内容是示例，不是公开的真实学生记录。*

## 校园圈怎么用

- **看校园动态。** 首页把发帖入口、动态、话题与文章摆在一起，可以只看关注的人，切换最新或热议，按实际话题浏览；手机上可在动态与文章之间切换。
- **参与，而不是只浏览。** 发动态、点赞、回帖、关注同学，也可以发私信。收藏的动态只给自己看，在「我的收藏」中和文章分开。
- **写长一点也方便。** 用 Markdown 写文章、存草稿、加封面和标签；文章与动态各有入口，可以在同一个社区里交流和积累。
- **部署简单。** Vue 页面与 Spring Boot API 一起打进一个 JAR，默认 SQLite。端口、SQLite/MySQL 和 SMTP 放在一份可选 `.env` 里按需改，不需要为前端另起 Node 服务。

| 手机校园墙 | 文章阅读 |
| --- | --- |
| ![校园圈手机首页](docs/images/campus-circle-mobile.webp) | ![校园圈文章阅读页](docs/images/campus-circle-reading.webp) |

## 单 JAR 快速启动

已有 `campus-circle.jar` 时，运行只需 Java 21。把 JAR 放在固定的可写目录，首次把 [`.env.example`](edu_project/.env.example) 复制为该目录的 `.env` 并设好 `ADMIN_DEFAULT_PASSWORD`，再启动：

```sh
java -jar campus-circle.jar
```

默认打开 <http://localhost:8825/>，后台是 <http://localhost:8825/admin>。首个管理员为 `admin`，密码必须自己设，没有通用默认密码。初始密码使用过后可删掉对应配置；重启继续用原库和密钥。普通用户注册、密码找回依赖 SMTP，未配置也不影响应用启动。

| 参数 | 什么时候改 |
| --- | --- |
| `SERVER_PORT` | 默认 8825；同机运行 SelfBlog 时须用不同启动目录和数据库，校园圈可改 8826 |
| `DB_URL_SQLITE` | 默认 `jdbc:sqlite:campus_blog.db`；改路径前先停服并备份 |
| `DB_TYPE=mysql` 与 `DB_*` | 选择独立 MySQL 8 服务时配置，不把初始化脚本用于原库 |
| `MAIL_*` | 开通邮箱验证、找回密码时配置，按服务商选择 STARTTLS 或隐式 TLS |

更多选项见[部署指南](edu_project/DEPLOY.md)。从此轮重构分支的早期 JAR 换到新名字时保留原数据库和 JWT 文件；不代表任意历史版本都可直接跨版。

## 从源码构建

需要 JDK 21、Maven 和首次联网下载依赖。Maven 会用固定版本的 Node/npm 构建 Vue，再把前端产物嵌入 JAR。

```sh
git clone https://github.com/Xinghe-0203/CampusBlog.git CampusCircle
cd CampusCircle/edu_project
mvn clean package -DskipTests
```

产物是 `edu_project/target/campus-circle.jar`。前后端也可以分开用于开发，见[联调和验证](docs/development.md)。

## 项目结构

- [后端](edu_project/README.md)：Spring Boot、MyBatis Plus、SQLite / MySQL。
- [前端](edu_project_vue/README.md)：Vue 3、TypeScript、Vite、Pinia。
- [验证脚本](scripts/)：隔离数据库测试，以及同一 JAR 的页面、API、本地 SMTP 与社区流程检查。
