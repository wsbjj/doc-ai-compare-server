# 论文查重/质检接口文档

供前端或前端 AI 对接使用。所有接口均返回统一包装 `Result<T>`。

---

## 1. 通用说明

### 1.1 Base URL

```
http://localhost:8082
```

（以实际部署为准，开发环境默认端口 8082。）

### 1.2 统一响应格式

所有接口响应体为 JSON，结构如下：

```ts
interface Result<T> {
  code: number;    // 200 成功，500 失败
  message: string; // 提示信息，如 "操作成功"
  data: T | null;  // 业务数据，失败时可能为 null
}
```

- **成功**：`code === 200`，`data` 为接口约定的类型。
- **失败**：`code === 500`，`message` 为错误说明，`data` 通常为 `null`。

### 1.3 任务状态枚举

任务状态 `status` 取值为字符串（前端可直接用字符串比较）：

| 值         | 说明           |
|------------|----------------|
| `PENDING`  | 已创建，待处理 |
| `PROCESSING` | 质检中       |
| `COMPLETED`  | 已完成       |
| `FAILED`     | 失败         |

---

## 2. 提交论文质检任务

**POST** `/api/paper/submit`

上传论文文件并创建质检任务。可选择异步（立即返回）或同步（等质检完成后返回）。

### 2.1 请求

- **Content-Type**：`multipart/form-data`
- **参数**：

| 参数名 | 类型    | 必填 | 说明 |
|--------|---------|------|------|
| file   | File    | 是   | 论文文件，支持 PDF、Word、TXT 等 |
| async  | boolean | 否   | 默认 `true`。`true`=异步执行并立即返回；`false`=同步执行，等待完成后返回 |

### 2.2 响应 data：PaperTaskVO（含多 Agent 流程进度）

```ts
interface PaperTaskVO {
  taskId: string;       // 任务 ID，后续查状态/结果用
  fileName: string;     // 原始文件名
  status: string;       // PENDING | PROCESSING | COMPLETED | FAILED（整体任务粗粒度状态）

  /**
   * 多 Agent 质检流水线当前所处阶段（细粒度状态，便于前端做进度条/步骤条）：
   * - "UPLOADED"      已上传文件，尚未开始处理
   * - "OCR"           OCR/文本抽取中
   * - "PLAGIARISM"    查重 Agent 处理中
   * - "LOGIC"         逻辑 Agent 处理中
   * - "COMPLIANCE"    规范 Agent 处理中
   * - "REVIEW"        汇总/自审 Agent 处理中
   * - "COMPLETED"     全部 Agent 流程结束
   * - "FAILED"        其中某一阶段失败
   */
  stage?: string;

  /**
   * 整体进度百分比（0–100），大致对应流水线阶段：
   * 0：刚创建；20：OCR 完成；40：查重完成；60：逻辑完成；80：规范完成；100：最终汇总完成。
   * 前端可以用它做进度条，也可以只根据 stage 做步骤高亮。
   */
  progress?: number;

  /**
   * 各维度 Agent 的细粒度状态，方便前端做多行状态展示：
   * - plagiarism: 查重 Agent
   * - logic:      逻辑 Agent
   * - compliance: 规范 Agent
   * - review:     汇总/自评审 Agent
   * 取值：PENDING / RUNNING / DONE / FAILED
   */
  agentStatus?: {
    plagiarism?: string;
    logic?: string;
    compliance?: string;
    review?: string;
  };

  downloadUrl?: string; // 预签名下载链接（仅部分接口、完成时可能有）
  resultJson?: string;  // 质检报告原始 JSON（完成时才有）
  report?: PaperQualityReport; // 解析后的报告对象（完成时才有）
  createTime: string;   // ISO 8601 时间，如 "2025-03-06T10:00:00"
}
```

- **async=true**：返回时 `status` 多为 `PENDING` 或 `PROCESSING`，`resultJson`、`report` 通常为空，需轮询「查询状态」或「获取结果」。
- **async=false**：返回时 `status` 为 `COMPLETED` 或 `FAILED`，成功时 `report`、`resultJson` 有值，并可能有 `downloadUrl`。

### 2.3 请求示例（multipart/form-data）

```
POST /api/paper/submit
Content-Type: multipart/form-data; boundary=----WebKitFormBoundary...

------WebKitFormBoundary...
Content-Disposition: form-data; name="file"; filename="thesis.pdf"
Content-Type: application/pdf

(binary)
------WebKitFormBoundary...
Content-Disposition: form-data; name="async"

true
------WebKitFormBoundary...
```

### 2.4 响应示例

**成功（异步，立即返回）：**

```json
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "taskId": "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
    "fileName": "thesis.pdf",
    "status": "PENDING",
    "downloadUrl": null,
    "resultJson": null,
    "report": null,
    "createTime": "2025-03-06T10:00:00"
  }
}
```

