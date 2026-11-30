package com.example.one_stop_network.survey.report;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.imageio.ImageIO;

/**
 * 问卷统计图表的服务端渲染（5.x 结果可视化）。
 *
 * <p>不引入前端图表库：服务端用 Java2D 直接产出 PNG，保证「页面预览」与「下载图片」是同一份
 * 渲染结果，也避免浏览器截图带来的跨域、字体、水印不一致问题。渲染是纯函数式输入（统计数据 +
 * 图表参数），没有画布/显示设备依赖，Spring Boot 默认 headless 模式下可直接运行。</p>
 *
 * <p>图片规格：960×620 白底；顶部为题号/题目/题型与有效作答数；底部为生成时间；水印为
 * 斜向平铺的「问卷名称 + 生成时间」，下载图默认带水印，页面预览可关闭。</p>
 */
public final class SurveyChartRenderer {

    /** 图表类型：与前端切换按钮、导出接口 type 参数一一对应。 */
    public enum ChartType {
        PIE, BAR, HISTOGRAM
    }

    public static final int WIDTH = 960;
    public static final int HEIGHT = 620;

    private static final Color INK = new Color(0x1F, 0x29, 0x37);
    private static final Color INK_2 = new Color(0x4B, 0x55, 0x63);
    private static final Color INK_3 = new Color(0x94, 0x9C, 0xA8);
    private static final Color LINE = new Color(0xE3, 0xE7, 0xED);
    private static final Color BG = Color.WHITE;

    private static final Color[] PALETTE = {
            new Color(0x3B, 0x82, 0xF6), new Color(0xF5, 0x9E, 0x2B), new Color(0x22, 0xC5, 0x5E),
            new Color(0xEF, 0x44, 0x44), new Color(0x8B, 0x5C, 0xF6), new Color(0x06, 0xB6, 0xD4),
            new Color(0xEC, 0x48, 0x99), new Color(0x64, 0x74, 0x8B)
    };

    private static final String FONT_FAMILY = resolveFontFamily();

    private SurveyChartRenderer() {
    }

    private static String resolveFontFamily() {
        try {
            List<String> available = Arrays.asList(
                    GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames(Locale.CHINA));
            for (String candidate : new String[]{
                    "Microsoft YaHei", "微软雅黑", "SimHei", "Noto Sans CJK SC",
                    "Source Han Sans SC", "PingFang SC", "WenQuanYi Zen Hei"}) {
                for (String name : available) {
                    if (name.equalsIgnoreCase(candidate)) return candidate;
                }
            }
        } catch (RuntimeException ignored) {
            // 字体枚举失败时退回逻辑字体，至少保证图片能生成。
        }
        return Font.SANS_SERIF;
    }

    private static Font font(int style, float size) {
        return new Font(FONT_FAMILY, style, Math.round(size)).deriveFont(style, size);
    }

    /* ==================== 对外渲染入口 ==================== */

