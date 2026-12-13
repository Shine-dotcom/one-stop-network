package com.example.one_stop_network.evaluation.grade.api;

import com.example.one_stop_network.evaluation.grade.service.GradeImportService;
import com.example.one_stop_network.evaluation.grade.service.GradeTemplateWriter;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 成绩导入与绩点计算接口（建周期前的第一步）。
 * 统一前缀 /api/evaluation/grades，权限由 Service 内 EvaluationAccess 校验。
 */
@RestController
@RequestMapping("/api/evaluation/grades")
public class GradeImportController {
    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private final GradeImportService service;

    public GradeImportController(GradeImportService service) {
        this.service = service;
    }

    @PostMapping(value = "/imports", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public GradeImportService.Detail upload(@RequestParam String academicYear,
                                            @RequestParam String className,
                                            @RequestParam(required = false) String term,
                                            @RequestParam("file") MultipartFile file) {
        return service.upload(academicYear, className, term, file);
    }

    /**
     * 手动录入成绩：不传文件，按模板 7 列提交行数据（与 .xlsx 模板列顺序一致）。
     * 落库后同样先进入 PARSED，需再调用 confirm 才作为建周期前的正式数据。
     */
    @PostMapping(value = "/imports/manual", consumes = MediaType.APPLICATION_JSON_VALUE)
    public GradeImportService.Detail manual(@RequestBody ManualGradeRequest request) {
        return service.manual(request);
    }

    /** 只换算、不落库：上传教务系统成绩单或标准模板，直接返回加权平均分/绩点/智育折算分。 */
    @PostMapping(value = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public GradeImportService.Preview preview(@RequestParam(required = false) String className,
                                              @RequestParam("file") MultipartFile file) {
        return service.preview(className, file);
    }

    @GetMapping("/imports")
    public List<GradeImportService.ImportView> list(@RequestParam(required = false) String academicYear,
                                                     @RequestParam(required = false) String className) {
        return service.list(academicYear, className);
    }

    @GetMapping("/imports/{id}")
    public GradeImportService.Detail detail(@PathVariable Long id) {
        return service.detail(id);
    }

    /** 确认后该批成绩才作为建周期前的正式基础数据。 */
    @PostMapping("/imports/{id}/confirm")
    public GradeImportService.Detail confirm(@PathVariable Long id) {
        return service.confirm(id);
    }

    @DeleteMapping("/imports/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id, @RequestParam String reason) {
        service.delete(id, reason);
    }

    /** 建周期前的软校验：是否已有确认过的成绩批次。 */
    @GetMapping("/precheck")
    public GradeImportService.Precheck precheck(@RequestParam String academicYear,
                                                @RequestParam String className,
                                                @RequestParam(required = false) String term) {
        return service.precheck(academicYear, className, term);
    }

    @GetMapping("/template")
    public ResponseEntity<byte[]> template() {
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("grade-import-template.xlsx", StandardCharsets.UTF_8).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(GradeTemplateWriter.template());
    }
}