**成功（同步，已完成）：**

```json
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "taskId": "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
    "fileName": "thesis.pdf",
    "status": "COMPLETED",
    "downloadUrl": "http://localhost:9000/doc-files/paper/2025/03/06/xxx.pdf?X-Amz-...",
    "resultJson": "{\"plagiarismLevel\":\"轻度\",\"logicScore\":85,...}",
    "report": {
      "plagiarismLevel": "轻度",
      "plagiarismScore": 72,
      "logicScore": 85,
      "complianceScore": 78,
      "overallScore": 78.3,
      "suggestions": [
        {
          "severity": "HIGH",
          "dimension": "PLAGIARISM",
          "description": "第 3 段与已有文献相似度较高，建议改写并标注引用。"
        }
      ]
    },
    "createTime": "2025-03-06T10:00:00"
  }
}
```

**失败：**

```json
{
  "code": 500,
  "message": "请上传论文文件",
  "data": null
}
```

---

## 3. 查询任务状态

**GET** `/api/paper/status/{taskId}`

仅查询任务当前状态与基本信息，不包含报告详情和下载链接。

### 3.1 路径参数

| 参数名 | 类型   | 说明   |
|--------|--------|--------|
| taskId | string | 任务 ID（提交接口返回的 `taskId`） |

### 3.2 响应 data

与「提交任务」返回的 `PaperTaskVO` 一致，但 **不包含** `downloadUrl`、**不包含** `report`，`resultJson` 也可能为空（仅状态与 `fileName`、`createTime` 等必返）。

```ts
// data 结构同上 PaperTaskVO，report 通常为 null，downloadUrl 为 null
```

### 3.3 响应示例

```json
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "taskId": "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
    "fileName": "thesis.pdf",
    "status": "PROCESSING",
    "downloadUrl": null,
    "resultJson": null,
    "report": null,
    "createTime": "2025-03-06T10:00:00"
  }
}
```

任务不存在时：

```json
{
  "code": 500,
  "message": "任务不存在",
  "data": null
}
```

---

## 4. 获取质检结果

**GET** `/api/paper/result/{taskId}`

获取任务详情：状态、报告对象、原始 JSON、以及论文文件下载链接（若有）。

### 4.1 路径参数

| 参数名 | 类型   | 说明   |
|--------|--------|--------|
| taskId | string | 任务 ID |

### 4.2 响应 data：PaperTaskVO（含 report）

与「提交任务」的 `data` 结构相同；成功且任务已完成时，会带 `downloadUrl`、`resultJson`、`report`。

### 4.3 报告对象结构：PaperQualityReport

`data.report` 的结构如下（与 `resultJson` 内容一致，仅已解析为对象）。  
**注意**：整体设计为「告诉用户哪里有问题、如何修改」，而不仅仅给出一个总分。

```ts
interface PaperQualityReport {
  plagiarismLevel?: string;   // 查重结论，如 "无"、"轻度"、"中度"、"重度"
  plagiarismScore?: number;   // 查重维度得分 0–100
  logicScore?: number;        // 逻辑维度得分 0–100
  complianceScore?: number;   // 规范维度得分 0–100
  overallScore?: number;      // 综合得分（可选）

  /**
   * 全局级别的改进建议：给出「当前论文整体在哪些维度有问题、怎么改」的清单，
   * 而不是只有一个数字分数。可直接用于前端「问题列表」展示。
   */
  suggestions?: ImprovementItem[];

  /**
   * 分章节/分段问题列表：告诉用户「具体哪里不行」，
   * 例如“第 3 章 方法论部分引用不规范”。
   * 如不需要细粒度定位，可忽略该字段。
   */
  sectionIssues?: SectionIssue[];
}

interface ImprovementItem {
  severity: string;   // "HIGH" | "MEDIUM" | "LOW"
  dimension: string;  // "PLAGIARISM" | "LOGIC" | "COMPLIANCE"
  description: string; // 具体建议描述
}

interface SectionIssue {
  section?: string;      // 章节名或段落标题，如 "3.2 研究方法"
  paragraphIndex?: number; // 段落索引（从 1 开始），可选
  dimension: string;     // "PLAGIARISM" | "LOGIC" | "COMPLIANCE"
  severity: string;      // "HIGH" | "MEDIUM" | "LOW"
  problem: string;       // 问题描述（哪里不行）
  suggestion: string;    // 修改建议（怎么改）
}
```

### 4.4 响应示例

**任务已完成：**

