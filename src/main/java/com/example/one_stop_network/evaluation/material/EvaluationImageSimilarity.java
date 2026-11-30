package com.example.one_stop_network.evaluation.material;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;

/**
 * 图片感知指纹（dHash + 固定阈值亮度哈希），用于识别同一申报内重复上传的近似图片。
 *
 * <p>指纹由两个 64 位哈希拼成 32 位十六进制字符串；相似度按 128 个比特位中
 * 相同位的比例计算。该算法对重新编码、轻微压缩、缩放和加小水印保持稳定，
 * 但不适合用来判断"是否同一份证明材料"的最终结论，最终仍由人工审核确认。</p>
 */
public final class EvaluationImageSimilarity {
    public static final double DEFAULT_THRESHOLD = 0.95;
    private static final int HASH_BITS = 128;
    private static final int HASH_HEX_LENGTH = 32;

    private EvaluationImageSimilarity() {}

    /** 计算图片指纹；不是可解码的图片时返回 {@code null}。 */
    public static String fingerprint(byte[] image) {
        if (image == null || image.length == 0) return null;
        try {
            BufferedImage source = ImageIO.read(new ByteArrayInputStream(image));
            if (source == null) return null;
            long difference = differenceHash(source);
            long brightness = brightnessHash(source);
            return "%016x%016x".formatted(difference, brightness);
        } catch (IOException | RuntimeException ex) {
            return null;
        }
    }

    /** 两个指纹的相似度，范围 0~1；任一为空时返回 0。 */
    public static double similarity(String left, String right) {
        if (left == null || right == null || left.length() != HASH_HEX_LENGTH || right.length() != HASH_HEX_LENGTH) return 0;
        try {
            long leftDifference = Long.parseUnsignedLong(left.substring(0, 16), 16);
            long leftAverage = Long.parseUnsignedLong(left.substring(16), 16);
            long rightDifference = Long.parseUnsignedLong(right.substring(0, 16), 16);
            long rightAverage = Long.parseUnsignedLong(right.substring(16), 16);
            int different = Long.bitCount(leftDifference ^ rightDifference) + Long.bitCount(leftAverage ^ rightAverage);
            return 1.0 - (double) different / HASH_BITS;
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    static long differenceHash(BufferedImage source) {
        BufferedImage gray = grayscale(source, 9, 8);
        long hash = 0;
        int bit = 0;
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                if (luminance(gray, x, y) > luminance(gray, x + 1, y)) hash |= 1L << bit;
                bit++;
            }
        }
        return hash;
    }

    static long brightnessHash(BufferedImage source) {
        // 固定亮度阈值而非图片均值：纯黑、纯白等低纹理图片也能靠明暗区分，
        // 避免不同亮度的空白扫描件被判为同一张图。
        BufferedImage gray = grayscale(source, 8, 8);
        long hash = 0;
        int bit = 0;
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                if (luminance(gray, x, y) > 127) hash |= 1L << bit;
                bit++;
            }
        }
        return hash;
    }

    private static BufferedImage grayscale(BufferedImage source, int width, int height) {
        BufferedImage target = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return target;
    }

    private static int luminance(BufferedImage image, int x, int y) {
        return image.getRGB(x, y) & 0xff;
    }
}
