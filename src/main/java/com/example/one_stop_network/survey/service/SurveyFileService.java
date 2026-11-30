package com.example.one_stop_network.survey.service;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.material.WatermarkClient;
import com.example.one_stop_network.evaluation.material.WatermarkStyle;
import com.example.one_stop_network.evaluation.material.WatermarkStyleService;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.news.enums.RoleType;
import com.example.one_stop_network.security.CurrentUser;
import com.example.one_stop_network.security.CurrentUserResolver;
import com.example.one_stop_network.survey.dto.SurveyFileView;
import com.example.one_stop_network.survey.entity.Survey;
import com.example.one_stop_network.survey.entity.SurveyFile;
import com.example.one_stop_network.survey.entity.SurveyQuestion;
import com.example.one_stop_network.survey.enums.QuestionType;
import com.example.one_stop_network.survey.enums.SurveyFileStatus;
import com.example.one_stop_network.survey.enums.SurveyStatus;
import com.example.one_stop_network.survey.repository.SurveyFileRepository;
import com.example.one_stop_network.survey.repository.SurveyQuestionRepository;
import com.example.one_stop_network.survey.repository.SurveyRepository;
import com.example.one_stop_network.survey.repository.SurveyResponseRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * 文件上传题的附件上传与预览。
 *
 * 沿用系统自动水印规则：PNG / JPEG / PDF 上传后先入队异步叠加水印，
 * 只有 READY 状态才会随答卷提交；doc/docx 等无法水印的文档按原文件留存。
 * 类型、单文件大小、份数限制均取题目上的配置。
 */
@Service
public class SurveyFileService {

    /** 水印服务支持的扩展名。 */
    private static final Set<String> WATERMARK_EXT = Set.of("png", "jpg", "jpeg", "pdf");
    private static final long MAX_SERVER_BYTES = 15L * 1024 * 1024;
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter SUBMITTED_AT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final SurveyFileRepository fileRepository;
    private final SurveyRepository surveyRepository;
    private final SurveyQuestionRepository questionRepository;
    private final SurveyResponseRepository responseRepository;
    private final WatermarkStyleService watermarkStyles;
    private final EvaluationStudentRepository evaluationStudents;
    private final CurrentUserResolver currentUserResolver;
    private final ApplicationEventPublisher events;

    public SurveyFileService(SurveyFileRepository fileRepository,
                             SurveyRepository surveyRepository,
                             SurveyQuestionRepository questionRepository,
                             SurveyResponseRepository responseRepository,
                             WatermarkStyleService watermarkStyles,
                             EvaluationStudentRepository evaluationStudents,
                             CurrentUserResolver currentUserResolver,
                             ApplicationEventPublisher events) {
        this.fileRepository = fileRepository;
        this.surveyRepository = surveyRepository;
        this.questionRepository = questionRepository;
        this.responseRepository = responseRepository;
        this.watermarkStyles = watermarkStyles;
        this.evaluationStudents = evaluationStudents;
        this.currentUserResolver = currentUserResolver;
        this.events = events;
    }

    /** 上传附件：立即返回 PROCESSING（文档为 READY），图片/PDF 事务提交后异步水印。 */
    @Transactional
    public SurveyFileView upload(Long surveyId, Long questionId, MultipartFile upload) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        Survey survey = requireOpenSurvey(surveyId);
        SurveyQuestion question = requireFileQuestion(surveyId, questionId);

        if (upload == null || upload.isEmpty()) {
            throw BizException.badRequest("请选择要上传的文件");
        }
        int maxMb = question.getMaxFileSizeMb() == null ? 10 : question.getMaxFileSizeMb();
        long maxBytes = Math.min(MAX_SERVER_BYTES, maxMb * 1024L * 1024L);
        if (upload.getSize() > maxBytes) {
            throw BizException.badRequest("单个附件不能超过 " + maxMb + "MB");
        }
        int maxFiles = question.getMaxFiles() == null ? 1 : question.getMaxFiles();
        long used = fileRepository.countByUploaderIdAndQuestionIdAndStatusNot(
                user.id(), questionId, SurveyFileStatus.FAILED);
        if (used >= maxFiles) {
            throw BizException.badRequest("该题最多上传 " + maxFiles + " 份附件");
        }

