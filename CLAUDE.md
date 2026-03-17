# CLAUDE.md - AI 文档智能比对服务项目指南

> 本文件为 Claude AI 提供项目上下文，帮助更好地理解和操作本项目。

---

## 项目概述

**doc-ai-compare-server** 是一个基于 Spring Boot 3.5 + Spring AI 框架构建的智能文档对比分析服务。核心功能包括：

- 智能文档对比（支持同步/流式两种模式）
- 知识库管理（RAG 检索增强生成）
- 文档预览与差异对比
- 数据仪表盘统计

---

## 技术栈

| 类别 | 技术 |
|------|------|
| 核心框架 | Spring Boot 3.5.9 + Java 17 |
| AI 框架 | Spring AI 1.0.0-M6 |
| 大语言模型 | DeepSeek-V3.2 (SiliconFlow API) |
| 向量模型 | Qwen3-Embedding-0.6B (1024维) |
| 重排序模型 | Qwen3-Reranker-0.6B |
| 数据库 | PostgreSQL 16 + pgvector 扩展 |
| 缓存 | Redis (父文档存储) |
| 对象存储 | MinIO |
| ORM | MyBatis-Plus 3.5.7 |
| 文档处理 | Apache POI 5.4.0 + PDFBox 3.0.1 + Tika |

---

## 项目结构

```
src/main/java/fun/bujj/docaicompareserver/
├── DocAiCompareServerApplication.java   # 主启动类
│
├── common/                              # 通用模块
│   ├── Result.java                      # 统一响应包装 (code, message, data)
│   ├── exception.java                   # 业务异常定义
│   ├── constant/
│   │   └── RiskLevelEnum.java           # 风险等级: HIGH/MEDIUM/LOW
│   └── utils/
│       ├── DocumentLoaderUtils.java     # 文档加载、解析、分片
│       ├── SemanticTextSplitter.java    # 语义化文本切分器
│       ├── TextUtils.java               # 文本清洗工具
│       ├── TextMatcherUtils.java        # 文本匹配工具
│       ├── VectorMathUtils.java         # 向量运算（余弦相似度）
│       └── JsonLenient.java             # JSON宽容解析（处理LLM输出）
│
├── config/                              # 配置类
│   ├── AiConfig.java                    # AI模型Bean配置
│   ├── MinioConfig.java                 # MinIO客户端配置
│   └── HttpClientConfig.java            # HTTP客户端（重试、超时）
│
├── controller/                          # 控制器层
│   ├── DocCompareController.java        # 文档对比接口 (/api/doc-compare)
│   ├── DocCompareAgentController.java   # Agent模式对比接口
│   ├── DocPreviewController.java        # 文档预览接口 (/api/doc-preview)
│   ├── KnowledgeController.java         # 知识库接口 (/api/knowledge)
│   └── DocCompareLogController.java     # 仪表盘接口 (/api/dashboard)
│
├── mapper/                              # MyBatis Mapper
│   ├── DocFileRecordMapper.java         # 文件记录
│   └── DocCompareLogMapper.java         # 对比记录
│
├── model/
│   ├── entity/                          # 数据库实体
│   │   ├── DocFileRecord.java           # 文件记录表映射
│   │   └── DocCompareLog.java           # 对比记录表映射
│   ├── dto/                             # 数据传输对象
│   │   ├── AiComparisonResultDTO.java   # AI分析结果
│   │   ├── DocCompareSaveDTO.java       # 对比结果保存
│   │   ├── StreamEventDTO.java          # SSE事件封装
│   │   ├── RerankRequestDTO.java        # Rerank请求
│   │   └── RerankResponseDTO.java       # Rerank响应
│   └── vo/                              # 视图对象
│       ├── DocCompareResponseVO.java    # 对比响应
│       ├── DocCompareLogVO.java         # 对比记录
│       ├── DocDiffVO.java               # 差异对比
│       ├── DocPreviewVO.java            # 文档预览
│       ├── DocumentSearchVO.java        # 文档搜索
│       ├── FileSimilarityVO.java        # 文件相似度
│       └── UploadResultVO.java          # 上传结果
│
├── service/
│   ├── biz/                             # 业务服务
│   │   ├── DocCompareLogService.java    # 对比记录CRUD
│   │   ├── DocDiffService.java          # 差异对比算法
│   │   └── DocPreviewService.java       # 文档转HTML预览
│   │
│   └── ai/                              # AI相关服务
│       ├── agent/
│       │   ├── DocCompareService.java   # 核心对比服务
│       │   └── DocAgentOrchestrator.java# Agent编排器
│       ├── rag/
│       │   ├── KnowledgeBaseService.java# 知识库核心服务
│       │   ├── HybridSearchService.java # 混合检索（向量+BM25）
│       │   ├── BM25Retriever.java       # BM25算法实现
│       │   └── ParentDocumentStore.java # 父文档Redis存储
│       └── tool/
│           ├── CompareAgentTools.java   # Agent工具函数
│           └── RerankService.java       # Rerank精排服务
│
└── resources/
    ├── application.properties           # 主配置文件
    └── mapper/                          # MyBatis XML映射
```

