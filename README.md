# AI 文档智能比对服务 (Doc-AI-Compare-Server)

## 项目概述

**doc-ai-compare-server** 是一个基于 Spring Boot 3.5 和 Spring AI 框架构建的智能文档对比分析服务端应用。该系统融合了向量检索、RAG（检索增强生成）、混合搜索、大模型分析等前沿技术，为用户提供高效的文档相似度检测、智能比对和知识库管理功能。

---

## 技术栈

| 类别 | 技术选型 |
|------|----------|
| **核心框架** | Spring Boot 3.5.9 + Java 17 |
| **AI 框架** | Spring AI 1.0.0-M6 |
| **大语言模型** | DeepSeek-V3.2 (通过 OpenAI 兼容 API) |
| **向量模型** | Qwen3-Embedding-0.6B |
| **重排序模型** | Qwen3-Reranker-0.6B |
| **数据库** | PostgreSQL + pgvector 扩展 |
| **缓存** | Redis (父文档存储) |
| **对象存储** | MinIO |
| **ORM** | MyBatis-Plus 3.5.7 + MyBatis-Plus-Join |
| **文档处理** | Apache POI 5.4.0 + Apache PDFBox 3.0.1 + Apache Tika |
| **工具库** | Hutool 5.8.26 + Lombok |

---

## 项目结构

```
src/main/java/fun/bujj/docaicompareserver/
├── DocAiCompareServerApplication.java   # 主启动类
├── common/                              # 通用模块
│   ├── Result.java                      # 统一API响应包装类
│   ├── exception.java                   # 异常定义
│   ├── constant/
│   │   └── RiskLevelEnum.java           # 风险等级枚举
│   └── utils/
│       ├── DocumentLoaderUtils.java     # 文档加载与分片工具
│       ├── SemanticTextSplitter.java    # 语义化文本切分器
│       ├── TextUtils.java               # 文本处理工具
│       ├── TextMatcherUtils.java        # 文本匹配工具
│       ├── VectorMathUtils.java         # 向量运算工具
│       └── JsonLenient.java             # JSON宽容解析器
├── config/                              # 配置类
│   ├── AiConfig.java                    # AI模型配置
│   ├── MinioConfig.java                 # MinIO客户端配置
│   └── HttpClientConfig.java            # HTTP客户端配置
├── controller/                          # 控制器层
│   ├── DocCompareController.java        # 文档对比接口
│   ├── DocCompareAgentController.java   # Agent模式对比接口
│   ├── DocPreviewController.java        # 文档预览接口
│   ├── KnowledgeController.java         # 知识库管理接口
│   └── DocCompareLogController.java     # 仪表盘数据接口
├── mapper/                              # MyBatis Mapper
│   ├── DocFileRecordMapper.java         # 文件记录Mapper
│   └── DocCompareLogMapper.java         # 对比记录Mapper
├── model/                               # 数据模型
│   ├── entity/                          # 数据库实体
│   │   ├── DocFileRecord.java           # 文件记录实体
│   │   └── DocCompareLog.java           # 对比记录实体
│   ├── dto/                             # 数据传输对象
│   │   ├── AiComparisonResultDTO.java   # AI分析结果DTO
│   │   ├── DocCompareSaveDTO.java       # 对比保存DTO
│   │   ├── StreamEventDTO.java          # SSE流事件DTO
│   │   ├── RerankRequestDTO.java        # Rerank请求DTO
│   │   └── RerankResponseDTO.java       # Rerank响应DTO
│   └── vo/                              # 视图对象
│       ├── DocCompareResponseVO.java    # 对比响应VO
│       ├── DocCompareLogVO.java         # 对比记录VO
│       ├── DocDiffVO.java               # 差异对比VO
│       ├── DocPreviewVO.java            # 文档预览VO
│       ├── DocumentSearchVO.java        # 文档搜索VO
│       ├── FileSimilarityVO.java        # 文件相似度VO
│       └── UploadResultVO.java          # 上传结果VO
└── service/                             # 服务层
    ├── MinioService.java                # MinIO 上传/预签名（含对比报告 PDF）
    ├── biz/                             # 业务服务
    │   ├── DocCompareLogService.java    # 对比记录服务
    │   ├── CompareReportPdfService.java # 对比报告 HTML→PDF（classpath 中文字体）
    │   ├── DocDiffService.java          # 差异对比服务
    │   └── DocPreviewService.java       # 文档预览服务
    └── ai/                              # AI相关服务
        ├── agent/
        │   ├── DocCompareService.java   # 核心对比服务
        │   └── DocAgentOrchestrator.java# Agent编排服务
        ├── rag/
        │   ├── KnowledgeBaseService.java# 知识库服务
        │   ├── HybridSearchService.java # 混合检索服务
        │   ├── BM25Retriever.java       # BM25检索器
        │   └── ParentDocumentStore.java # 父文档存储
        └── tool/
            ├── CompareAgentTools.java   # Agent工具集
            └── RerankService.java       # 重排序服务
```

