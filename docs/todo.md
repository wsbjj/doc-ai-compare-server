# 待办

## 文件代理访问安全

- [ ] 修复 HiAgent 原文下载代理长期有效问题。
  - 位置：`src/main/java/fun/bujj/docaicompareserver/controller/HiAgentPaperController.java`
  - 问题：`/api/hiagent/paper/file/{taskId}/download` 只按 `taskId` 取任务并流出 MinIO 文件，没有登录、所有权或短期签名校验；`taskId` 泄露后可持续下载原文。
  - 建议：保留短期签名 token，或为该端点补上调用方鉴权/任务归属校验。

- [ ] 修复知识库文件预览代理长期有效问题。
  - 位置：`src/main/java/fun/bujj/docaicompareserver/controller/KnowledgeController.java`
  - 问题：`/api/knowledge/file/{docId}/preview` 直接按 `docId` 代理预览文件；任何拿到 `docId` 的人都能无限期预览文件。
  - 建议：增加登录/授权校验，或在预览 URL 中加入短期签名并在端点校验。