    /** 饼图：适用于单选 / 多选题选项占比。startAngle 为起始角度（度），可拖拽参数条调整。 */
    public static byte[] pie(String surveyTitle, String questionTitle, String typeLabel,
                             LinkedHashMap<String, Long> counts, long answeredCount,
                             String generatedAt, boolean watermark, int startAngle) {
        BufferedImage image = blank();
        Graphics2D g = graphics(image);
        drawHeader(g, surveyTitle, questionTitle, typeLabel + " · 有效作答 " + answeredCount + " 份");

        int cx = 330;
        int cy = 372;
        int radius = 176;
        long total = counts.values().stream().mapToLong(Long::longValue).sum();
        if (total <= 0) {
            g.setColor(new Color(0xF4, 0xF6, 0xF9));
            g.fill(new Arc2D.Double(cx - radius, cy - radius, radius * 2, radius * 2, 0, 360, Arc2D.PIE));
            drawCentered(g, "暂无作答数据", cx, cy, font(Font.BOLD, 18), INK_3);
        } else {
            double angle = startAngle;
            int i = 0;
            for (Map.Entry<String, Long> entry : counts.entrySet()) {
                long value = entry.getValue() == null ? 0 : entry.getValue();
                if (value <= 0) {
                    i++;
                    continue;
                }
                double extent = 360.0 * value / total;
                g.setColor(PALETTE[i % PALETTE.length]);
                // Java2D 角度以 3 点钟方向为 0°、逆时针为正；这里沿用同一坐标，拖拽时视觉一致。
                g.fill(new Arc2D.Double(cx - radius, cy - radius, radius * 2, radius * 2,
                        angle, extent, Arc2D.PIE));
                g.setColor(BG);
                g.setStroke(new BasicStroke(1.5f));
                g.draw(new Arc2D.Double(cx - radius, cy - radius, radius * 2, radius * 2,
                        angle, extent, Arc2D.PIE));

                double pct = 100.0 * value / total;
                if (pct >= 5) {
                    double mid = Math.toRadians(angle + extent / 2);
                    int tx = (int) Math.round(cx + Math.cos(mid) * radius * 0.62);
                    int ty = (int) Math.round(cy - Math.sin(mid) * radius * 0.62);
                    g.setColor(Color.WHITE);
                    g.setFont(font(Font.BOLD, 14));
                    String label = String.format(Locale.ROOT, "%.1f%%", pct);
                    FontMetrics fm = g.getFontMetrics();
                    g.drawString(label, tx - fm.stringWidth(label) / 2, ty + fm.getAscent() / 3);
                }
                angle += extent;
                i++;
            }
            g.setColor(BG);
            g.setStroke(new BasicStroke(2f));
            g.draw(new Arc2D.Double(cx - radius, cy - radius, radius * 2, radius * 2, 0, 360, Arc2D.OPEN));
        }

        // 图例
        int lx = 560;
        int ly = 252;
        int rowH = 30;
        int i = 0;
        for (Map.Entry<String, Long> entry : counts.entrySet()) {
            long value = entry.getValue() == null ? 0 : entry.getValue();
            double pct = total <= 0 ? 0 : 100.0 * value / total;
            g.setColor(PALETTE[i % PALETTE.length]);
            g.fill(new Rectangle2D.Double(lx, ly + i * rowH - 10, 12, 12));
            g.setColor(INK);
            g.setFont(font(Font.PLAIN, 13));
            String name = truncate(g, entry.getKey(), 250);
            g.drawString(name, lx + 20, ly + i * rowH);
            g.setColor(INK_2);
            g.setFont(font(Font.PLAIN, 12));
            String valueText = value + " 人 · " + String.format(Locale.ROOT, "%.1f%%", pct);
            g.drawString(valueText, lx + 20, ly + i * rowH + 15);
            i++;
        }

        drawFrame(g, surveyTitle, generatedAt, watermark);
        return encode(image, g);
    }

