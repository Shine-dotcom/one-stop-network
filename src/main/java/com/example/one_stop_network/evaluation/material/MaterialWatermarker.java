package com.example.one_stop_network.evaluation.material;

import com.example.one_stop_network.common.exception.BizException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.Iterator;

/** Only preview-safe raster images and PDF are accepted by the initial material adapter. */
@Component
public class MaterialWatermarker {
    public record Result(byte[] bytes, String contentType, String extension) {}

    public Result apply(byte[] input, String mark) {
        try {
            if (input.length >= 5 && new String(input, 0, 5, java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-")) {
                return pdf(input, mark);
            }
            try (ImageInputStream stream = ImageIO.createImageInputStream(new ByteArrayInputStream(input))) {
                Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
                if (!readers.hasNext()) throw BizException.badRequest("材料仅支持 PNG、JPEG 和 PDF");
                ImageReader reader = readers.next();
                try {
                    String format = reader.getFormatName();
                    if (!format.equalsIgnoreCase("png") && !format.equalsIgnoreCase("jpeg"))
                        throw BizException.badRequest("材料仅支持 PNG、JPEG 和 PDF");
                    reader.setInput(stream);
                    int width = reader.getWidth(0), height = reader.getHeight(0);
                    if ((long) width * height > 20_000_000L) throw BizException.badRequest("图片不得超过 2000 万像素");
                    BufferedImage image = reader.read(0);
                    Graphics2D graphics = image.createGraphics();
                    try {
                        graphics.setFont(new Font(Font.SANS_SERIF, Font.BOLD, Math.max(12, Math.min(width, height) / 28)));
                        graphics.setColor(new Color(200, 30, 30, 150));
                        graphics.drawString(mark, 6, Math.max(14, height - 12));
                    } finally { graphics.dispose(); }
                    ByteArrayOutputStream output = new ByteArrayOutputStream();
                    ImageIO.write(image, "png", output);
                    return new Result(output.toByteArray(), "image/png", ".png");
                } finally { reader.dispose(); }
            }
        } catch (IOException | IllegalArgumentException ex) {
            throw BizException.badRequest("材料损坏或无法处理，请上传有效图片或 PDF");
        }
    }

    private Result pdf(byte[] input, String mark) throws IOException {
        try (PDDocument document = Loader.loadPDF(input)) {
            if (document.isEncrypted() || document.getNumberOfPages() > 100)
                throw BizException.badRequest("PDF 不可加密且不得超过 100 页");
            // Remove active document actions; previews are additionally served with a sandbox CSP.
            document.getDocumentCatalog().setOpenAction(null);
            document.getDocumentCatalog().setActions(null);
            document.getDocumentCatalog().setNames(null);
            for (var page : document.getPages()) {
                page.setActions(null);
                page.setAnnotations(java.util.List.of());
                try (var canvas = new PDPageContentStream(document, page,
                        PDPageContentStream.AppendMode.APPEND, true, true)) {
                    canvas.beginText();
                    canvas.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
                    canvas.setNonStrokingColor(Color.RED);
                    canvas.newLineAtOffset(page.getCropBox().getLowerLeftX() + 12, page.getCropBox().getLowerLeftY() + 12);
                    canvas.showText(mark);
                    canvas.endText();
                }
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            document.save(output);
            return new Result(output.toByteArray(), "application/pdf", ".pdf");
        }
    }
}
