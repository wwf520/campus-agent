# 智办校园 · 后端工程（campus-agent）

基于冻结可行性报告的自建轻量底座：**Java 17 + Spring Boot 3.5.16（四层结构）+ MyBatis-Plus + Spring Security 6 + JWT + Redis + LangChain4j 1.24.1**。不使用若依、Sa-Token。

## 目录结构

```
CampusAgent/
├─ pom.xml                       # 依赖版本锁定
├─ docker-compose.yml            # MySQL/PG(pgvector)/Redis/ES/MinIO/后端 七服务
├─ Dockerfile
├─ db/                           # 数据库脚本（设计稿）
│  ├─ schema_mysql.sql           # 25 张业务表
│  ├─ schema_rbac_delta.sql      # 新增 3 张：sys_menu/sys_role_menu/sys_audit_log（共 28）
│  └─ schema_pgvector.sql        # 向量库
└─ src/main/java/com/cqust/campus/
   ├─ common/                    # Result/异常/配置/限流/幂等/审计
   ├─ security/                  # Security 6 + JWT + Redis 白名单
   ├─ controller/ service/ mapper/ domain/   # 四层结构
   └─ CampusAgentApplication.java
```

## 快速启动

### 1. 基础服务（推荐 Docker）

```bash
docker compose up -d mysql postgres redis elasticsearch minio
```

MySQL 首次启动会自动执行 `db/schema_mysql.sql` 与 `db/schema_rbac_delta.sql`。

不用 Docker 时手动执行：

```bash
mysql -uroot -p < db/schema_mysql.sql
mysql -uroot -p < db/schema_rbac_delta.sql
psql -U postgres -d campus_agent -f db/schema_pgvector.sql
```

### 2. 启动后端

- 方式 A：IntelliJ IDEA 打开 `CampusAgent/pom.xml`，运行 `CampusAgentApplication`（IDEA 内置 Maven，无需本机安装）。
- 方式 B：已装 Maven 时 `mvn spring-boot:run`。
- 方式 C：`docker compose --profile app up -d backend`。

启动后：
- Swagger：<http://localhost:8080/swagger-ui.html>
- 健康检查：<http://localhost:8080/actuator/health>

### 3. 开发账号（首次启动自动初始化，见 DataInitializer）

| 账号 | 密码 | 角色 |
|---|---|---|
| `ADMIN001`（工号） | `Admin@2026` | 管理员 |
| `2025520537`（学号） | `Student@2026` | 学生 |

> 生产/演示前务必修改密码与 `JWT_SECRET`。

### 4. 登录自测

```bash
curl -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"ADMIN001","password":"Admin@2026"}'
```

## 前端工程（frontend/）

```bash
cd frontend
npm install
npm run dev      # http://localhost:5173，/api 代理到 8080
npm run build    # 产出 dist/，由 Nginx 托管（compose --profile app 的 frontend 服务）
```

- 技术栈：Vue3 + Vite + Vue Router + Pinia + Element Plus + Axios（apple-design 主题令牌，明/暗双外观）。
- 已实现：登录页、路由守卫、动态菜单（`/api/v1/menus/me`）、移动端抽屉、主题切换、18 个页面路由骨架。
- 登录页支持「进入演示（免登录）」，后端未启动时可走查布局与菜单。

## AI 与服务配置（环境变量）

| 变量 | 说明 | 默认值 |
|---|---|---|
| `DASHSCOPE_API_KEY` | 阿里百炼 API Key（Embedding 必填） | — |
| `MYSQL_HOST` / `MYSQL_PORT` / `MYSQL_DB` / `MYSQL_USER` / `MYSQL_PASSWORD` | MySQL 业务库 | `localhost` / `3306` / `ca` / `root` / `123456` |
| `EMBEDDING_BASE_URL` / `EMBEDDING_MODEL` / `EMBEDDING_DIMENSION` | Embedding 接口与模型 | `https://dashscope.aliyuncs.com/compatible-mode/v1` / `text-embedding-v4` / `1024` |
| `DEEPSEEK_API_KEY` / `QWEN_API_KEY` / `OLLAMA_BASE_URL` | 对话模型（provider 由 `AI_PROVIDER` 选择） | — |
| `PG_HOST` / `PG_PORT` / `PG_DATABASE` / `PG_USER` / `PG_PASSWORD` | 本机 pgvector 库 | `localhost` / `5432` / `campus_agent` / `postgres` / `123456` |

> 向量维度必须与 `kb_chunk_vector.embedding` 定义一致（当前 1024）。若换 `tongyi-embedding-vision-flash`（768 维），需同步修改 `EMBEDDING_DIMENSION=768` 并重建向量表。

## P0 任务对照

| 计划项 | 落地位置 |
|---|---|
| P0-01 工程与四层结构 | `pom.xml`、`controller/service/mapper/domain` 包 |
| P0-03 统一响应/异常 | `common/api/Result`、`common/exception/*` |
| P0-04 Security 6 + JWT | `security/*`、`/api/v1/auth/login` |
| P0-05 RBAC 菜单接口 | `sys_menu/sys_role_menu`、`/api/v1/menus/me`（前端 P0-05 接） |
| P0-06 Redis 限流/幂等 | `common/ratelimit`、`common/idempotent`（`@RateLimit`/`@RepeatSubmit`） |
| P0-07 审计日志 | `common/audit` + `sys_audit_log` |
| P0-08 Compose/springdoc | `docker-compose.yml`、`application.yml` |

## ES 中文分词（P1 用）

```bash
docker exec -it campus-es bin/elasticsearch-plugin install \
  https://get.infini.cloud/elasticsearch/analysis-ik/8.15.3
docker restart campus-es
```

## 说明

- 本机未安装 Maven 时无法命令行构建，首次编译请在 IDEA 中完成（或使用 Docker 构建镜像）。
- JWT 采用**单令牌 + Redis 白名单**：登出即失效，会话状态集中管理。
- 菜单/角色/审计为报告冻结要求（`§2.3.1/§2.3.2`），前端 Vue3 工程在 P0-05 接入。