---

## 核心功能详解

### 1. 智能文档对比 (DocCompareService)

**流程**:
```
文档上传 → 解析分片 → 向量化 → 相似度计算 → 相似片段匹配 → AI分析 → 结果落库
```

**关键参数**:
- 相似片段阈值: 0.78
- 向量维度: 1024
- 子文档长度: ~300字符
- 父文档长度: ~1200字符

**两种模式**:
- `/api/doc-compare/sync` - 同步返回完整结果
- `/api/doc-compare/stream` - SSE流式推送进度

### 2. 知识库管理 (KnowledgeBaseService)

**父子索引策略**:
```
原始文档
    ├── 父文档 (~1200字符) → Redis (docId:chunkIndex)
    │                           └── 用于返回完整上下文
    └── 子文档 (~300字符) → pgvector
                                └── 用于精准检索
```

**混合检索流程**:
```
Query
  ├── 向量检索 (topK*4) ──┐
  │                       ├──► RRF融合 ──► topK候选 ──► Rerank精排 ──► 最终结果
  └── BM25检索 (topK*4) ──┘
```

**RRF公式**: `score(d) = Σ 1/(k + rank(d))`，k=60

### 3. 语义化文本切分 (SemanticTextSplitter)

**切分优先级**:
1. Markdown标题 (`## `, `# `)
2. 段落边界 (`\n\n`)
3. 行边界 (`\n`)
4. 中文句号 (`。！？`)
5. 英文句号 (`.!?`)

**滑动窗口**: ~15%重叠，防止关键信息切断

### 4. 相似度评分算法

**综合评分**:
```java
finalScore = vectorScore * 0.4 + (aiScore / 100) * 0.6
```

**风险判定**:
| 风险等级 | 条件 |
|---------|------|
| HIGH | 任一片段 AI分数 < 60 |
| MEDIUM | 综合分数 < 0.8 且无高危 |
| LOW | 其他 |

---

## API 接口列表

### 文档对比
| 接口 | 方法 | 说明 |
|------|------|------|
| `/api/doc-compare/sync` | POST | 同步对比 |
| `/api/doc-compare/stream` | POST | 流式对比(SSE) |
| `/api/doc-compare/agent-sync` | POST | Agent同步对比 |
| `/api/doc-compare/agent-stream` | POST | Agent流式对比 |

### 知识库
| 接口 | 方法 | 说明 |
|------|------|------|
| `/api/knowledge/upload` | POST | 上传文档 |
| `/api/knowledge/search` | GET | 语义搜索 |
| `/api/knowledge/preview/{docId}` | GET | 预览文档 |
| `/api/knowledge/compare-upload` | POST | 与知识库比对 |

### 文档预览
| 接口 | 方法 | 说明 |
|------|------|------|
| `/api/doc-preview/raw` | POST | 文档转HTML |
| `/api/doc-preview/compare` | POST | 双文档差异对比 |

### 仪表盘
| 接口 | 方法 | 说明 |
|------|------|------|
| `/api/dashboard/stats` | GET | 核心指标 |
| `/api/dashboard/recent` | GET | 最近动态 |

---

## 数据库结构

### doc_file_record (文件记录)
```sql
CREATE TABLE doc_file_record (
    id VARCHAR(36) PRIMARY KEY,          -- UUID
    file_name VARCHAR(255) NOT NULL,     -- 文件名
    file_type VARCHAR(50),                -- 类型: 合同/标书/等
    file_hash VARCHAR(32) NOT NULL,      -- MD5去重
    storage_path VARCHAR(500) NOT NULL,  -- MinIO路径
    chunk_count INTEGER DEFAULT 0,       -- 切片数
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
```

