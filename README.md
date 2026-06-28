# Doc AI Compare Server

`doc-ai-compare-server` 是“项目材料独创性智能审查系统”的后端服务。它基于 Spring Boot、Spring AI、PostgreSQL/pgvector、Redis 和 MinIO，提供文档对比、知识库检索、论文审查、Agent 问答、CAS 单点登录和管理员管理能力。

## 快速开始

### 环境要求

| 组件 | 建议版本 | 用途 |
| --- | --- | --- |
| JDK | 17+ | 运行 Spring Boot |
| Maven Wrapper | 仓库内置 | 构建与测试 |
| PostgreSQL + pgvector | PostgreSQL 14+ | 业务数据和向量检索 |
| Redis | 6+ | 父文档块缓存 |
| MinIO | 兼容 S3 API | 文件、PDF 报告对象存储 |
| OpenAI 兼容模型网关 | 支持 chat / embedding | 大模型、Embedding、OCR、Rerank |

### 本地启动

```powershell
copy .env.example .env
# 编辑 .env，至少填写 OPENAI_API_KEY、数据库、Redis、MinIO 连接信息
.\mvnw.cmd spring-boot:run
```

Linux/macOS:

```bash
cp .env.example .env
./mvnw spring-boot:run
```

默认服务端口是 `8080`，接口前缀为 `/api`。前端联调时，确保前端 `nuxt.config.ts` 里的后端地址与这里的 `SERVER_PORT`、`APP_BASE_URL` 一致。

### 构建与测试

```powershell
.\mvnw.cmd test
.\mvnw.cmd clean package -DskipTests
java -jar target/doc-ai-compare-server-0.0.1-SNAPSHOT.jar
```

注意：当前部分测试会读取本地 `.env` 并真实访问数据库、模型网关等外部服务。

## 配置来源

主配置文件是 [src/main/resources/application.properties](src/main/resources/application.properties)，其中参数均通过 `${ENV:默认值}` 读取。仓库提供 [.env.example](.env.example) 作为模板；真实 `.env` 已被 Git 忽略，不能提交。

优先级：

1. 操作系统环境变量
2. JVM 系统属性
3. 项目根目录 `.env`
4. `application.properties` 中的默认值

`.env` 由 `DotenvBootstrap` 和 `DotenvEnvironmentPostProcessor` 注入，支持从当前运行目录向上查找项目根目录。

## 环境变量清单

### 1. 应用基础信息

| 变量 | 默认/示例 | 说明 |
| --- | --- | --- |
| `SPRING_APPLICATION_NAME` | `doc-ai-compare-server` | Spring 应用名 |
| `SERVER_PORT` | `8080` | 后端 HTTP 端口 |
| `APP_BASE_URL` | `http://192.168.4.196:8080` | 后端对外基础地址，CAS service URL 会用到 |
| `APP_FRONTEND_URL` | `http://192.168.4.196/` | 前端地址，登录成功/失败和退出后跳回这里 |

### 2. AI 配置

| 变量 | 默认/示例 | 说明 |
| --- | --- | --- |
| `SPRING_AI_OPENAI_BASE_URL` | `https://mdapi.hstc.edu.cn` | OpenAI 兼容网关地址，可带或不带 `/v1` |
| `OPENAI_API_KEY` | 空 | 模型网关 API Key，敏感项 |
| `SPRING_AI_OPENAI_CHAT_OPTIONS_MODEL` | `Qwen Flash` | 对话/文档分析模型 |
| `SPRING_AI_OPENAI_CHAT_OPTIONS_TEMPERATURE` | `0.7` | 对话模型温度 |
| `SPRING_AI_OPENAI_EMBEDDING_OPTIONS_MODEL` | `Qwen3-Embedding-0.6B` | Embedding 模型，需与向量维度匹配 |
| `SPRING_AI_RERANK_MODEL` | `Qwen3-Reranker-0.6B` | Rerank 精排模型 |

### 3. PostgreSQL 与 pgvector

