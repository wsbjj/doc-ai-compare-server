package fun.bujj.docaicompareserver.common.utils;

import org.springframework.ai.document.Document;

import java.util.ArrayList;
import java.util.List;

/**
 * 语义化文本切分器（含滑动窗口重叠）
 *
 * <p>
 * 切分策略（优先级从高到低）：
 * <ol>
 * <li>Markdown 二级标题 {@code \n## }</li>
 * <li>Markdown 一级标题 {@code \n# }</li>
 * <li>双换行（段落边界）{@code \n\n}</li>
 * <li>单换行 {@code \n}</li>
 * <li>中文句号 {@code 。}</li>
 * <li>感叹号 {@code ！} / 问号 {@code ？}</li>
 * </ol>
 *
 * <p>
 * 切出的句子/段落会被合并，直到达到目标 chunk 大小。
 * 每个 chunk 的末尾会有约 {@code overlapChars} 个字符被复制到下一个 chunk 的开头，
 * 防止关键信息被切断。
 */
public class SemanticTextSplitter {

    /** 目标 chunk 大小（字符数） */
    private final int chunkSize;

    /** 重叠字符数（约为 chunkSize 的 15%） */
    private final int overlapChars;

    /** 最小有效 chunk 长度（低于此值的 chunk 会被丢弃） */
    private final int minChunkLength;

    /** 按优先级排列的分隔符 */
    private static final String[] SEPARATORS = {
            "\n## ", "\n# ", "\n\n", "\n", "。", "！", "？", ".", "!", "?"
    };

    public SemanticTextSplitter() {
        this(400, 60, 10);
    }

    public SemanticTextSplitter(int chunkSize, int overlapChars, int minChunkLength) {
        this.chunkSize = chunkSize;
        this.overlapChars = overlapChars;
        this.minChunkLength = minChunkLength;
    }

    /**
     * 对 Spring AI Document 列表进行语义切分
     *
     * @param documents 原始文档列表（通常来自 TikaDocumentReader）
     * @return 切分后的 Document 列表，每个 Document 保留原始 metadata
     */
    public List<Document> apply(List<Document> documents) {
        List<Document> result = new ArrayList<>();
        for (Document doc : documents) {
            String text = doc.getText();
            if (text == null || text.isBlank())
                continue;

            List<String> chunks = splitText(text);
            for (String chunk : chunks) {
                // 继承原始 document 的 metadata
                Document chunkDoc = new Document(chunk, new java.util.HashMap<>(doc.getMetadata()));
                result.add(chunkDoc);
            }
        }
        return result;
    }

    /**
     * 核心切分逻辑：将文本按语义边界切分，并合并为目标大小的 chunk
     */
    private List<String> splitText(String text) {
        // 1. 按语义边界切出原子句子列表
        List<String> sentences = splitIntoSentences(text);

        // 2. 将句子合并为目标大小的 chunk（含重叠）
        return mergeWithOverlap(sentences);
    }

    /**
     * 递归地按分隔符优先级切分文本，返回原子句子列表
     */
    private List<String> splitIntoSentences(String text) {
        List<String> result = new ArrayList<>();
        splitRecursive(text, 0, result);
        return result;
    }

    private void splitRecursive(String text, int separatorIndex, List<String> result) {
        if (text.isBlank())
            return;

        // 如果已经小于 chunkSize，直接作为原子单元
        if (text.length() <= chunkSize) {
            String trimmed = text.strip();
            if (trimmed.length() >= minChunkLength) {
                result.add(trimmed);
            }
            return;
        }

        // 找到合适的分隔符
        if (separatorIndex >= SEPARATORS.length) {
            // 所有分隔符都用完了，强制按 chunkSize 切
            for (int i = 0; i < text.length(); i += chunkSize) {
                String piece = text.substring(i, Math.min(i + chunkSize, text.length())).strip();
                if (piece.length() >= minChunkLength) {
                    result.add(piece);
                }
            }
            return;
        }

        String sep = SEPARATORS[separatorIndex];
        if (!text.contains(sep)) {
            // 当前分隔符不存在，尝试下一个
            splitRecursive(text, separatorIndex + 1, result);
            return;
        }

        // 按当前分隔符切分
        String[] parts = text.split(java.util.regex.Pattern.quote(sep), -1);
        for (String part : parts) {
            String trimmed = part.strip();
            if (trimmed.isBlank())
                continue;

            if (trimmed.length() <= chunkSize) {
                if (trimmed.length() >= minChunkLength) {
                    result.add(trimmed);
                }
            } else {
                // 还是太长，用下一个分隔符继续切
                splitRecursive(trimmed, separatorIndex + 1, result);
            }
        }
    }

    /**
     * 将原子句子列表合并为目标大小的 chunk，并在相邻 chunk 之间保留重叠内容
     */
    private List<String> mergeWithOverlap(List<String> sentences) {
        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        String overlapBuffer = ""; // 上一个 chunk 末尾的重叠内容

        for (String sentence : sentences) {
            // 如果加上这个句子后超过 chunkSize，先保存当前 chunk
            if (current.length() > 0 && current.length() + sentence.length() + 1 > chunkSize) {
                String chunkText = current.toString().strip();
                if (chunkText.length() >= minChunkLength) {
                    chunks.add(chunkText);
                }

                // 计算重叠内容：取当前 chunk 末尾的 overlapChars 个字符
                overlapBuffer = chunkText.length() > overlapChars
                        ? chunkText.substring(chunkText.length() - overlapChars)
                        : chunkText;

                // 新 chunk 以重叠内容开头
                current = new StringBuilder(overlapBuffer);
                if (!overlapBuffer.isBlank()) {
                    current.append(" ");
                }
            }

            if (current.length() > 0 && !current.toString().endsWith(" ")) {
                current.append(" ");
            }
            current.append(sentence);
        }

        // 处理最后一个 chunk
        String lastChunk = current.toString().strip();
        if (lastChunk.length() >= minChunkLength) {
            chunks.add(lastChunk);
        }

        return chunks;
    }
}