---

## 核心功能模块

### 1. 智能文档对比

**文件位置**: `service/ai/agent/DocCompareService.java`

支持两种对比模式：
- **同步对比** (`/api/doc-compare/sync`): 一次性返回完整对比结果
- **流式对比** (`/api/doc-compare/stream`): 通过 SSE 实时推送分析进度

**对比流程**:
1. 文档解析与语义分片（使用 SemanticTextSplitter）
2. 向量化计算（调用 Embedding 模型）
3. 计算全局相似度（向量余弦相似度）
4. 寻找相似片段对（阈值 0.78）
5. AI 深度分析（调用 LLM 进行语义比对）
6. 结果落库与效能统计；生成对比报告 PDF，上传 MinIO，并在 `doc_compare_log.report_pdf_object` 写入对象键

#### 对比报告 PDF 与中文字体（离线，无网络下载）

**相关代码**：`service/biz/CompareReportPdfService.java`（openhtmltopdf）、`service/MinioService.java`（上传）、`controller/DocCompareLogController.java`（预签名下载接口）。

**字体来源（仅 classpath，不从外网拉取）**：

1. **本模块资源**：将 Noto Sans SC **静态**字体放到 `src/main/resources/fonts/`，文件名须与代码中的候选路径**完全一致**（区分大小写），例如：
   - `fonts/NotoSansSC-Regular.ttf`（推荐）
   - `fonts/NotoSansSC-Regular.otf`
   - `fonts/NotoSansCJKsc-Regular.otf`
   - `fonts/NotoSansSC[wght].ttf`（Google 可变字体常见默认文件名；PDF 嵌入更推荐使用上面的 **Regular** 静态字重文件）
2. **Maven 依赖内置**：`pom.xml` 中 `com.helger.font:ph-fonts-noto-sans-sc` 会在 jar 内提供 `fonts/ttf/NotoSansSC/NotoSansSC-Regular.ttf`（约增加数十 MB 包体）。

**字体缺失时的现象与排查**：

| 现象 | 可能原因 |
|------|----------|
| 日志出现多行 `[对比报告 PDF] 未找到可用的中文字体文件…` | 上述 classpath 路径均不存在或 `getInputStream` 失败 |
| PDF 能下载但中文为方框、乱码或与英文重叠 | 未嵌入中文字体，属字体缺失的典型表现 |
| `report_pdf_object` 为空 | PDF 生成或上传 MinIO 失败（需结合该次请求的 ERROR 日志） |

**排查步骤**：① 本地 `mvn package` 后执行 `jar tf target/*.jar | findstr /i NotoSans`（Linux/macOS 用 `jar tf … \| grep -i noto`）确认字体是否打进包；② 仅改源码目录未重新打包部署时，线上仍无字体；③ 将 `logging.level.fun.bujj.docaicompareserver.service.biz.CompareReportPdfService=debug` 可看到具体哪条 classpath 读取失败。

### 2. 知识库管理 (RAG)

**文件位置**: `service/ai/rag/KnowledgeBaseService.java`

**核心特性**:
- **父子索引策略**: 子文档（~300字符）存 pgvector，父文档（~1200字符）存 Redis
- **混合检索**: 向量检索 + BM25 关键词检索，通过 RRF 算法融合
- **Rerank 精排**: 调用 Qwen3-Reranker 模型进行精准重排序
- **文件秒传**: 基于 MD5 哈希去重