    /** 柱状图：选项选择数量对比；barWidthRatio（0.2~0.9）为柱宽占每个刻度带宽度的比例。 */
    public static byte[] bar(String surveyTitle, String questionTitle, String typeLabel,
                             LinkedHashMap<String, Long> counts, long answeredCount,
                             String generatedAt, boolean watermark, double barWidthRatio) {
        BufferedImage image = blank();
        Graphics2D g = graphics(image);
        drawHeader(g, surveyTitle, questionTitle, typeLabel + " · 有效作答 " + answeredCount + " 份");

        int left = 78;
        int right = WIDTH - 36;
        int top = 180;
        int bottom = HEIGHT - 118;
        int plotW = right - left;
        int plotH = bottom - top;

        long max = counts.values().stream().mapToLong(v -> v == null ? 0 : v).max().orElse(0);
        long axisMax = niceMax(Math.max(max, 1));
        int ticks = 5;

        g.setFont(font(Font.PLAIN, 11));
        for (int t = 0; t <= ticks; t++) {
            long value = axisMax * t / ticks;
            int y = bottom - (int) Math.round((double) plotH * t / ticks);
            g.setColor(t == 0 ? INK_3 : LINE);
            g.setStroke(new BasicStroke(t == 0 ? 1.2f : 1f));
            g.drawLine(left, y, right, y);
            g.setColor(INK_3);
            String label = String.valueOf(value);
            g.drawString(label, left - 10 - g.getFontMetrics().stringWidth(label), y + 4);
        }

        int n = Math.max(counts.size(), 1);
        double band = (double) plotW / n;
        double barW = Math.max(6, Math.min(band * 0.92, band * barWidthRatio));
        boolean rotate = n > 10;
        int i = 0;
        for (Map.Entry<String, Long> entry : counts.entrySet()) {
            long value = entry.getValue() == null ? 0 : entry.getValue();
            int cx = (int) Math.round(left + band * (i + 0.5));
            int barH = (int) Math.round((double) plotH * value / axisMax);
            int x = (int) Math.round(cx - barW / 2);
            int y = bottom - barH;
            g.setColor(PALETTE[i % PALETTE.length]);
            g.fill(new Rectangle2D.Double(x, y, barW, barH));
            g.setColor(INK);
            g.setFont(font(Font.BOLD, 12));
            String valueText = String.valueOf(value);
            g.drawString(valueText, cx - g.getFontMetrics().stringWidth(valueText) / 2, y - 6);

            g.setColor(INK_2);
            g.setFont(font(Font.PLAIN, 11));
            String name = entry.getKey() == null ? "" : entry.getKey();
            if (rotate) {
                Graphics2D rg = (Graphics2D) g.create();
                rg.rotate(Math.toRadians(-32), cx, bottom + 16);
                String shown = truncate(rg, name, 120);
                rg.drawString(shown, cx, bottom + 16);
                rg.dispose();
            } else {
                List<String> lines = wrap(g, name, (int) Math.max(band - 6, 46));
                int ly = bottom + 18;
                for (int line = 0; line < Math.min(lines.size(), 2); line++) {
                    String shown = lines.get(line);
                    if (line == 1 && lines.size() > 2) shown = truncate(g, shown, (int) Math.max(band - 6, 46)) + "…";
                    g.drawString(shown, cx - g.getFontMetrics().stringWidth(shown) / 2, ly + line * 14);
                }
            }
            i++;
        }

        g.setColor(INK_3);
        g.setFont(font(Font.PLAIN, 11));
        g.drawString("人数", left - 40, top - 24);

        drawFrame(g, surveyTitle, generatedAt, watermark);
        return encode(image, g);
    }