```json
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "taskId": "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
    "fileName": "thesis.pdf",
    "status": "COMPLETED",
    "downloadUrl": "http://localhost:9000/doc-files/paper/2025/03/06/xxx.pdf?X-Amz-...",
    "resultJson": "{\"plagiarismLevel\":\"轻度\",\"plagiarismScore\":72,\"logicScore\":85,\"complianceScore\":78,\"overallScore\":78.3,\"suggestions\":[...]}",
    "report": {
      "plagiarismLevel": "轻度",
      "plagiarismScore": 72,
      "logicScore": 85,
      "complianceScore": 78,
      "overallScore": 78.3,
      "suggestions": [
        {
          "severity": "HIGH",
          "dimension": "PLAGIARISM",
          "description": "第 3 段与已有文献相似度较高，建议改写并标注引用。"
        },
        {
          "severity": "MEDIUM",
          "dimension": "COMPLIANCE",
          "description": "参考文献格式不统一，建议使用国标 GB/T 7714。"
        }
      ]
    },
    "createTime": "2025-03-06T10:00:00"
  }
}
```

**任务未完成或失败：**  
`report`、`resultJson` 可能为 `null`；`status` 为 `PENDING`、`PROCESSING` 或 `FAILED`。失败时 `resultJson` 可能为错误信息 JSON（如 `{"error":"..."}`）。

---

## 5. 前端推荐流程

1. **提交**：`POST /api/paper/submit`，`file` + `async=true`，拿到 `data.taskId`。
2. **轮询任务状态**：每 2–5 秒请求 `GET /api/paper/status/{taskId}`：
   - 使用 `data.status` 判断整体是否完成/失败；
   - 使用 `data.stage` / `data.progress` 渲染步骤条或进度条（如「OCR 中」「查重中」「汇总中」）；
   - 使用 `data.agentStatus` 做多行细粒度状态展示（如「查重：已完成」「逻辑：进行中」）。
3. **取最终结果**：当 `status === "COMPLETED"` 时，请求 `GET /api/paper/result/{taskId}`：
   - 使用 `data.report.overallScore`、`plagiarismScore` 等做概览；
   - 使用 `data.report.suggestions` 和 `data.report.sectionIssues` 做问题列表 + 修改建议；
   - 使用 `data.downloadUrl` 做「下载原文」链接。

前端可以实现一个「多 Agent 流程可视化」：

- 顶部步骤条：根据 `stage` 高亮当前阶段（UPLOADED → OCR → 查重 → 逻辑 → 规范 → 汇总 → 完成）。
- 右侧实时状态：展示 `agentStatus.plagiarism / logic / compliance / review` 四行状态。
- 下方问题列表：待任务完成后，用 `report.suggestions` 和 `report.sectionIssues` 告诉用户「哪里不行」以及「如何修改」。

若希望「提交后阻塞直到出结果」，可使用 `POST /api/paper/submit` 且 `async=false`，一次请求即可拿到带 `report` 的完整结果（注意请求超时时间需设长一些，如 60–120 秒）。

---

## 6. 多 Agent 质检流水线说明（给前端/前端 AI 参考）

当前服务端采用「多 Agent + 自评审」的流水线设计，整体分为若干阶段，每个阶段由不同 Agent 完成，最终由一个汇总 Agent 产出结构化报告：

1. **文本抽取 Agent（OCR/TEXT）**  
   - 从上传的 PDF/Word/PPT 等文件中抽取纯文本，失败会直接使任务 `status=FAILED`。
2. **查重 Agent（PLAGIARISM）**  
   - 使用向量检索从知识库中找相似段落，与论文片段一起交给大模型，判断抄袭程度和相似位置，并给出改写建议。
3. **逻辑 Agent（LOGIC）**  
   - 针对全文，从论点清晰度、论证充分性、段落衔接等维度给出逻辑问题和建议。
4. **规范 Agent（COMPLIANCE）**  
   - 检查引用格式、参考文献、标题层级、图表标注、学术用语等是否符合规范。
5. **汇总 / 自评审 Agent（REVIEW）**  
   - 接收上述三个 Agent 的原始文本输出，做二次审阅与对齐：
     - 统一不同 Agent 之间的结论（避免互相矛盾）；
     - 抽取出结构化的 `suggestions` 和 `sectionIssues`；
     - 计算/校正各维度分数与 `overallScore`，保证分数与问题列表一致。

前端不需要感知具体实现细节，只需根据 `stage`、`progress`、`agentStatus` 做 UI 展示即可；  
当 `status === "COMPLETED"` 时，可直接使用 `report` 渲染结果页面。

---

## 7. 错误码与说明

| code | 含义     | 常见 message           |
|------|----------|-------------------------|
| 200  | 成功     | 操作成功                |
| 500  | 业务失败 | 请上传论文文件、任务不存在、提交失败: xxx 等 |

除网络/服务异常外，均以 `code` 与 `message` 为准；`data` 为 `null` 时表示无业务数据。
