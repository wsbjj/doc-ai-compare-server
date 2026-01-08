package fun.bujj.docaicompareserver.common.utils;

import java.util.List;

/**
 * 向量运算工具类
 */
public class VectorMathUtils {

    private VectorMathUtils() {} // 私有构造防止实例化

    /**
     * 计算向量列表的平均向量 (Mean Vector)
     */
    public static float[] calculateMeanVector(List<float[]> vectors) {
        if (vectors == null || vectors.isEmpty()) return new float[0];
        int dimension = vectors.get(0).length;
        float[] mean = new float[dimension];

        for (float[] vector : vectors) {
            for (int i = 0; i < dimension; i++) {
                mean[i] += vector[i];
            }
        }

        for (int i = 0; i < dimension; i++) {
            mean[i] /= vectors.size();
        }
        return mean;
    }

    /**
     * 计算两个向量的余弦相似度 (Cosine Similarity)
     */
    public static double cosineSimilarity(float[] v1, float[] v2) {
        if (v1 == null || v2 == null || v1.length != v2.length) return 0.0;

        double dot = 0.0, n1 = 0.0, n2 = 0.0;
        for (int i = 0; i < v1.length; i++) {
            dot += v1[i] * v2[i];
            n1 += Math.pow(v1[i], 2);
            n2 += Math.pow(v2[i], 2);
        }

        return (n1 == 0 || n2 == 0) ? 0.0 : dot / (Math.sqrt(n1) * Math.sqrt(n2));
    }
}