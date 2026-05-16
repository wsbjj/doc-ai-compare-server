-- 为已有 paper_task 表增加质检报告 PDF 对象字段（已有库执行一次即可）
-- 若已执行 schema-paper-migration-add-stage-progress.sql 的最新版，则无需重复执行本文件。

ALTER TABLE paper_task
    ADD COLUMN IF NOT EXISTS report_pdf_object VARCHAR(512);

COMMENT ON COLUMN paper_task.report_pdf_object IS '质检报告 PDF 在 MinIO 中的 object key';
