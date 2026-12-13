# CampusBlog 前端

Vue 3、TypeScript、Pinia、Vite。日常联调从此目录运行 `npm ci`、`npm run dev`，默认访问 `http://localhost:3000`；后端改端口时设置 `VITE_API_TARGET`。构建发布时 Vue 与后端打入同一个 JAR，一般不需要独立部署此目录。

- `src/api/`：Axios 传输和后端响应类型；页面使用业务 payload，不自行维护另一套认证头。
- `src/stores/`、`src/router/`：会话、主题、路由权限及页面导航。
- `src/components/`、`src/views/`：校园首页、文章编辑与阅读、校友圈、个人与管理场景。
- `src/styles/`：主题变量、布局、可访问性等共享样式。新增视觉元素需复核亮/暗色、移动宽度、键盘和系统辅助设置。

[完整检查命令、开发代理与打包验证](../docs/development.md)