        byte[] original;
        try {
            original = upload.getBytes();
        } catch (IOException ex) {
            throw BizException.badRequest("读取上传文件失败");
        }
        String declared = extensionOf(upload.getOriginalFilename());
        Set<String> allowed = allowedTypes(question);
        Detected detected = detect(original, declared, allowed);

        SurveyFile file = new SurveyFile();
        file.setSurveyId(surveyId);
        file.setQuestionId(questionId);
        file.setUploaderId(user.id());
        file.setFilename(filenameOf(upload.getOriginalFilename(), detected.extension()));
        file.setContentType(detected.contentType());
        file.setUploadToken(UUID.randomUUID().toString());
        file.setCreatedAt(Instant.now());

        if (detected.watermark()) {
            file.setStatus(SurveyFileStatus.PROCESSING);
            file.setWatermarked(false);
            fileRepository.save(file);
            WatermarkStyle style = watermarkStyles.current();
            // 姓名 / 学号 / 班级尽量取自综测学生档案；问卷不关联申报周期，
            // 学年位置放问卷标题，标签固定为“问卷材料”，与综测材料水印区分。
            String studentNumber = user.account();
            String className = "未关联班级";
            var profile = evaluationStudents.findByUserId(user.id());
            if (profile.isPresent()) {
                studentNumber = profile.get().getStudentNumber();
                className = profile.get().getClassName();
            }
            WatermarkClient.Content content = new WatermarkClient.Content(
                    user.name(), studentNumber, className, survey.getTitle(), "",
                    SUBMITTED_AT.format(Instant.now().atZone(ZONE)), style.getExtraText(), "问卷材料");
            events.publishEvent(new SurveyFileUploadedEvent(file.getId(), file.getUploadToken(), original,
                    content, watermarkStyles.toClientStyle(style)));
        } else {
            file.markReady(original, detected.contentType(), false);
            fileRepository.save(file);
        }
        return toView(file);
    }

    /** 当前登录人在某题下已上传的附件（含失败记录，便于前端提示重传）。 */
    @Transactional(readOnly = true)
    public List<SurveyFileView> list(Long surveyId, Long questionId) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        requireQuestion(surveyId, questionId);
        return fileRepository.findByUploaderIdAndQuestionIdOrderByIdAsc(user.id(), questionId).stream()
                .map(SurveyFileService::toView)
                .toList();
    }

    /** 预览 / 下载：仅上传者、问卷创建者与管理员；水印未完成时 409。 */
    @Transactional(readOnly = true)
    public SurveyFile preview(Long id) {
        SurveyFile file = fileRepository.findById(id).orElseThrow(() -> BizException.notFound("附件"));
        CurrentUser user = currentUserResolver.requireCurrentUser();
        boolean owner = file.getUploaderId().equals(user.id());
        boolean admin = user.hasRole(RoleType.ADMIN) || user.hasRole(RoleType.SUPER_ADMIN);
        boolean creator = surveyRepository.findById(file.getSurveyId())
                .map(s -> s.getCreatorId().equals(user.id()))
                .orElse(false);
        if (!owner && !admin && !creator) {
            throw BizException.forbidden("无权查看该附件");
        }
        if (file.getStatus() == SurveyFileStatus.FAILED) {
            throw BizException.conflict(file.getFailureReason() == null ? "附件处理失败，请重新上传" : file.getFailureReason());
        }
        if (file.getStatus() != SurveyFileStatus.READY || file.getContent() == null || file.getContent().length == 0) {
            throw BizException.conflict("附件水印正在生成，请稍后刷新预览");
        }
        return file;
    }

    /** 删除本人上传的附件；已提交答卷后不允许删除，避免答卷引用失效。 */
    @Transactional
    public void delete(Long id) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        SurveyFile file = fileRepository.findById(id).orElseThrow(() -> BizException.notFound("附件"));
        boolean admin = user.hasRole(RoleType.ADMIN) || user.hasRole(RoleType.SUPER_ADMIN);
        if (!file.getUploaderId().equals(user.id()) && !admin) {
            throw BizException.forbidden("只能删除本人上传的附件");
        }
        if (responseRepository.existsBySurveyIdAndRespondentId(file.getSurveyId(), file.getUploaderId())) {
            throw BizException.badRequest("答卷已提交，附件不可删除");
        }
        fileRepository.delete(file);
    }

    private Survey requireOpenSurvey(Long surveyId) {
        Survey survey = surveyRepository.findById(surveyId)
                .orElseThrow(() -> BizException.notFound("问卷"));
        if (survey.isDeadlineReached(Instant.now())) {
            throw BizException.badRequest("问卷已截止，答卷停止接收");
        }
        if (survey.getStatus() != SurveyStatus.PUBLISHED) {
            throw BizException.badRequest("问卷未发布或已关闭，不能上传附件");
        }
        return survey;
    }

    private SurveyQuestion requireFileQuestion(Long surveyId, Long questionId) {
        SurveyQuestion question = requireQuestion(surveyId, questionId);
        if (question.getType() != QuestionType.FILE) {
            throw BizException.badRequest("该题目不是文件上传题");
        }
        return question;
    }

    private SurveyQuestion requireQuestion(Long surveyId, Long questionId) {
        SurveyQuestion question = questionRepository.findById(questionId)
                .orElseThrow(() -> BizException.notFound("题目"));
        if (!question.getSurvey().getId().equals(surveyId)) {
            throw BizException.badRequest("题目不属于当前问卷");
        }
        return question;
    }

    private static Set<String> allowedTypes(SurveyQuestion question) {
        String raw = question.getAllowedFileTypes();
        if (raw == null || raw.isBlank()) return Set.of("png", "jpg", "jpeg", "pdf");
        return new LinkedHashSet<>(Arrays.asList(raw.toLowerCase(Locale.ROOT).split(",")));
    }

    private record Detected(String extension, String contentType, boolean watermark) {
    }

    private Detected detect(byte[] data, String declared, Set<String> allowed) {
        boolean pdf = startsWith(data, "%PDF-".getBytes(StandardCharsets.US_ASCII));
        boolean png = data.length >= 8 && (data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G';
        boolean jpeg = data.length >= 3 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF;

        Detected detected;
        if (pdf) {
            detected = new Detected("pdf", "application/pdf", true);
        } else if (png) {
            detected = new Detected("png", "image/png", true);
        } else if (jpeg) {
            detected = new Detected("jpg", "image/jpeg", true);
        } else if (WATERMARK_EXT.contains(declared)) {
            throw BizException.badRequest("文件内容与扩展名不符，请重新选择");
        } else {
            String ext = declared.isBlank() ? "bin" : declared;
            detected = new Detected(ext, contentTypeOf(ext), false);
        }
        if (!allowedTypesContains(allowed, detected.extension())) {
            throw BizException.badRequest("本题仅支持 " + String.join("、", allowed) + " 格式的附件");
        }
        return detected;
    }

    private static boolean allowedTypesContains(Set<String> allowed, String extension) {
        if (allowed.contains(extension)) return true;
        return switch (extension) {
            case "jpg", "jpeg" -> allowed.contains("jpg") || allowed.contains("jpeg");
            default -> false;
        };
    }

    private static String extensionOf(String filename) {
        if (filename == null) return "";
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) return "";
        return filename.substring(dot + 1).trim().toLowerCase(Locale.ROOT);
    }

    private static String filenameOf(String original, String extension) {
        String base = original == null || original.isBlank() ? "attachment" : original.trim();
        int slash = Math.max(base.lastIndexOf('/'), base.lastIndexOf('\\'));
        if (slash >= 0) base = base.substring(slash + 1);
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        base = base.replaceAll("[\\p{Cntrl}\"<>|:*?]", "_").trim();
        if (base.isEmpty()) base = "attachment";
        if (base.length() > 100) base = base.substring(0, 100);
        return base + "." + extension;
    }

    private static String contentTypeOf(String extension) {
        return switch (extension) {
            case "doc" -> "application/msword";
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "xls" -> "application/vnd.ms-excel";
            case "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case "ppt" -> "application/vnd.ms-powerpoint";
            case "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation";
            case "zip" -> "application/zip";
            default -> "application/octet-stream";
        };
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        if (data.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) if (data[i] != prefix[i]) return false;
        return true;
    }

    private static SurveyFileView toView(SurveyFile file) {
        return new SurveyFileView(file.getId(), file.getSurveyId(), file.getQuestionId(), file.getFilename(),
                file.getContentType(), file.getSize() == null ? 0 : file.getSize(), file.getStatus(),
                file.getFailureReason(), Boolean.TRUE.equals(file.getWatermarked()), file.getCreatedAt());
    }
}
