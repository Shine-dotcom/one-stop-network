package com.example.one_stop_network.evaluation.material;

import com.example.one_stop_network.common.exception.BizException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import static org.junit.jupiter.api.Assertions.*;

class MaterialWatermarkerTest {
    private final MaterialWatermarker service = new MaterialWatermarker();
    @Test void rejectsActiveOrUnknownFileFormats() {
        assertThrows(BizException.class, () -> service.apply("<script>alert(1)</script>".getBytes(), "TEST"));
    }
    @Test void writesWatermarkIntoEveryPdfPage() throws Exception {
        byte[] input;
        try (var document = new PDDocument(); var output = new ByteArrayOutputStream()) {
            document.addPage(new PDPage()); document.addPage(new PDPage());
            document.save(output); input = output.toByteArray();
        }
        var result = service.apply(input, "EVALUATION / Submission 42");
        try (var document = Loader.loadPDF(result.bytes())) {
            String text = new PDFTextStripper().getText(document);
            assertEquals(2, text.split("Submission 42", -1).length - 1);
            assertEquals("application/pdf", result.contentType());
        }
    }
    @Test void reencodesImageWithVisibleWatermark() throws Exception {
        var original = new BufferedImage(500, 200, BufferedImage.TYPE_INT_RGB);
        var output = new ByteArrayOutputStream(); ImageIO.write(original, "png", output);
        var result = service.apply(output.toByteArray(), "EVALUATION / 42");
        var image = ImageIO.read(new java.io.ByteArrayInputStream(result.bytes()));
        boolean changed = false;
        for (int x = 0; x < image.getWidth(); x++) for (int y = 0; y < image.getHeight(); y++)
            changed |= image.getRGB(x, y) != original.getRGB(x, y);
        assertTrue(changed); assertEquals("image/png", result.contentType());
    }
}
