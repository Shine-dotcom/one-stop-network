package com.example.one_stop_network.news.file;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.security.CurrentUser;
import com.example.one_stop_network.security.CurrentUserResolver;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 新闻图片 / 附件存储与绑定。
 *
 * 约束：
 * - 单个文件不超过 15MB（默认，可用 app.news.max-file-bytes 覆盖）；
 * - 单篇新闻正文图片（含封面）合计不超过 15MB；
 * - 附件禁止 WPS 三件套（.wps/.wpt/.et/.ett/.dps/.dpt），其余常见文档格式均可；
 * - 文件随新闻删除而清理；保存新闻时按“当前附件 + 正文中引用的图片”重新绑定。
 */
@Service
public class NewsFileService {

    private static final Set<String> WPS_EXTENSIONS =
            Set.of("wps", "wpt", "et", "ett", "dps", "dpt");
    private static final Set<String> IMAGE_EXTENSIONS =
            Set.of("jpg", "jpeg", "png", "gif", "webp", "bmp");
    private static final Pattern FILE_ID_PATTERN =
            Pattern.compile("/api/news/files/(\\d+)");

    private final NewsFileRepository repository;
    private final CurrentUserResolver currentUserResolver;
    private final long maxFileBytes;
    private final long maxImageBytesPerNews;

    public NewsFileService(NewsFileRepository repository,
                           CurrentUserResolver currentUserResolver,
                           @Value("${app.news.max-file-bytes:15728640}") long maxFileBytes,
                           @Value("${app.news.max-image-bytes-per-news:15728640}") long maxImageBytesPerNews) {
        this.repository = repository;
        this.currentUserResolver = currentUserResolver;
        this.maxFileBytes = maxFileBytes;
        this.maxImageBytesPerNews = maxImageBytesPerNews;
    }

    @Transactional
    public NewsFileView upload(MultipartFile file, String kindText) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        NewsFileKind kind = parseKind(kindText);
        if (file == null || file.isEmpty()) {
            throw BizException.badRequest("请选择要上传的文件");
        }
        if (file.getSize() > maxFileBytes) {
            throw BizException.badRequest("单个文件不能超过 " + NewsFileView.humanSize(maxFileBytes));
        }
        String originalName = sanitizeFilename(file.getOriginalFilename());
        String extension = extensionOf(originalName);
        String contentType = file.getContentType() == null ? "application/octet-stream" : file.getContentType();

        if (kind == NewsFileKind.IMAGE) {
            if (!IMAGE_EXTENSIONS.contains(extension)) {
                throw BizException.badRequest("图片仅支持 jpg/jpeg/png/gif/webp/bmp 格式");
            }
            if (!contentType.toLowerCase(Locale.ROOT).startsWith("image/")) {
                throw BizException.badRequest("文件内容不是有效图片");
            }
        } else if (WPS_EXTENSIONS.contains(extension)) {
            throw BizException.badRequest("不支持上传 WPS 三件套格式（.wps/.wpt/.et/.ett/.dps/.dpt），请另存为 Office 格式或 PDF");
        }

        try {
            NewsFile saved = repository.save(new NewsFile(kind, originalName, contentType,
                    file.getSize(), file.getBytes(), user.id()));
            return NewsFileView.from(saved);
        } catch (IOException ex) {
            throw BizException.badRequest("读取上传文件失败");
        }
    }

    @Transactional(readOnly = true)
    public NewsFile require(Long id) {
        return repository.findById(id).orElseThrow(() -> BizException.notFound("文件"));
    }

    @Transactional(readOnly = true)
    public List<NewsFileView> listByNewsId(Long newsId) {
        return repository.findByNewsIdOrderByIdAsc(newsId).stream().map(NewsFileView::from).toList();
    }

    /**
     * 保存新闻时绑定文件：
     * - explicitIds 为前端提交的附件列表；为 null 表示不改变现有附件（如仅改标题）；
     * - 正文 / 封面中引用的图片自动纳入；
     * - 不再引用的文件直接删除，避免产生孤儿数据。
     */
    @Transactional
    public void bindFiles(Long newsId, List<Long> explicitIds, String htmlContent, String coverImageUrl) {
        LinkedHashSet<Long> keep = new LinkedHashSet<>();
        List<NewsFile> existing = repository.findByNewsIdOrderByIdAsc(newsId);
        if (explicitIds == null) {
            existing.forEach(file -> keep.add(file.getId()));
        } else {
            keep.addAll(explicitIds);
        }
        keep.addAll(extractFileIds(htmlContent));
        keep.addAll(extractFileIds(coverImageUrl));

        for (NewsFile file : existing) {
            if (!keep.contains(file.getId())) {
                repository.delete(file);
            }
        }

        long imageTotal = 0;
        for (Long id : keep) {
            NewsFile file = repository.findById(id)
                    .orElseThrow(() -> BizException.badRequest("文件不存在或已被删除，请重新上传"));
            if (file.getNewsId() != null && !file.getNewsId().equals(newsId)) {
                throw BizException.badRequest("文件《" + file.getOriginalName() + "》已被其他新闻引用，请重新上传");
            }
            file.setNewsId(newsId);
            repository.save(file);
            if (file.getKind() == NewsFileKind.IMAGE) {
                imageTotal += file.getSize();
            }
        }
        if (imageTotal > maxImageBytesPerNews) {
            throw BizException.badRequest("单篇新闻的图片合计不能超过 "
                    + NewsFileView.humanSize(maxImageBytesPerNews)
                    + "，当前已选用 " + NewsFileView.humanSize(imageTotal));
        }
    }

    @Transactional
    public void deleteByNewsId(Long newsId) {
        repository.deleteByNewsId(newsId);
    }

    private List<Long> extractFileIds(String html) {
        List<Long> ids = new ArrayList<>();
        if (html == null || html.isBlank()) {
            return ids;
        }
        Matcher matcher = FILE_ID_PATTERN.matcher(html);
        while (matcher.find()) {
            try {
                ids.add(Long.parseLong(matcher.group(1)));
            } catch (NumberFormatException ignored) {
                // 忽略异常片段
            }
        }
        return ids;
    }

    private NewsFileKind parseKind(String text) {
        if (text == null || text.isBlank()) {
            return NewsFileKind.ATTACHMENT;
        }
        try {
            return NewsFileKind.valueOf(text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw BizException.badRequest("文件类型只能是 IMAGE 或 ATTACHMENT");
        }
    }

    private String sanitizeFilename(String raw) {
        if (raw == null || raw.isBlank()) {
            return "未命名文件";
        }
        String name = raw.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[\\r\\n\\t\\u0000-\\u001f]", "").trim();
        if (name.isBlank()) {
            return "未命名文件";
        }
        return name.length() > 200 ? name.substring(name.length() - 200) : name;
    }

    private String extensionOf(String filename) {
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return "";
        }
        return filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
