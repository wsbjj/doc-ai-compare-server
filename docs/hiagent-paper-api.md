# HiAgent 论文质检接口文档

本文档用于对接 `HiAgent` 调用后端论文质检能力（URL 提交版）。

## 1. 接口概览

基路径：

`/api/hiagent/paper`

接口列表：

1. 提交任务（URL）：`POST /submit-by-url`
2. 查询状态：`GET /status/{taskId}`
3. 获取结果：`GET /result/{taskId}`

---

## 2. 提交任务（URL）

- 方法：`POST`
- 路径：`/api/hiagent/paper/submit-by-url`
- Content-Type：`application/json`

### 2.1 请求参数

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| file | string | 否 | 文件下载地址（与 `fileUrl` 二选一） |
| fileUrl | string | 否 | 文件下载地址（与 `file` 二选一） |
| async | boolean | 否 | 是否异步，默认 `true` |

说明：

- `file` 与 `fileUrl` 至少传一个。
- 推荐传 `async=true`，可快速拿到 `taskId` 并轮询状态。

### 2.2 请求示例

```json
{
  "file": "https://example.com/files/paper.docx",
  "async": true
}
```

或

```json
{
  "fileUrl": "https://example.com/files/paper.pdf",
  "async": false
}
```

### 2.3 响应示例（成功）

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "taskId": "0d60fe36-7491-4e80-8d4a-6f6f2be9f72b",
    "fileName": "paper.docx",
    "status": "PENDING",
    "stage": "UPLOADED",
    "progress": 0,
    "agentStatus": {
      "plagiarism": "PENDING",
      "logic": "PENDING",
      "compliance": "PENDING",
      "review": "PENDING"
    },
    "downloadUrl": null,
    "resultJson": null,
    "report": null,
    "createTime": "2026-03-27T19:40:00"
  }
}
```

### 2.4 响应示例（失败）

```json
{
  "code": 500,
  "message": "提交失败: 下载文件失败: HTTP 403",
  "data": null
}
```

---

## 3. 查询任务状态

- 方法：`GET`
- 路径：`/api/hiagent/paper/status/{taskId}`

### 3.1 路径参数

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| taskId | string | 是 | 提交任务返回的任务 ID |

### 3.2 请求示例

```bash
GET /api/hiagent/paper/status/0d60fe36-7491-4e80-8d4a-6f6f2be9f72b
```

### 3.3 响应示例

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "taskId": "0d60fe36-7491-4e80-8d4a-6f6f2be9f72b",
    "fileName": "paper.docx",
    "status": "PROCESSING",
    "stage": "REVIEW",
    "progress": 80,
    "agentStatus": {
      "plagiarism": "DONE",
      "logic": "DONE",
      "compliance": "DONE",
      "review": "RUNNING"
    },
    "downloadUrl": null,
    "resultJson": null,
    "report": null,
    "createTime": "2026-03-27T19:40:00"
  }
}
```

---

## 4. 获取质检结果

- 方法：`GET`
- 路径：`/api/hiagent/paper/result/{taskId}`

### 4.1 路径参数

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| taskId | string | 是 | 提交任务返回的任务 ID |

### 4.2 请求示例

```bash
GET /api/hiagent/paper/result/0d60fe36-7491-4e80-8d4a-6f6f2be9f72b
```

### 4.3 响应示例

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "taskId": "0d60fe36-7491-4e80-8d4a-6f6f2be9f72b",
    "fileName": "paper.docx",
    "status": "COMPLETED",
    "stage": "COMPLETED",
    "progress": 100,
    "agentStatus": {
      "plagiarism": "DONE",
      "logic": "DONE",
      "compliance": "DONE",
      "review": "DONE"
    },
    "downloadUrl": "https://minio.example.com/xxx",
    "resultJson": "{...}",
    "report": {
      "plagiarismLevel": "MEDIUM",
      "plagiarismScore": 75,
      "logicScore": 82,
      "complianceScore": 80,
      "overallScore": 79,
      "suggestions": [
        {
          "severity": "HIGH",
          "dimension": "PLAGIARISM",
          "description": "第3章存在高相似段落，建议重写并补充引用。"
        }
      ]
    },
    "createTime": "2026-03-27T19:40:00"
  }
}
```

---

## 5. 状态机说明

任务状态（`status`）：

- `PENDING`：已创建
- `PROCESSING`：质检中
- `COMPLETED`：完成
- `FAILED`：失败

阶段（`stage`）示例：

- `UPLOADED`
- `PLAGIARISM`
- `REVIEW`
- `COMPLETED`
- `FAILED`

进度（`progress`）范围：`0 ~ 100`

---

## 6. 推荐调用流程（HiAgent）

1. 调用 `POST /submit-by-url`，传 `file` 或 `fileUrl`，建议 `async=true`
2. 从响应中取 `data.taskId`
3. 每 `2~5` 秒调用一次 `GET /status/{taskId}`
4. 当 `status=COMPLETED` 后调用 `GET /result/{taskId}`

---

## 7. HiAgent 配置建议

### 7.1 工具一：提交任务

- 方法：`POST`
- 路径：`/api/hiagent/paper/submit-by-url`
- 参数类型：`Body`
- 请求体示例：

```json
{
  "file": "{{paper_url}}",
  "async": true
}
```

### 7.2 工具二：查询状态

- 方法：`GET`
- 路径：`/api/hiagent/paper/status/{taskId}`
- 参数类型：`Path`
- 参数：`taskId`

### 7.3 工具三：查询结果

- 方法：`GET`
- 路径：`/api/hiagent/paper/result/{taskId}`
- 参数类型：`Path`
- 参数：`taskId`

---

## 8. 常见问题

### Q1: 提交报“请提供 file 或 fileUrl”

原因：请求体没有传 `file` / `fileUrl`，或传了空字符串。  
处理：确保 Body 为 JSON 且字段名正确。

### Q2: 提交报“下载文件失败: HTTP xxx”

原因：后端访问传入 URL 失败（地址不可访问、鉴权不足、链接过期等）。  
处理：使用可直接下载的文件链接，并确保后端网络可访问该链接。

### Q3: HiAgent 调用报私网被拒绝（Deny: Private Range）

原因：HiAgent 平台通常不允许访问 `192.168.x.x` 私网地址。  
处理：将服务暴露为公网可访问域名/IP，再配置到 HiAgent。