| 变量 | 默认/示例 | 说明 |
| --- | --- | --- |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://192.168.4.206:5432/doc_ai_db` | PostgreSQL JDBC 地址 |
| `SPRING_DATASOURCE_USERNAME` | `postgres` | 数据库用户名，优先于 `DB_USERNAME` |
| `SPRING_DATASOURCE_PASSWORD` | 空 | 数据库密码，优先于 `DB_PASSWORD` |
| `DB_USERNAME` | `postgres` | 兼容旧变量名 |
| `DB_PASSWORD` | 空 | 兼容旧变量名 |
| `SPRING_DATASOURCE_DRIVER_CLASS_NAME` | `org.postgresql.Driver` | JDBC 驱动类 |
| `SPRING_AI_VECTORSTORE_PGVECTOR_DIMENSIONS` | `1024` | 向量维度，必须与 Embedding 模型输出一致 |
| `SPRING_AI_VECTORSTORE_PGVECTOR_INDEX_TYPE` | `HNSW` | pgvector 索引类型 |
| `SPRING_AI_VECTORSTORE_PGVECTOR_DISTANCE_TYPE` | `COSINE_DISTANCE` | 距离算法 |
| `SPRING_AI_VECTORSTORE_PGVECTOR_INITIALIZE_SCHEMA` | `true` | 启动时初始化 pgvector 表结构 |
| `SPRING_AI_VECTORSTORE_PGVECTOR_MAX_DOCUMENT_BATCH_SIZE` | `50` | 单批向量化文档数，调小可降低单次请求压力 |

首次部署建议执行 [src/main/resources/database-schema.sql](src/main/resources/database-schema.sql) 补齐业务表；`vector_store` 可由 Spring AI 自动初始化。

### 4. MinIO

| 变量 | 默认/示例 | 说明 |
| --- | --- | --- |
| `MINIO_ENDPOINT` | `http://192.168.4.206:9000` | MinIO 服务地址 |
| `MINIO_ACCESS_KEY` | 空 | MinIO Access Key，敏感项 |
| `MINIO_SECRET_KEY` | 空 | MinIO Secret Key，敏感项 |
| `MINIO_BUCKET_NAME` | `doc-files` | 文档和报告所在 bucket |

### 5. Redis

| 变量 | 默认/示例 | 说明 |
| --- | --- | --- |
| `SPRING_DATA_REDIS_HOST` | `192.168.4.206` | Redis 主机 |
| `SPRING_DATA_REDIS_PORT` | `6379` | Redis 端口 |
| `SPRING_DATA_REDIS_PASSWORD` | 空 | Redis 密码，优先于 `REDIS_PASSWORD` |
| `REDIS_PASSWORD` | 空 | 兼容旧变量名 |
| `APP_REDIS_KEY_PREFIX` | 空 | Redis key 前缀，多环境共 Redis 时建议设置，如 `dev:` |
| `APP_REDIS_PARENT_KEYS_INCLUDE_LOGIN_ID` | `false` | 父文档 Redis key 是否包含登录用户；开启后建议重新建索 |

### 6. 上传限制

| 变量 | 默认/示例 | 说明 |
| --- | --- | --- |
| `SPRING_SERVLET_MULTIPART_MAX_FILE_SIZE` | `50MB` | 单文件上传大小限制 |
| `SPRING_SERVLET_MULTIPART_MAX_REQUEST_SIZE` | `50MB` | 单请求总上传大小限制 |

### 7. CAS 单点登录

| 变量 | 默认/示例 | 说明 |
| --- | --- | --- |
| `CAS_SERVER_URL` | `https://hscas.hstc.edu.cn/cas` | CAS 服务器基础地址 |
| `CAS_SERVICE_PORT` | `8080` | CAS 回调服务端口，通常与 `SERVER_PORT` 一致 |
| `CAS_SERVICE_URL` | `http://192.168.4.196:8080/api/sso/login` | CAS 回调地址 |
| `CAS_LOGIN_PATH` | `/login` | CAS 登录路径 |
| `CAS_LOGOUT_PATH` | `/logout` | CAS 退出路径 |
| `CAS_SERVICE_VALIDATE_PATH` | `/serviceValidate` | CAS ticket 校验路径 |
| `CAS_USER_ONLINE_DETECT_PATH` | `/login/userOnlineDetect` | CAS 在线检测路径 |
| `CAS_AUTH_ALLOWED_IDENTITY_TYPE_CODES` | `T01` | 允许登录的身份类型 code，逗号分隔；支持 `all` |
| `CAS_AUTH_ALLOWED_IDENTITY_TYPE_IDS` | 空 | 允许登录的身份类型 id；与 code 同时配置时优先使用 code |
| `CAS_AUTH_WHITELIST_LOGIN_IDS` | `202203049217,202303038136` | 登录白名单，命中后绕过身份类型限制 |
| `APP_ADMIN_ALLOWED_LOGIN_IDS` | 空 | 管理员登录 ID 白名单，空表示无人拥有管理员权限 |

#### CAS 跳过模式