### 3. 文档预览与差异对比

**文件位置**: `service/biz/DocPreviewService.java`, `service/biz/DocDiffService.java`

- 支持 .doc 格式转 HTML 预览
- 基于 DiffUtils 算法进行双文件差异对比
- 生成带红绿高亮的 HTML 差异报告

### 4. 仪表盘统计

**文件位置**: `controller/DocCompareLogController.java`

提供数据面板核心指标：
- 今日对比次数（含环比）
- 平均相似度（含环比）
- 高风险文档数
- 知识库文档总量
- 效能统计（平均耗时、节省工时）

---

## API 接口定义

### 文档对比模块

| 接口 | 方法 | 说明 |
|------|------|------|
| `/api/doc-compare/sync` | POST | 同步文档对比 |
| `/api/doc-compare/stream` | POST | 流式文档对比 (SSE) |
| `/api/doc-compare/agent-sync` | POST | Agent模式同步对比 |
| `/api/doc-compare/agent-stream` | POST | Agent模式流式对比 |

**请求示例**:
```bash
# 同步对比
curl -X POST "http://localhost:8082/api/doc-compare/sync" \
  -H "Content-Type: multipart/form-data" \
  -F "baseFile=@document1.pdf" \
  -F "compareFile=@document2.pdf"

# 流式对比 (SSE)
curl -X POST "http://localhost:8082/api/doc-compare/stream" \
  -H "Content-Type: multipart/form-data" \
  -F "baseFile=@document1.pdf" \
  -F "compareFile=@document2.pdf"
```

**响应示例**:
```json
{
  "code": 200,
  "message": "success",
  "data": {
    "similarity": 0.85,
    "riskLevel": "LOW",
    "summary": "两份文档整体相似度较高，主要差异在于...",
    "similarChunks": [
      {
        "baseContent": "原始文档片段...",
        "compareContent": "对比文档片段...",
        "chunkSimilarity": 0.92
      }
    ],
    "processTimeMs": 3500
  }
}
```

### 知识库模块

| 接口 | 方法 | 说明 |
|------|------|------|
| `/api/knowledge/upload` | POST | 上传文档到知识库 |
| `/api/knowledge/search` | GET | 语义搜索 |
| `/api/knowledge/preview/{docId}` | GET | 获取文件预览链接 |
| `/api/knowledge/compare-upload` | POST | 上传文件与知识库比对 |

**请求示例**:
```bash
# 上传文档
curl -X POST "http://localhost:8082/api/knowledge/upload" \
  -H "Content-Type: multipart/form-data" \
  -F "file=@contract.pdf" \
  -F "fileType=合同"

# 语义搜索
curl -X GET "http://localhost:8082/api/knowledge/search?query=付款条款&topK=5"
```

**响应示例**:
```json
{
  "code": 200,
  "message": "success",
  "data": [
    {
      "docId": "uuid-xxx",
      "fileName": "contract.pdf",
      "content": "相关文档内容片段...",
      "score": 0.89
    }
  ]
}
```

### 文档预览模块

| 接口 | 方法 | 说明 |
|------|------|------|
| `/api/doc-preview/raw` | POST | 纯文档预览（转HTML） |
| `/api/doc-preview/compare` | POST | 双文档差异对比 |

### 仪表盘模块

| 接口 | 方法 | 说明 |
|------|------|------|
| `/api/dashboard/stats` | GET | 获取仪表盘核心指标 |
| `/api/dashboard/recent` | GET | 获取最近对比动态 |

**响应示例**:
```json
{
  "code": 200,
  "data": {
    "todayCompareCount": 42,
    "todayCompareGrowth": 15.5,
    "avgSimilarity": 0.72,
    "similarityGrowth": -3.2,
    "highRiskCount": 5,
    "knowledgeDocCount": 128,
    "avgProcessTimeMs": 2800,
    "totalSavedManHours": 126.5
  }
}
```

---

## 数据库设计

### 表: `doc_file_record` (文件记录表)