### doc_compare_log (对比记录)
```sql
CREATE TABLE doc_compare_log (
    id BIGSERIAL PRIMARY KEY,
    base_doc_id VARCHAR(36) NOT NULL,    -- 基准文档ID
    compare_doc_id VARCHAR(36) NOT NULL, -- 对比文档ID
    similarity DECIMAL(5,4),              -- 相似度 0-1
    risk_level VARCHAR(10),              -- HIGH/MEDIUM/LOW
    result_summary TEXT,                  -- AI分析摘要
    process_time_ms INTEGER,             -- 耗时(ms)
    token_usage INTEGER,                  -- Token消耗
    saved_man_hours DECIMAL(6,2),        -- 节省工时
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
```

### vector_store (向量存储 - Spring AI自动管理)
```sql
CREATE TABLE vector_store (
    id VARCHAR(36) PRIMARY KEY,
    content TEXT,
    metadata JSONB,
    embedding VECTOR(1024)
);
-- HNSW索引，余弦距离
```

---

## 配置说明

### 必需配置项

```properties
# AI模型API
spring.ai.openai.base-url=https://api.siliconflow.cn
spring.ai.openai.api-key=<YOUR_API_KEY>

# 数据库
spring.datasource.url=jdbc:postgresql://localhost:5432/doc_ai_db
spring.datasource.username=postgres
spring.datasource.password=<PASSWORD>

# pgvector
spring.ai.vectorstore.pgvector.dimensions=1024

# Redis
spring.data.redis.host=localhost
spring.data.redis.port=6379

# MinIO
minio.endpoint=http://localhost:9000
minio.access-key=minioadmin
minio.secret-key=minioadmin
minio.bucket-name=doc-files
```

### 环境变量

| 变量 | 说明 | 默认值 |
|------|------|--------|
| `SILICONFLOW_API_KEY` | AI模型API密钥 | - |
| `DB_HOST` | 数据库主机 | localhost |
| `DB_PORT` | 数据库端口 | 5432 |
| `DB_NAME` | 数据库名 | doc_ai_db |
| `DB_USERNAME` | 数据库用户 | postgres |
| `DB_PASSWORD` | 数据库密码 | - |
| `REDIS_HOST` | Redis主机 | localhost |
| `REDIS_PORT` | Redis端口 | 6379 |
| `MINIO_ENDPOINT` | MinIO地址 | http://localhost:9000 |

---

## 常用命令

### 构建与运行
```bash
# Maven构建
./mvnw clean package -DskipTests

# 本地运行
./mvnw spring-boot:run

# 指定配置运行
java -jar target/doc-ai-compare-server-0.0.1-SNAPSHOT.jar \
  --spring.ai.openai.api-key=sk-xxx
```

### Docker
```bash
# 构建镜像
docker build -t doc-ai-compare-server .

# 运行容器
docker run -d \
  -p 8082:8082 \
  -e SILICONFLOW_API_KEY=sk-xxx \
  -e SPRING_DATASOURCE_URL=jdbc:postgresql://host.docker.internal:5432/doc_ai_db \
  doc-ai-compare-server
```

### 数据库操作
```sql
-- 查看向量表
SELECT id, metadata->>'docId' as doc_id, metadata->>'chunkIndex' as chunk
FROM vector_store LIMIT 10;

-- 查看相似文档
SELECT file_name, chunk_count, create_time
FROM doc_file_record
ORDER BY create_time DESC;

-- 对比记录统计
SELECT risk_level, COUNT(*), AVG(similarity)
FROM doc_compare_log
WHERE create_time > NOW() - INTERVAL '7 days'
GROUP BY risk_level;
```

---

## 编码规范

### 响应格式
所有API统一使用 `Result<T>` 包装：
```java
Result.success(data)        // 成功响应
Result.error(message)       // 错误响应
Result.error(code, message) // 带错误码
```

### 异常处理
使用 `BizException` 抛出业务异常：
```java
throw new BizException("文件不存在");
```

### 日志规范
```java
log.debug("处理文档: {}", fileName);      // 调试信息
log.info("对比完成，相似度: {}", sim);     // 关键操作
log.warn("文件重复: {}", fileHash);       // 警告
log.error("AI调用失败", e);               // 错误
```

### 命名约定
- Controller: `XxxController`
- Service接口: `IXxxService` / 实现类: `XxxService`
- Mapper: `XxxMapper`
- Entity: `Xxx` (对应表名 xxx)
- DTO: `XxxDTO`
- VO: `XxxVO`

---

## 重要文件路径

