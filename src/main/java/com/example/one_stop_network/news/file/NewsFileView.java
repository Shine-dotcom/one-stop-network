package com.example.one_stop_network.news.file;

import java.time.Instant;

/**
 * 文件视图：id / 名称 / 大小 / 类型 / 访问地址。
 *
 * - url：图片内联地址（可直接放进 &lt;img src&gt;）；
 * - downloadUrl：附件下载地址（Content-Disposition: attachment）。
 */
public record NewsFileView(
        Long id,
        String name,
        Long size,
        String sizeText,
        String contentType,
        String kind,
        String url,
        String downloadUrl,
        Instant createdAt
) {

    public static NewsFileView from(NewsFile file) {
        String base = "/api/news/files/" + file.getId();
        return new NewsFileView(
                file.getId(),
                file.getOriginalName(),
                file.getSize(),
                humanSize(file.getSize()),
                file.getContentType(),
                file.getKind().name(),
                base,
                base + "?download=1",
                file.getCreatedAt()
        );
    }

    public static String humanSize(Long bytes) {
        if (bytes == null) {
            return "0 B";
        }
        double size = bytes;
        String[] units = {"B", "KB", "MB", "GB"};
        int unit = 0;
        while (size >= 1024 && unit < units.length - 1) {
            size /= 1024;
            unit++;
        }
        return unit == 0 ? bytes + " B" : String.format("%.1f %s", size, units[unit]);
    }
}