跳过模式只建议用于本地开发或内网临时调试。开启后 `/api/auth/me`、`/api/auth/login`、`/api/sso/login` 会直接建立本地 Sa-Token 登录态，不再跳转 CAS。

| 变量 | 默认/示例 | 说明 |
| --- | --- | --- |
| `CAS_SKIP_ENABLED` | `false` | 是否开启 CAS 跳过模式 |
| `CAS_SKIP_LOGIN_ID` | `cas-skip-user` | 跳过模式下写入 Sa-Token 的 loginId |
| `CAS_SKIP_REAL_NAME` | `LocalDev` | 跳过模式下返回给前端展示的姓名 |
| `CAS_SKIP_AVATAR` | 空 | 跳过模式头像 URL |
| `CAS_SKIP_IDENTITY_TYPE_ID` | 空 | 跳过模式身份类型 ID |
| `CAS_SKIP_IDENTITY_TYPE_CODE` | `T01` | 跳过模式身份类型 code |
| `CAS_SKIP_IDENTITY_TYPE_NAME` | `CAS_SKIP` | 跳过模式身份类型名称 |

本地快速绕过 CAS：

```env
CAS_SKIP_ENABLED=true
CAS_SKIP_LOGIN_ID=202203049217
```

如果希望跳过用户拥有管理员权限，还需要把同一个 ID 放入 `APP_ADMIN_ALLOWED_LOGIN_IDS`。

### 8. OCR 配置

| 变量 | 默认/示例 | 说明 |
| --- | --- | --- |
| `OCR_MODEL` | `Qwen3-VL-8B-Instruct` | 图片页/扫描 PDF OCR 使用的视觉模型 |
| `OCR_TEXT_THRESHOLD` | `500` | 单页提取文字少于该字数时视为图片页 |
| `OCR_ENABLED` | `true` | 是否启用 OCR |
| `OCR_CHAT_COMPLETIONS_URL` | 空 | OCR Chat Completions 完整 URL；为空时由 OpenAI base-url 拼接 |
| `OCR_PAGE_RENDER_DPI` | `144` | PDF 页面渲染 DPI |
| `OCR_MAX_IMAGE_SIDE_PX` | `1536` | 送模型前图片长边像素上限 |
| `OCR_MAX_PDF_PAGES_TO_OCR` | `0` | 单份 PDF 最多 OCR 页数，`0` 表示不限制 |

## 核心功能

| 模块 | 主要接口 | 说明 |
| --- | --- | --- |
| 认证 | `/api/auth/*`, `/api/sso/login` | CAS 登录、退出、当前用户、跳过模式 |
| 文档对比 | `/api/doc-compare/sync`, `/api/doc-compare/stream` | 双文档同步/流式对比 |
| Agent 对比 | `/api/doc-compare/agent-sync`, `/api/doc-compare/agent-stream` | Agent 编排模式对比 |
| 知识库 | `/api/knowledge/*` | 上传、异步上传、状态查询、检索、预览、与知识库比对 |
| 文档预览 | `/api/doc-preview/raw`, `/api/doc-preview/compare` | 文档转 HTML、双文档 Diff |
| 仪表盘 | `/api/dashboard/*` | 统计、最近记录、报告 PDF 下载 |
| 论文审查 | `/api/paper/*`, `/api/hiagent/paper/*` | 论文任务提交、状态、结果、PDF |
| Agency Agents | `/api/agency-agents/*` | Agent 列表、会话、流式问答 |
| 管理端 | `/api/admin/*` | 文档、对比报告、论文报告管理 |

## 数据与存储

主要业务表结构统一维护在 [src/main/resources/database-schema.sql](src/main/resources/database-schema.sql)：

| 表 | 用途 |
| --- | --- |
| `doc_file_record` | 知识库文档、对象存储路径、处理状态 |
| `doc_compare_log` | 文档对比记录、相似度、风险等级、PDF 报告对象键 |
| `paper_task` | 论文审查任务、结果、报告 |
| `vector_store` | Spring AI pgvector 向量表 |

MinIO 中会保存原始文件、预览/下载对象和对比报告 PDF。Redis 用于保存父文档块，pgvector 保存子文档向量，二者通过 metadata 中的 parent key 关联。

## 对比报告 PDF 与中文字体

PDF 由 `CompareReportPdfService` 使用 openhtmltopdf 生成，字体只从 classpath 读取，不从外网下载。可用字体来源：

1. `src/main/resources/fonts/` 下的静态字体文件，例如 `fonts/NotoSansSC-Regular.ttf`
2. Maven 依赖 `com.helger.font:ph-fonts-noto-sans-sc`