    /**
     * 直方图：打分题的分值分布。binSize 为组距（1 表示逐分统计，2 表示 1-2、3-4 …），
     * 服务端分箱保证下载图与页面预览一致。
     */
    public static byte[] histogram(String surveyTitle, String questionTitle, String typeLabel,
                                   int scoreMin, int scoreMax, Map<Integer, Long> distribution,
                                   long answeredCount, double averageScore,
                                   String generatedAt, boolean watermark, int binSize) {
        BufferedImage image = blank();
        Graphics2D g = graphics(image);
        int min = Math.max(1, scoreMin);
        int max = Math.max(min + 1, scoreMax);
        int step = Math.max(1, Math.min(binSize, max - min));
        drawHeader(g, surveyTitle, questionTitle, typeLabel + " · 有效作答 " + answeredCount + " 份");

        int left = 78;
        int right = WIDTH - 36;
        int top = 180;
        int bottom = HEIGHT - 118;
        int plotW = right - left;
        int plotH = bottom - top;

        List<int[]> ranges = new ArrayList<>();
        for (int start = min; start <= max; start += step) {
            ranges.add(new int[]{start, Math.min(start + step - 1, max)});
        }
        long[] counts = new long[ranges.size()];
        for (int i = 0; i < ranges.size(); i++) {
            int[] range = ranges.get(i);
            for (int score = range[0]; score <= range[1]; score++) {
                counts[i] += distribution.getOrDefault(score, 0L);
            }
        }
        long maxCount = Arrays.stream(counts).max().orElse(0);
        long axisMax = niceMax(Math.max(maxCount, 1));
        int ticks = 5;

        g.setFont(font(Font.PLAIN, 11));
        for (int t = 0; t <= ticks; t++) {
            long value = axisMax * t / ticks;
            int y = bottom - (int) Math.round((double) plotH * t / ticks);
            g.setColor(t == 0 ? INK_3 : LINE);
            g.setStroke(new BasicStroke(t == 0 ? 1.2f : 1f));
            g.drawLine(left, y, right, y);
            g.setColor(INK_3);
            String label = String.valueOf(value);
            g.drawString(label, left - 10 - g.getFontMetrics().stringWidth(label), y + 4);
        }

        double band = (double) plotW / ranges.size();
        for (int i = 0; i < ranges.size(); i++) {
            int[] range = ranges.get(i);
            int x = (int) Math.round(left + band * i);
            int w = (int) Math.round(band) - 2;
            int h = (int) Math.round((double) plotH * counts[i] / axisMax);
            int y = bottom - h;
            g.setColor(PALETTE[0]);
            g.fill(new Rectangle2D.Double(x + 1, y, Math.max(2, w), h));
            g.setColor(INK);
            g.setFont(font(Font.BOLD, 12));
            String valueText = String.valueOf(counts[i]);
            g.drawString(valueText, x + Math.max(2, w) / 2 - g.getFontMetrics().stringWidth(valueText) / 2, y - 6);

            g.setColor(INK_2);
            g.setFont(font(Font.PLAIN, 11));
            String rangeLabel = range[0] == range[1] ? String.valueOf(range[0]) : range[0] + "-" + range[1];
            g.drawString(rangeLabel, x + Math.max(2, w) / 2 - g.getFontMetrics().stringWidth(rangeLabel) / 2,
                    bottom + 20);
        }

        // 均分参考线：把均分映射到 x 轴，虚线贯穿绘图区
        if (answeredCount > 0) {
            g.setColor(new Color(0xF5, 0x9E, 0x2B));
            g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER,
                    10, new float[]{5, 4}, 0));
            double ratio = (averageScore - min) / Math.max(1, max - min);
            int mx = (int) Math.round(left + plotW * Math.min(1, Math.max(0, ratio)));
            g.drawLine(mx, top, mx, bottom);
            g.setColor(new Color(0xB4, 0x53, 0x09));
            g.setFont(font(Font.BOLD, 12));
            String meanText = "均分 " + String.format(Locale.ROOT, "%.2f", averageScore);
            g.drawString(meanText, Math.min(mx + 6, right - 80), top + 14);
        }

        g.setColor(INK_3);
        g.setFont(font(Font.PLAIN, 11));
        g.drawString("人数", left - 40, top - 24);

        drawFrame(g, surveyTitle, generatedAt, watermark);
        return encode(image, g);
    }

    /* ==================== 公共绘制 ==================== */

    private static BufferedImage blank() {
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(BG);
        g.fillRect(0, 0, WIDTH, HEIGHT);
        g.dispose();
        return image;
    }

    private static Graphics2D graphics(BufferedImage image) {
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        return g;
    }

    private static void drawHeader(Graphics2D g, String surveyTitle, String questionTitle, String subtitle) {
        g.setColor(new Color(0x3B, 0x82, 0xF6));
        g.fill(new Rectangle2D.Double(42, 44, 5, 54));
        g.setColor(INK_3);
        g.setFont(font(Font.PLAIN, 12));
        g.drawString(truncate(g, surveyTitle == null ? "" : surveyTitle, 720), 60, 48);

        g.setColor(INK);
        g.setFont(font(Font.BOLD, 22));
        List<String> lines = wrap(g, questionTitle == null ? "" : questionTitle, 800);
        int ly = 80;
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            g.drawString(lines.get(i), 60, ly);
            ly += 28;
        }
        g.setColor(INK_2);
        g.setFont(font(Font.PLAIN, 13));
        g.drawString(subtitle, 60, Math.max(ly, 126) + 2);
        g.setColor(LINE);
        g.setStroke(new BasicStroke(1f));
        g.drawLine(42, 156, WIDTH - 42, 156);
    }

    private static void drawFrame(Graphics2D g, String surveyTitle, String generatedAt, boolean watermark) {
        g.setColor(LINE);
        g.setStroke(new BasicStroke(1f));
        g.drawLine(42, HEIGHT - 48, WIDTH - 42, HEIGHT - 48);
        g.setColor(INK_3);
        g.setFont(font(Font.PLAIN, 11));
        g.drawString("统计口径：已提交答卷（不含草稿 / 已撤回） · 生成时间 " + generatedAt,
                42, HEIGHT - 28);

        if (watermark) {
            g.setFont(font(Font.BOLD, 26));
            g.setColor(new Color(59, 130, 246, 26));
            String text = (surveyTitle == null ? "问卷" : surveyTitle) + " · " + generatedAt;
            for (int y = 160; y < HEIGHT + 120; y += 150) {
                for (int x = -180; x < WIDTH + 220; x += 420) {
                    Graphics2D wg = (Graphics2D) g.create();
                    wg.rotate(Math.toRadians(-24), x, y);
                    wg.drawString(text, x, y);
                    wg.dispose();
                }
            }
            g.setColor(new Color(148, 156, 168));
            g.setFont(font(Font.PLAIN, 11));
            String mark = "问卷：" + (surveyTitle == null ? "" : surveyTitle) + " · 生成时间：" + generatedAt;
            g.drawString(truncate(g, mark, 420), WIDTH - 42 - g.getFontMetrics().stringWidth(
                    truncate(g, mark, 420)), HEIGHT - 28);
        }
    }

    private static byte[] encode(BufferedImage image, Graphics2D g) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            g.dispose();
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("统计图表渲染失败", ex);
        }
    }

    private static long niceMax(long value) {
        if (value <= 5) return 5;
        long magnitude = (long) Math.pow(10, Math.floor(Math.log10(value)));
        long normalized = (long) Math.ceil((double) value / magnitude);
        long[] steps = {1, 2, 5, 10};
        for (long step : steps) {
            if (normalized <= step) return Math.max(1, step * magnitude);
        }
        return normalized * magnitude;
    }

    private static String truncate(Graphics2D g, String text, int maxWidth) {
        String value = text == null ? "" : text;
        FontMetrics fm = g.getFontMetrics();
        if (fm.stringWidth(value) <= maxWidth) return value;
        String ellipsis = "…";
        int width = fm.stringWidth(ellipsis);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (width + fm.stringWidth(String.valueOf(ch)) > maxWidth) break;
            sb.append(ch);
            width += fm.stringWidth(String.valueOf(ch));
        }
        return sb + ellipsis;
    }

    private static List<String> wrap(Graphics2D g, String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) {
            lines.add("");
            return lines;
        }
        FontMetrics fm = g.getFontMetrics();
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (fm.stringWidth(current.toString() + ch) > maxWidth && current.length() > 0) {
                lines.add(current.toString());
                current.setLength(0);
            }
            current.append(ch);
            if (lines.size() >= 2) break;
        }
        if (current.length() > 0 && lines.size() < 2) lines.add(current.toString());
        if (lines.isEmpty()) lines.add("");
        return lines;
    }

    private static void drawCentered(Graphics2D g, String text, int cx, int cy, Font font, Color color) {
        g.setFont(font);
        g.setColor(color);
        FontMetrics fm = g.getFontMetrics();
        g.drawString(text, cx - fm.stringWidth(text) / 2, cy + fm.getAscent() / 3);
    }
}