| 字段 | 类型 | 说明 |
|------|------|------|
| id | VARCHAR(36) | 主键 UUID |
| file_name | VARCHAR(255) | 文件名 |
| file_type | VARCHAR(50) | 文件类型（合同、标书等） |
| file_hash | VARCHAR(32) | MD5 哈希值 |
| storage_path | VARCHAR(500) | MinIO 存储路径 |
| chunk_count | INTEGER | 切片数量 |
| status | VARCHAR(32) | 处理状态（PROCESSING/READY/FAILED） |
| create_time | TIMESTAMP | 创建时间 |

**建表SQL**：完整结构已统一到 `src/main/resources/database-schema.sql`。首次部署或补齐缺失表时，优先执行该脚本。
```sql
CREATE TABLE doc_file_record (
    id VARCHAR(36) PRIMARY KEY,
    file_name VARCHAR(255) NOT NULL,
    file_type VARCHAR(50),
    file_hash VARCHAR(32) NOT NULL,
    storage_path VARCHAR(500) NOT NULL,
    chunk_count INTEGER DEFAULT 0,
    status VARCHAR(32) NOT NULL DEFAULT 'READY',
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_doc_file_record_file_hash ON doc_file_record(file_hash);
CREATE INDEX idx_doc_file_record_create_time ON doc_file_record(create_time);
```

### 表: `doc_compare_log` (对比记录表)

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGSERIAL | 主键 |
| base_doc_id | VARCHAR(36) | 基准文档ID |
| compare_doc_id | VARCHAR(36) | 对比文档ID |
| similarity | DECIMAL(5,4) | 相似度 (0-1) |
| risk_level | VARCHAR(10) | 风险等级 (HIGH/MEDIUM/LOW) |
| result_summary | TEXT | AI 分析摘要 |
| process_time_ms | INTEGER | 处理耗时（毫秒） |
| token_usage | INTEGER | Token 消耗 |
| saved_man_hours | DECIMAL(6,2) | 节省工时 |
| create_by | VARCHAR | 操作人 ID |
| base_file_name | VARCHAR | 基准文件名快照 |
| compare_file_name | VARCHAR | 对比文件名快照 |
| report_pdf_object | VARCHAR | MinIO 对象键（对比报告 PDF）；为空表示未生成或失败 |
| create_time | TIMESTAMP | 创建时间 |

**建表SQL**：完整结构已统一到 `src/main/resources/database-schema.sql`。首次部署或补齐缺失表时，优先执行该脚本；旧的零散增量 SQL 已合并移除。
```sql
CREATE TABLE doc_compare_log (
    id BIGSERIAL PRIMARY KEY,
    base_doc_id VARCHAR(36) NOT NULL,
    compare_doc_id VARCHAR(36) NOT NULL,
    similarity DECIMAL(5,4),
    risk_level VARCHAR(10),
    result_summary TEXT,
    process_time_ms INTEGER,
    token_usage INTEGER,
    saved_man_hours DECIMAL(6,2),
    create_by VARCHAR(64),
    base_file_name VARCHAR(512),
    compare_file_name VARCHAR(512),
    report_pdf_object VARCHAR(512),
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_base_doc ON doc_compare_log(base_doc_id);
CREATE INDEX idx_compare_doc ON doc_compare_log(compare_doc_id);
CREATE INDEX idx_create_time ON doc_compare_log(create_time);
CREATE INDEX idx_risk_level ON doc_compare_log(risk_level);
```

### 表: `vector_store` (向量存储表)

由 Spring AI 自动创建，用于存储文档向量。

```sql
-- Spring AI 自动创建，结构如下：
CREATE EXTENSION IF NOT EXISTS vector;
CREATE EXTENSION IF NOT EXISTS hstore;
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

CREATE TABLE vector_store (
    id UUID DEFAULT uuid_generate_v4() PRIMARY KEY,
    content TEXT,
    metadata JSON,
    embedding VECTOR(1024)
);

CREATE INDEX IF NOT EXISTS spring_ai_vector_index
    ON vector_store USING HNSW (embedding vector_cosine_ops);
```

---

