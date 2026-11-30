package com.example.one_stop_network.survey.controller;

import com.example.one_stop_network.survey.dto.SurveyFileView;
import com.example.one_stop_network.survey.entity.SurveyFile;
import com.example.one_stop_network.survey.service.SurveyFileService;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 文件上传题的附件接口。
 * 图片 / PDF 沿用系统自动水印规则，上传后异步生成水印副本；水印完成前不可提交答卷。
 */
@RestController
@RequestMapping("/api/surveys")
public class SurveyFileController {

    private final SurveyFileService fileService;

    public SurveyFileController(SurveyFileService fileService) {
        this.fileService = fileService;
    }

    /** 上传附件（202：已接收，水印异步生成，前端轮询附件列表） */
    @PostMapping(value = "/{surveyId}/questions/{questionId}/files",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public SurveyFileView upload(@PathVariable Long surveyId, @PathVariable Long questionId,
                                 @RequestParam("file") MultipartFile file) {
        return fileService.upload(surveyId, questionId, file);
    }

    /** 我在该题下已上传的附件 */
    @GetMapping("/{surveyId}/questions/{questionId}/files")
    public List<SurveyFileView> list(@PathVariable Long surveyId, @PathVariable Long questionId) {
        return fileService.list(surveyId, questionId);
    }

    /** 预览 / 下载附件（仅上传者、问卷创建者与管理员；统一返回带水印副本） */
    @GetMapping("/files/{id}/content")
    public ResponseEntity<byte[]> content(@PathVariable Long id) {
        SurveyFile file = fileService.preview(id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.getContentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline()
                        .filename(file.getFilename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "sandbox; default-src 'none'")
                .cacheControl(CacheControl.noStore())
                .body(file.getContent());
    }

    /** 删除本人附件（答卷提交后不可删除） */
    @DeleteMapping("/files/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        fileService.delete(id);
    }
}
