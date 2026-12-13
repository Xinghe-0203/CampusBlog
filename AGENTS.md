# Campus Blog — agent notes

## Scope and existing rules

- Two independent projects: `edu_project/` (Spring Boot/MyBatis Plus) and `edu_project_vue/` (Vue/Vite). There is no root build manifest or npm workspace; run commands inside the relevant project.
- `CLAUDE.md` files point to this guide. Before backend source edits, read the related Controller → Service → Mapper → Entity chain; update affected README files and `CHANGELOG.md` for code changes.

## Backend: run and verify

Java 21 and Maven. For an application run, copy `edu_project/.env.example` to the working directory as `.env` and supply a high-entropy `ADMIN_DEFAULT_PASSWORD` on first installation. Default DB is SQLite and a persistent JWT key is generated if not explicitly supplied. For MySQL use a new isolated DB and `edu_project/schema.sql`. Runtime `.env` is read from the launch directory only; process environment/CLI take precedence.

```sh
python3 -B scripts/test_backend.py h2
python3 -B scripts/test_backend.py sqlite
mvn -f edu_project/pom.xml package -DskipTests
python3 -B scripts/smoke_jar.py edu_project/target/campus-blog.jar
```

`mvn test` does not build Vue. Packaging runs the pinned production Vue build and bundles its output. In production mode REST mappings are scoped to `/api`; existing strict security and rate-limit rules must follow that prefix. Root and explicitly listed deep links serve the packaged UI, not API fallback. Test resource configuration keeps Spring MockMvc routes unprefixed unless explicitly requested by a test.

## Backend: change boundaries

Java source root: `edu_project/src/main/java/com/example/edu_project/`.

- Post/circle CRUD services delegate queries and interactions to `PostQueryService`/`PostInteractionService` and `CircleQueryService`/`CircleInteractionService`; modify the owning service rather than duplicating logic in the facade.
- Use `common.result.Result<T>` and `common.exception.BusinessException`; obtain identity through `utils.SecurityUtils` (`getCurrentUserId()` requires login; `getCurrentUserIdOrNull()` allows guests). Public endpoints also need an explicit rule in `config/security/SecurityConfig.java`.
- User articles and circle posts publish directly with `status=1`; do not introduce a pending-review gate despite the existing moderation APIs/status fields.
- Preserve service transaction conventions: writes use `@Transactional(rollbackFor = Exception.class)`, reads use `@Transactional(readOnly = true)`.
- Database changes must account for MySQL `edu_project/schema.sql`, SQLite `src/main/resources/schema-sqlite.sql`, and H2 `src/test/resources/schema.sql`. SQLite initialization uses `CREATE TABLE IF NOT EXISTS`, so schema edits do not migrate existing files.
- Mapper XML supports `databaseId="mysql"`/`"sqlite"`; H2 has no mapped database ID and uses untagged fallback statements. Do not put MySQL-only SQL in shared statements. Custom SQL must handle soft deletion explicitly (`is_deleted=0`); generated MyBatis Plus queries use `isDeleted`/`@TableLogic`.

## Frontend: run and verify

Commands below run from `edu_project_vue/`. Use Node 22 (>=22.13) or Node 24+: `.npmrc` enables `engine-strict`, and locked jsdom/Vitest dependencies reject the README's Node 18 minimum.

```sh
npm ci
npm run dev
npm run lint:check
npm run format:check
npm run type-check
npm run test:run
npm run test:run -- src/utils/__tests__/crypto.test.ts
npm run build
```

- `lint` auto-fixes all `src`; `format` rewrites files. Use the `*:check` scripts for non-mutating verification. `build` runs `vue-tsc --noEmit` before Vite; `type-check` is the focused check.
- `npm test` starts watch mode; `test:run` exits. Vitest configuration lives in `vite.config.ts`, uses jsdom, and loads `src/test/setup.ts` (router/matchMedia mocks).
- Dev runs on port 3000. `VITE_API_TARGET` controls `/api` proxying and `/uploads` proxying. Axios hardcodes `/api` in `src/api/index.ts`; the single-JAR production build serves Vue and API same-origin. The Vercel configuration, if used separately, is not the standard production route.

## Frontend: integration traps

- Use `src/api/` modules: the shared Axios interceptor returns the backend response envelope, not `AxiosResponse`; `response.data` is the business payload. It also owns queued token refresh and auth-failure cleanup of Pinia/storage.
- `src/main.ts` restores auth state before installing the router; preserve this order. Routes are assembled from `src/router/modules/`, with guards in `src/router/guards.ts`.
- `src/styles/main.css` is only the import entrypoint; design tokens live in `variables.css`, dark overrides in `dark-mode.css`. Confirmations use `src/composables/useConfirm.ts`; render its returned `ConfirmDialog` component as well as calling `confirm()`.
