package fun.bujj.docaicompareserver.common.utils;

import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

import java.util.ArrayList;
import java.util.List;

/**
 * 文本匹配与高亮工具类
 * 负责：文本切分、DOM 遍历、节点替换
 */
public class TextMatcherUtils {

    private TextMatcherUtils() {}

    /**
     * 高亮任务定义 (简单的 DTO)
     */
    public record HighlightTask(String keyword, String className, String id) {}

    /**
     * 优化版切分策略：
     * 1. 以“标点”为第一级切分。
     * 2. 如果片段包含数字/英文，尽量保留完整。
     * 3. 仅对纯中文长句进行强制切分。
     */
    public static List<String> splitToChunks(String text) {
        List<String> result = new ArrayList<>();
        if (text == null) return result;

        // 1. 第一轮：按“句子结束符”粗切 (句号、分号、换行)
        // 保留逗号，因为逗号前后的语意通常是连贯的，切断容易匹配失败
        String[] sentences = text.split("[。;；\n]+");

        for (String sentence : sentences) {
            sentence = sentence.trim();
            if (sentence.length() < 2) continue;

            // 2. 第二轮：处理单句
            if (sentence.length() <= 10) {
                // 短句直接作为一个 Token
                if (sentence.length() >= 4) result.add(sentence);
            } else {
                // 长句处理：滑动窗口 (Window=8, Step=4)
                // 这种 50% 的重叠率能极大提高匹配命中率
                // 例如 "合同金额为一百万元" -> ["合同金额为一", "金额为一百万", "为一百万元"]
                // 只要 HTML 里包含其中任意一段，就能被高亮，视觉上就是连续的
                int windowSize = 8;
                int step = 4;

                for (int i = 0; i < sentence.length(); i += step) {
                    int end = Math.min(i + windowSize, sentence.length());
                    String sub = sentence.substring(i, end);
                    // 只有纯中文或混合内容的才添加，太短的纯符号去掉
                    if (sub.trim().length() >= 4) {
                        result.add(sub);
                    }
                    if (end == sentence.length()) break;
                }
            }
        }
        return result;
    }

    /**
     * 策略 2：在 Jsoup Element 中批量执行高亮替换
     */
    public static void performBatchHighlight(Element element, List<HighlightTask> tasks) {
        if (element == null || tasks == null || tasks.isEmpty()) return;

        // 创建副本以防并发修改异常 (因为我们要修改 DOM 结构)
        List<Node> childNodes = new ArrayList<>(element.childNodes());

        for (Node node : childNodes) {
            if (node instanceof TextNode) {
                TextNode textNode = (TextNode) node;

                // 跳过已经是高亮的节点 (防止嵌套死循环)
                if (element.tagName().equals("span") && element.id().startsWith("highlight-")) {
                    continue;
                }

                String originalText = textNode.getWholeText();

                // 遍历所有任务，看当前文本节点是否包含关键词
                for (HighlightTask task : tasks) {
                    if (originalText.contains(task.keyword())) {
                        // 1. 构建替换后的 HTML
                        // 注意：这里简单的 replace 会替换节点内所有出现的词
                        String replacement = String.format(
                                "<span id='%s' class='%s rounded cursor-pointer transition-colors'>%s</span>",
                                task.id(), task.className(), task.keyword()
                        );

                        String newHtml = originalText.replace(task.keyword(), replacement);

                        // 2. 利用 Jsoup 解析这个新 HTML 片段
                        Element container = new Element("span");
                        container.html(newHtml);

                        // 3. 将解析出的新节点插入到原 TextNode 之前
                        List<Node> newNodes = container.childNodes();
                        for (Node newNode : newNodes) {
                            node.before(newNode.clone());
                        }

                        // 4. 移除旧的纯文本节点
                        node.remove();

                        // 当前 TextNode 已被处理并移除，跳出 Task 循环，继续下一个 Node
                        break;
                    }
                }

            } else if (node instanceof Element) {
                // 递归处理子元素
                performBatchHighlight((Element) node, tasks);
            }
        }
    }
}