## 配置文件

**文件位置**: `src/main/resources/application.properties`

```properties
# ==================== 应用配置 ====================
spring.application.name=doc-ai-compare-server
server.port=${SERVER_PORT:8080}

# ==================== AI 模型配置 ====================
# OpenAI 兼容 API 配置
spring.ai.openai.base-url=https://mdapi.hstc.edu.cn
spring.ai.openai.api-key=${OPENAI_API_KEY:}

# 对话模型配置
spring.ai.openai.chat.options.model=Qwen Flash
spring.ai.openai.chat.options.temperature=0.7

# 向量模型配置 (Qwen3-Embedding)
spring.ai.openai.embedding.options.model=Qwen3-Embedding-0.6B

# ==================== PostgreSQL 数据源 ====================
spring.datasource.url=${SPRING_DATASOURCE_URL:jdbc:postgresql://192.168.4.206:5432/doc_ai_db}
spring.datasource.username=${DB_USERNAME:postgres}
spring.datasource.password=${DB_PASSWORD:}
spring.datasource.driver-class-name=org.postgresql.Driver

# HikariCP 连接池配置
spring.datasource.hikari.maximum-pool-size=10
spring.datasource.hikari.minimum-idle=5
spring.datasource.hikari.idle-timeout=300000
spring.datasource.hikari.connection-timeout=20000

# ==================== pgvector 配置 ====================
spring.ai.vectorstore.pgvector.dimensions=1024
spring.ai.vectorstore.pgvector.index-type=HNSW
spring.ai.vectorstore.pgvector.distance-type=COSINE_DISTANCE
spring.ai.vectorstore.pgvector.initialize-schema=true

# ==================== Redis 配置 ====================
spring.data.redis.host=${SPRING_DATA_REDIS_HOST:192.168.4.206}
spring.data.redis.port=${SPRING_DATA_REDIS_PORT:6379}
spring.data.redis.password=${REDIS_PASSWORD:}
spring.data.redis.database=0

# ==================== MinIO 配置 ====================
minio.endpoint=${MINIO_ENDPOINT:http://192.168.4.206:9000}
minio.access-key=${MINIO_ACCESS_KEY:}
minio.secret-key=${MINIO_SECRET_KEY:}
minio.bucket-name=doc-files

# ==================== 文件上传配置 ====================
spring.servlet.multipart.max-file-size=50MB
spring.servlet.multipart.max-request-size=50MB

# ==================== MyBatis-Plus 配置 ====================
mybatis-plus.mapper-locations=classpath:mapper/**/*.xml
mybatis-plus.configuration.map-underscore-to-camel-case=true
mybatis-plus.configuration.log-impl=org.apache.ibatis.logging.stdout.StdOutImpl

# ==================== 日志配置 ====================
logging.level.fun.bujj=DEBUG
logging.level.org.springframework.ai=DEBUG
```

---

## 核心算法说明

### 1. 语义化文本切分

**文件位置**: `common/utils/SemanticTextSplitter.java`

按优先级切分文本：
1. Markdown 标题 (`## `, `# `)
2. 段落边界 (`\n\n`)
3. 行边界 (`\n`)
4. 句子边界 (`。`, `！`, `？`)
5. 英文句子边界 (`.`, `!`, `?`)

支持滑动窗口重叠（约 15%），防止关键信息被切断。

**切分参数**:
- 子文档目标长度: ~300 字符
- 父文档目标长度: ~1200 字符
- 重叠窗口: ~15%

### 2. 混合检索 (Hybrid Search)

**文件位置**: `service/ai/rag/HybridSearchService.java`

```
向量检索 (topK*4) ──┐
                    ├──► RRF 融合 ──► 返回 topK 候选集
BM25 检索 (topK*4) ─┘
```

**RRF 融合公式**:
```
score(d) = Σ 1 / (k + rank(d))
```
其中 k=60，为标准 RRF 常数。

**向量检索**:
- 使用 pgvector 的 HNSW 索引
- 余弦距离计算相似度
- 支持元数据过滤

**BM25 检索**:
- 基于词频和逆文档频率
- 考虑文档长度归一化
- 支持中文分词

