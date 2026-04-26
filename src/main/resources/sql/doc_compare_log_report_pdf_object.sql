-- MinIO 对象键（如 compare-report/123.pdf）；为空表示未生成或生成失败
ALTER TABLE doc_compare_log
    ADD COLUMN IF NOT EXISTS report_pdf_object VARCHAR(512);

COMMENT ON COLUMN doc_compare_log.report_pdf_object IS '对比报告 PDF 在 MinIO 中的 object key';