| 功能 | 文件路径 |
|------|----------|
| 主配置 | `src/main/resources/application.properties` |
| 核心对比服务 | `service/ai/agent/DocCompareService.java` |
| 知识库服务 | `service/ai/rag/KnowledgeBaseService.java` |
| 混合检索 | `service/ai/rag/HybridSearchService.java` |
| 文本切分 | `common/utils/SemanticTextSplitter.java` |
| AI配置 | `config/AiConfig.java` |
| 统一响应 | `common/Result.java` |

---

## 开发注意事项

### 1. 向量维度
确保 Embedding 模型输出维度与 pgvector 配置一致：
- Qwen3-Embedding-0.6B → 1024维

### 2. 文件秒传
上传前检查 MD5：
```java
String fileHash = DigestUtils.md5Hex(inputStream);
DocFileRecord existing = mapper.selectByHash(fileHash);
if (existing != null) {
    return existing; // 秒传
}
```

### 3. SSE流式响应
使用 `SseEmitter`：
```java
@GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
public SseEmitter stream() {
    SseEmitter emitter = new SseEmitter(0L);
    // 发送事件
    emitter.send(SseEmitter.event().data(event));
    return emitter;
}
```

### 4. LLM输出解析
使用 `JsonLenient` 宽容解析LLM返回的JSON：
```java
AiComparisonResultDTO result = JsonLenient.parse(
    llmOutput, AiComparisonResultDTO.class
);
```

### 5. 网络重试
AI调用需配置重试机制（HttpClientConfig已配置）：
- 最大重试: 3次
- 指数退避: 1s, 2s, 4s

---

## 依赖服务

启动项目前需确保以下服务可用：

| 服务 | 端口 | 用途 |
|------|------|------|
| PostgreSQL | 5432 | 数据存储 + 向量索引 |
| Redis | 6379 | 父文档缓存 |
| MinIO | 9000 | 文件存储 |
| MinIO Console | 9001 | MinIO管理界面 |

---

## 测试要点

### 单元测试重点
1. `SemanticTextSplitter` - 边界切分测试
2. `VectorMathUtils.cosineSimilarity` - 向量计算精度
3. `BM25Retriever` - BM25评分算法
4. `HybridSearchService.rrfFusion` - RRF融合算法

### 集成测试重点
1. 文档上传 → 向量化 → 检索流程
2. 对比完整流程（含AI调用）
3. SSE流式响应

---

## 故障排查

### 问题: 向量检索无结果
检查：
1. pgvector扩展是否安装: `SELECT * FROM pg_extension WHERE extname='vector';`
2. 向量表是否有数据: `SELECT COUNT(*) FROM vector_store;`
3. 维度是否匹配: `SELECT vector_dims(embedding) FROM vector_store LIMIT 1;`

### 问题: AI调用超时
检查：
1. API密钥是否有效
2. 网络是否可达 api.siliconflow.cn
3. 模型名称是否正确: `deepseek-ai/DeepSeek-V3.2`

### 问题: 文件上传失败
检查：
1. MinIO服务是否启动
2. bucket是否存在
3. 文件大小是否超限(默认50MB)

### 问题: Redis连接失败
检查：
1. Redis服务是否启动
2. 端口是否正确
3. 密码配置是否匹配

---

## 当前开发状态

根据 Git 状态:
```
已修改:
- DocumentLoaderUtils.java
- KnowledgeBaseService.java

新增(未提交):
- SemanticTextSplitter.java
- BM25Retriever.java
- HybridSearchService.java
- ParentDocumentStore.java
```

已完成功能:
- [x] 核心文档对比
- [x] 知识库管理
- [x] 混合检索
- [x] 父子索引
- [x] 数据面板

进行中:
- [ ] 文件检索优化

---

## 扩展指南

### 添加新的文档类型支持
在 `DocumentLoaderUtils` 中添加解析逻辑：
```java
public static String extractText(MultipartFile file) {
    String extension = getExtension(file);
    switch (extension) {
        case "pdf": return extractPdf(file);
        case "docx": return extractDocx(file);
        // 添加新类型
        case "xlsx": return extractExcel(file);
    }
}
```

### 添加新的检索策略
实现 `Retriever` 接口并在 `HybridSearchService` 中集成：
```java
public interface Retriever {
    List<RetrievalResult> retrieve(String query, int topK);
}
```

### 添加新的AI分析维度
在 `CompareAgentTools` 中添加工具函数：
```java
@Tool("分析文档合规性")
public String analyzeCompliance(String content) {
    // 实现逻辑
}
```

---

*本文档随项目迭代持续更新*