### 3. 相似度评分算法

**综合评分公式**:
```
finalScore = vectorScore * 0.4 + (aiScore / 100) * 0.6
```

**风险判定规则**:
| 风险等级 | 判定条件 |
|---------|---------|
| HIGH | 任一片段 AI 分数 < 60 |
| MEDIUM | 综合分数 < 0.8 且无高危片段 |
| LOW | 其他情况 |

### 4. 父子文档索引策略

```
原始文档
    │
    ├── 父文档 (~1200字符) ──► Redis (按 docId:chunkIndex 存储)
    │                              │
    │                              └── 用于最终结果展示
    │
    └── 子文档 (~300字符) ──► pgvector
                                   │
                                   └── 用于精准检索
```

**优势**:
- 检索精度高（小切片向量更精准）
- 上下文完整（返回父文档）
- 存储成本低（向量库只存小切片）

---

## 部署指南

### 环境要求

| 组件 | 版本要求 |
|------|----------|
| JDK | 17+ |
| PostgreSQL | 14+ (需安装 pgvector 扩展) |
| Redis | 6+ |
| MinIO | 最新版 |

### Docker Compose 快速部署

```yaml
version: '3.8'

services:
  postgres:
    image: pgvector/pgvector:pg16
    environment:
      POSTGRES_DB: doc_ai_db
      POSTGRES_USER: postgres
      POSTGRES_PASSWORD: password
    ports:
      - "5432:5432"
    volumes:
      - postgres_data:/var/lib/postgresql/data

  redis:
    image: redis:7-alpine
    ports:
      - "6379:6379"
    volumes:
      - redis_data:/data

  minio:
    image: minio/minio:latest
    command: server /data --console-address ":9001"
    environment:
      MINIO_ROOT_USER: minioadmin
      MINIO_ROOT_PASSWORD: minioadmin
    ports:
      - "9000:9000"
      - "9001:9001"
    volumes:
      - minio_data:/data

  app:
    build: .
    ports:
      - "8082:8082"
    environment:
      SPRING_DATASOURCE_URL: jdbc:postgresql://postgres:5432/doc_ai_db
      SPRING_DATASOURCE_USERNAME: postgres
      SPRING_DATASOURCE_PASSWORD: password
      SPRING_DATA_REDIS_HOST: redis
      MINIO_ENDPOINT: http://minio:9000
      OPENAI_API_KEY: your-api-key
    depends_on:
      - postgres
      - redis
      - minio

volumes:
  postgres_data:
  redis_data:
  minio_data:
```

### 手动部署

#### 1. 安装 PostgreSQL + pgvector

```bash
# macOS
brew install postgresql@16
brew install pgvector

# Ubuntu/Debian
sudo apt-get install postgresql-16 postgresql-16-pgvector

# 创建数据库
psql -U postgres
CREATE DATABASE doc_ai_db;
CREATE EXTENSION vector;
```

#### 2. 安装 Redis

```bash
# macOS
brew install redis
brew services start redis

# Ubuntu/Debian
sudo apt-get install redis-server
sudo systemctl start redis
```

#### 3. 安装 MinIO

```bash
# Docker 方式
docker run -d \
  --name minio \
  -p 9000:9000 \
  -p 9001:9001 \
  -v ~/minio-data:/data \
  minio/minio server /data --console-address ":9001"

# 创建 bucket
mc alias set local http://localhost:9000 minioadmin minioadmin
mc mb local/doc-files
```

#### 4. 构建与运行

```bash
# 克隆项目
git clone https://github.com/your-repo/doc-ai-compare-server.git
cd doc-ai-compare-server

# Maven 构建
./mvnw clean package -DskipTests

# 运行
java -jar target/doc-ai-compare-server-0.0.1-SNAPSHOT.jar

# 或使用环境变量
export OPENAI_API_KEY=your-api-key
java -jar target/doc-ai-compare-server-0.0.1-SNAPSHOT.jar
```

---

## 开发指南

### 本地开发环境搭建

