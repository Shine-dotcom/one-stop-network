package com.example.one_stop_network.news.file;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 新闻图片 / 附件接口。
 *
 * GET 接口匿名可访问（已发布新闻的正文图片与附件需要对公众可见）；
 * 上传必须登录。
 */
@RestController
@RequestMapping("/api/news/files")
public class NewsFileController {

    private final NewsFileService fileService;

    public NewsFileController(NewsFileService fileService) {
        this.fileService = fileService;
    }

    /** 上传图片（kind=IMAGE）或附件（kind=ATTACHMENT） */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public NewsFileView upload(@RequestParam("file") MultipartFile file,
                               @RequestParam(defaultValue = "ATTACHMENT") String kind) {
        return fileService.upload(file, kind);
    }

    /** 读取文件：图片内联展示；附件默认下载（?download=1 同样触发下载）。未发布新闻的文件需要登录且有权限。 */
    @GetMapping("/{id}")
    public ResponseEntity<byte[]> read(@PathVariable Long id,
                                       @RequestParam(defaultValue = "false") boolean download) {
        NewsFile file = fileService.requireReadable(id);
        boolean asAttachment = download || file.getKind() == NewsFileKind.ATTACHMENT;
        ContentDisposition disposition = asAttachment
                ? ContentDisposition.attachment().filename(file.getOriginalName(), StandardCharsets.UTF_8).build()
                : ContentDisposition.inline().filename(file.getOriginalName(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
                .contentType(parseContentType(file.getContentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "sandbox; default-src 'none'")
                .cacheControl(CacheControl.noStore())
                .body(file.getContent());
    }

    /** 某条新闻的附件列表 */
    @GetMapping("/by-news/{newsId}")
    public List<NewsFileView> listByNews(@PathVariable Long newsId) {
        return fileService.listVisibleByNewsId(newsId);
    }

    private MediaType parseContentType(String value) {
        try {
            return MediaType.parseMediaType(value);
        } catch (Exception ex) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }
}
