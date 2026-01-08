package fun.bujj.docaicompareserver.common.utils;

/**
 * 文本处理工具类
 */
public class TextUtils {

    private TextUtils() {}

    /**
     * 限制文本长度并去除多余空白
     */
    public static String limitText(String text, int limit) {
        if (text == null) return "";
        // 将所有空白字符（换行、制表符）替换为单个空格
        String clean = text.replaceAll("\\s+", " ");
        return clean.length() > limit ? clean.substring(0, limit) + "..." : clean;
    }
}