常见现象：

| 现象 | 排查方向 |
| --- | --- |
| PDF 中文变方框或乱码 | 未嵌入中文字体，检查 jar 内是否有 NotoSans 字体 |
| `report_pdf_object` 为空 | PDF 生成或 MinIO 上传失败，查看 ERROR 日志 |
| 线上字体仍缺失 | 修改资源后未重新打包部署 |

可用命令：

```powershell
jar tf target\doc-ai-compare-server-0.0.1-SNAPSHOT.jar | findstr /i NotoSans
```

## 常用接口示例

```bash
curl -X POST "http://localhost:8080/api/doc-compare/sync" \
  -F "fileA=@base.docx" \
  -F "fileB=@compare.docx"

curl "http://localhost:8080/api/knowledge/search?query=研究基础&topK=5"

curl "http://localhost:8080/api/auth/me" \
  --cookie "satoken=..."
```

流式接口使用 SSE，前端需要用原生 `fetch` 和 `ReadableStream.getReader()` 读取。

## 前端联调

前端项目位于 `../doc-ai-compare-web`。联调时至少确认：

| 后端变量 | 前端影响 |
| --- | --- |
| `SERVER_PORT` | 前端 devProxy target 端口 |
| `APP_BASE_URL` | CAS service 地址的基础部分 |
| `APP_FRONTEND_URL` | CAS 成功/失败后跳回前端 |
| `CAS_SERVICE_URL` | CAS 回调到后端的完整地址 |
| `CAS_SKIP_ENABLED` | 本地可绕过统一认证，前端访问 `/api/auth/me` 会直接得到登录态 |

当前前端 `nuxt.config.ts` 中 `runtimeConfig.public.backendBaseUrl` 和 `nitro.devProxy['/api'].target` 都指向后端地址；改后端地址时需要同步修改前端配置。

## 故障排查

| 问题 | 处理 |
| --- | --- |
| `/api/auth/me` 一直未登录 | 检查 CAS cookie、`APP_FRONTEND_URL`、`CAS_SERVICE_URL`；本地可临时设置 `CAS_SKIP_ENABLED=true` |
| Redis 连接被拒绝 | 检查 `SPRING_DATA_REDIS_HOST`、端口、密码；无 Redis 时知识库搜索会缺少父文档上下文 |
| 向量检索报维度错误 | 检查 `SPRING_AI_VECTORSTORE_PGVECTOR_DIMENSIONS` 是否与 Embedding 模型一致 |
| MinIO 上传失败 | 检查 endpoint、access/secret、bucket 是否存在 |
| OCR 请求 404 或返回 HTML | 设置 `OCR_CHAT_COMPLETIONS_URL` 为网关真实 chat completions 地址 |
| 流式接口前端无输出 | 不要用 `$fetch` 包 SSE，使用原生 `fetch` 读取 stream |

## 项目结构

```text
src/main/java/fun/bujj/docaicompareserver/
├── common/          # Result、异常、工具类、安全上下文
├── config/          # CAS、MinIO、Dotenv、HTTP、属性配置
├── controller/      # API 控制器
├── mapper/          # MyBatis / MyBatis-Plus Mapper
├── model/           # entity / dto / vo
└── service/         # 业务服务、AI Agent、RAG、PDF、管理端
```

关键资源：

| 路径 | 用途 |
| --- | --- |
| `src/main/resources/application.properties` | 主配置 |
| `src/main/resources/database-schema.sql` | 业务表结构 |
| `src/main/resources/fonts/` | PDF 中文字体 |
| `src/main/resources/agency-agents/` | Agent 定义 |
| `.env.example` | 环境变量模板 |

## 开发注意事项

- 不要提交 `.env`、真实 API Key、数据库密码、MinIO 密钥。
- 修改配置项后，同步更新 `.env.example` 和本 README 的环境变量表。
- 修改 API 返回结构时，同时更新前端 `app/services/*` 类型定义。
- 开启 `APP_REDIS_PARENT_KEYS_INCLUDE_LOGIN_ID=true` 后，旧向量 metadata 的 parent key 可能与 Redis 新 key 不一致，建议重新建索。
- `SPRING_AI_VECTORSTORE_PGVECTOR_INITIALIZE_SCHEMA=true` 会尝试自动初始化 pgvector 扩展和表；生产环境可改为 false，并使用数据库迁移脚本管理。

## 最后检查

```powershell
.\mvnw.cmd test
git diff --check
```

Last reviewed: 2026-06-28
