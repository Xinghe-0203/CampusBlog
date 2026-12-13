# 开发与验证

应用由 [Spring Boot/MyBatis](../edu_project/README.md) 和 [Vue/Vite](../edu_project_vue/README.md) 两个工程组成。仓库根目录没有 Maven 或 npm 工程。运行与配置见[部署指南](../edu_project/DEPLOY.md)。

## 前后端联调

1. 在 `edu_project/` 设置 `.env` 后运行 `mvn spring-boot:run`，默认端口 8825。
2. 从 `edu_project_vue/` 执行 `npm ci` 和 `npm run dev`，默认端口 3000。开发代理将 `/api` 发到后端；端口变化时，设置 `VITE_API_TARGET`。
3. 如果改的是部署或路由，必须再打包并从 JAR 启动，分别验收根路径、刷新深链接和 `/api` 响应。仅 Vite 开发服务器无法验证 JAR 资源。

## 后端

JDK 21、Maven、Python 3.9 或以上。在仓库根目录运行：

```sh
python3 -B scripts/test_backend_runner.py
python3 -B scripts/test_backend.py h2
python3 -B scripts/test_backend.py sqlite
```

MySQL 测试需要本机临时库，先初始化 [`schema.sql`](../edu_project/schema.sql)，再参照 [CI](../.github/workflows/ci.yml) 设置专用的 `CAMPUS_TEST_MYSQL_*` 参数并运行 `python3 -B scripts/test_backend.py mysql`。不要连接生产库。单纯的 `mvn test` 不构建 Vue。打包时若明确已有同版本的 `dist/`，可以加 `-Dskip.frontend=true` 复用，不能省略静态资源。

## 前端

在 `edu_project_vue/` 使用符合锁文件要求的 Node（推荐 24），运行：

```sh
npm ci
npm run lint:check
npm run format:check
npm run type-check
npm run test:run
npm run build
```

## 单 JAR 冒烟测试

从仓库根目录执行：

```sh
mvn -f edu_project/pom.xml clean package -DskipTests
python3 -B scripts/smoke_jar.py edu_project/target/campus-circle.jar
```

使用临时 SQLite、随机测试账号和本地 SMTP 收件器，验证端口/数据库配置、嵌入的页面资源、登录及社区主流程。不会发送真实邮件，也不访问现有站点数据库。
