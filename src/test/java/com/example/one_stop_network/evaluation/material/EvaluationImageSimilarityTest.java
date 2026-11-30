package com.example.one_stop_network.evaluation.material;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** 感知指纹配合水印异步任务使用：上传时按原图计算，覆盖与跨申报比对都依赖它。 */
class EvaluationImageSimilarityTest {
    @Test
    void identicalAndReencodedImagesMatch() throws Exception {
        BufferedImage image = new BufferedImage(320, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, 320, 200);
        graphics.setColor(Color.BLACK);
        graphics.fillRect(20, 20, 120, 60);
        graphics.dispose();
        byte[] original = png(image);
        String left = EvaluationImageSimilarity.fingerprint(original);
        String right = EvaluationImageSimilarity.fingerprint(png(image));
        assertEquals(32, left.length());
        assertEquals(1.0, EvaluationImageSimilarity.similarity(left, right), 0.0001);
    }

    @Test
    void differentImagesScoreLowerAndNonImageReturnsNull() throws Exception {
        BufferedImage white = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D whiteGraphics = white.createGraphics();
        whiteGraphics.setColor(Color.WHITE);
        whiteGraphics.fillRect(0, 0, 200, 200);
        whiteGraphics.dispose();
        BufferedImage split = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = split.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, 200, 200);
        graphics.setColor(Color.BLACK);
        graphics.fillRect(0, 0, 200, 100);
        graphics.dispose();
        double similarity = EvaluationImageSimilarity.similarity(
                EvaluationImageSimilarity.fingerprint(png(white)),
                EvaluationImageSimilarity.fingerprint(png(split)));
        assertTrue(similarity < 0.95);
        assertNull(EvaluationImageSimilarity.fingerprint("not an image".getBytes()));
        assertEquals(0, EvaluationImageSimilarity.similarity(null, null), 0.0001);
    }

    private static byte[] png(BufferedImage image) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }
}