```bash
# 1. 安装依赖
./mvnw install

# 2. 启动开发环境 (需要先启动 PostgreSQL, Redis, MinIO)
./mvnw spring-boot:run

# 3. 访问接口文档
# http://localhost:8082/swagger-ui.html
```

### 代码规范

- 遵循阿里巴巴 Java 开发手册
- 使用 Lombok 简化代码
- 统一使用 Result 包装响应
- 异常统一处理

### 分支管理

```
master   ──► 生产环境
   │
   ├── develop ──► 开发环境
   │      │
   │      ├── feature/xxx ──► 功能分支
   │      └── bugfix/xxx  ──► 修复分支
   │
   └── release/x.x ──► 发布分支
```

---

## 开发状态

| 功能模块 | 状态 | 说明 |
|---------|------|------|
| 核心文档对比功能 | ✅ 已完成 | 支持同步/流式对比 |
| 知识库管理 (RAG) | ✅ 已完成 | 支持上传、检索、预览 |
| 混合检索 | ✅ 已完成 | 向量+BM25+RRF融合 |
| 父子索引 | ✅ 已完成 | 子文档向量+父文档Redis |
| 数据面板统计 | ✅ 已完成 | 核心指标+趋势图 |
| Rerank 精排 | ✅ 已完成 | Qwen3-Reranker |
| 文档预览 | ✅ 已完成 | 支持PDF/Word转HTML |
| 文件检索优化 | 🔄 进行中 | 性能优化 |

---

## 项目特色

1. **多模态文档支持**: 通过 Apache Tika 支持 PDF、Word、TXT 等多种格式
2. **智能语义分析**: 结合向量检索与大模型分析，提供深度语义对比
3. **流式响应**: 支持 SSE 实时推送，提升用户体验
4. **效能可量化**: 自动计算节省工时，提供 ROI 数据
5. **高可用设计**: 网络重试、指数退避、JSON 宽容解析等容错机制
6. **混合检索**: 向量检索与 BM25 关键词检索融合，兼顾语义与精确匹配
7. **父子索引**: 小切片精准检索 + 大切片完整上下文

---

## 常见问题

### Q1: pgvector 扩展安装失败？

```bash
# 确保 PostgreSQL 版本兼容
psql -c "SELECT version();"

# 手动安装扩展
CREATE EXTENSION IF NOT EXISTS vector;
```

### Q2: MinIO 连接超时？

检查 MinIO 服务状态和端口配置，确保 `minio.endpoint` 配置正确。

### Q3: 向量维度不匹配？

确保 `spring.ai.vectorstore.pgvector.dimensions` 与 Embedding 模型输出维度一致：
- Qwen3-Embedding-0.6B: 1024 维

### Q4: Token 消耗过高？

调整以下参数：
- 减少切片数量（增大切片长度）
- 降低 topK 值
- 使用更短的 prompt 模板

### Q5: 对比报告 PDF 中文方框或 `report_pdf_object` 为空？

参见上文「对比报告 PDF 与中文字体」：确认 `fonts/` 下静态字体文件名与 classpath 候选一致、或 fat jar 内含 `ph-fonts-noto-sans-sc`；修改资源后必须重新打包部署；查看 WARN/ERROR 与 `CompareReportPdfService` 的 DEBUG 日志。

---

## 贡献指南

1. Fork 本仓库
2. 创建功能分支 (`git checkout -b feature/AmazingFeature`)
3. 提交更改 (`git commit -m 'Add some AmazingFeature'`)
4. 推送到分支 (`git push origin feature/AmazingFeature`)
5. 创建 Pull Request

---

## 许可证

本项目采用 MIT 许可证 - 详见 [LICENSE](LICENSE) 文件

---

## 联系方式

- 项目地址: https://github.com/your-repo/doc-ai-compare-server
- 问题反馈: https://github.com/your-repo/doc-ai-compare-server/issues

---

## 致谢

- [Spring AI](https://spring.io/projects/spring-ai) - AI 应用开发框架
- [pgvector](https://github.com/pgvector/pgvector) - PostgreSQL 向量扩展
- [DeepSeek](https://www.deepseek.com/) - 大语言模型
- [Qwen](https://github.com/QwenLM/Qwen) - 向量与重排序模型
