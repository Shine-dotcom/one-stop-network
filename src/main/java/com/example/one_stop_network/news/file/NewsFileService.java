package com.example.one_stop_network.news.file;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.news.entity.News;
import com.example.one_stop_network.news.enums.NewsStatus;
import com.example.one_stop_network.news.enums.RoleType;
import com.example.one_stop_network.news.repository.NewsRepository;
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

    /** 图片一律按扩展名给出规范 Content-Type，不接受客户端声明值。 */
    private static final java.util.Map<String, String> IMAGE_CONTENT_TYPES = java.util.Map.of(
            "jpg", "image/jpeg", "jpeg", "image/jpeg", "png", "image/png",
            "gif", "image/gif", "webp", "image/webp", "bmp", "image/bmp");

    /** 附件同理；未知扩展名一律 octet-stream，避免被当成 HTML/SVG 内联解析。 */
    private static final java.util.Map<String, String> ATTACHMENT_CONTENT_TYPES = java.util.Map.ofEntries(
            java.util.Map.entry("pdf", "application/pdf"),
            java.util.Map.entry("doc", "application/msword"),
            java.util.Map.entry("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
            java.util.Map.entry("xls", "application/vnd.ms-excel"),
            java.util.Map.entry("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
            java.util.Map.entry("ppt", "application/vnd.ms-powerpoint"),
            java.util.Map.entry("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation"),
            java.util.Map.entry("txt", "text/plain; charset=UTF-8"),
            java.util.Map.entry("zip", "application/zip"));
    private static final Pattern FILE_ID_PATTERN =
            Pattern.compile("/api/news/files/(\\d+)");

    private final NewsFileRepository repository;
    private final NewsRepository newsRepository;
    private final CurrentUserResolver currentUserResolver;
    private final long maxFileBytes;
    private final long maxImageBytesPerNews;

    public NewsFileService(NewsFileRepository repository,
                           NewsRepository newsRepository,
                           CurrentUserResolver currentUserResolver,
                           @Value("${app.news.max-file-bytes:15728640}") long maxFileBytes,
                           @Value("${app.news.max-image-bytes-per-news:15728640}") long maxImageBytesPerNews) {
        this.repository = repository;
        this.newsRepository = newsRepository;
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
        // 不信任客户端声明的 Content-Type：它决定了下载时的响应头，
        // 之前把 .png 声明成 image/svg+xml 就能让服务端以 image/svg+xml 内联返回带脚本的 SVG。
        String contentType;

        if (kind == NewsFileKind.IMAGE) {
            if (!IMAGE_EXTENSIONS.contains(extension)) {
                throw BizException.badRequest("图片仅支持 jpg/jpeg/png/gif/webp/bmp 格式");
            }
            contentType = IMAGE_CONTENT_TYPES.getOrDefault(extension, "application/octet-stream");
            byte[] head;
            try {
                head = file.getBytes();
            } catch (IOException ex) {
                throw BizException.badRequest("读取上传文件失败");
            }
            if (!looksLikeImage(extension, head)) {
                throw BizException.badRequest("文件内容不是有效图片");
            }
            return save(kind, originalName, contentType, head, user);
        }
        if (WPS_EXTENSIONS.contains(extension)) {
            throw BizException.badRequest("不支持上传 WPS 三件套格式（.wps/.wpt/.et/.ett/.dps/.dpt），请另存为 Office 格式或 PDF");
        }
        contentType = ATTACHMENT_CONTENT_TYPES.getOrDefault(extension, "application/octet-stream");
        try {
            return save(kind, originalName, contentType, file.getBytes(), user);
        } catch (IOException ex) {
            throw BizException.badRequest("读取上传文件失败");
        }
    }

    private NewsFileView save(NewsFileKind kind, String originalName, String contentType,
                              byte[] content, CurrentUser user) {
        NewsFile saved = repository.save(new NewsFile(kind, originalName, contentType,
                (long) content.length, content, user.id()));
        return NewsFileView.from(saved);
    }

    /**
     * 按扩展名校验真实文件头，挡住“HTML/SVG 改名成 .png”的伪造上传。
     * 注意这里只做粗校验，不解析图像；渲染侧还有 nosniff + CSP sandbox 兜底。
     */
    private boolean looksLikeImage(String extension, byte[] data) {
        if (data == null || data.length < 8) {
            return false;
        }
        return switch (extension) {
            case "png" -> (data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G';
            case "jpg", "jpeg" -> (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF;
            case "gif" -> data[0] == 'G' && data[1] == 'I' && data[2] == 'F' && data[3] == '8';
            case "webp" -> data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
                    && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P';
            case "bmp" -> data[0] == 'B' && data[1] == 'M';
            default -> false;
        };
    }

    @Transactional(readOnly = true)
    public NewsFile require(Long id) {
        return repository.findById(id).orElseThrow(() -> BizException.notFound("文件"));
    }

    /** 内部使用：调用方（新闻视图组装）已完成权限校验，这里不再重复判断 */
    @Transactional(readOnly = true)
    public List<NewsFileView> listByNewsId(Long newsId) {
        return repository.findByNewsIdOrderByIdAsc(newsId).stream().map(NewsFileView::from).toList();
    }

    /**
     * 读取文件前的可见性校验（防 IDOR）：
     * <ul>
     *   <li>已发布新闻的文件——匿名公开（正文图片/附件本就要对公众可见）；</li>
     *   <li>草稿/待审/驳回新闻的文件、尚未绑定新闻的上传——仅上传者本人、审核类角色、管理员可读。</li>
     * </ul>
     * 之前这里只看 ID 存在与否，未登录者遍历 {@code /api/news/files/1..N} 即可下载未发布内容。
     */
    @Transactional(readOnly = true)
    public NewsFile requireReadable(Long id) {
        NewsFile file = require(id);
        News news = file.getNewsId() == null ? null
                : newsRepository.findById(file.getNewsId()).orElse(null);
        if (news != null && news.getStatus() == NewsStatus.PUBLISHED) {
            return file;
        }
        CurrentUser user;
        try {
            user = currentUserResolver.requireCurrentUser();
        } catch (BizException notLoggedIn) {
            throw BizException.unauthorized("该文件未公开，请登录后查看");
        }
        if (isStaff(user)) return file;
        if (user.id() != null && user.id().equals(file.getUploaderId())) return file;
        throw BizException.forbidden("无权访问该文件");
    }

    /** 某条新闻的附件列表（同样按新闻状态收敛可见性） */
    @Transactional(readOnly = true)
    public List<NewsFileView> listVisibleByNewsId(Long newsId) {
        News news = newsRepository.findById(newsId).orElseThrow(() -> BizException.notFound("新闻"));
        if (news.getStatus() != NewsStatus.PUBLISHED) {
            CurrentUser user;
            try {
                user = currentUserResolver.requireCurrentUser();
            } catch (BizException notLoggedIn) {
                throw BizException.unauthorized("该新闻未发布，请登录后查看");
            }
            boolean author = user.id() != null && user.id().equals(news.getAuthorId());
            if (!isStaff(user) && !author) {
                throw BizException.forbidden("无权查看该新闻的附件");
            }
        }
        return repository.findByNewsIdOrderByIdAsc(newsId).stream().map(NewsFileView::from).toList();
    }

    private boolean isStaff(CurrentUser user) {
        return user.hasRole(RoleType.ADMIN) || user.hasRole(RoleType.SUPER_ADMIN)
                || user.hasRole(RoleType.TEACHER) || user.hasRole(RoleType.SCHOOL_LEADER);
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
