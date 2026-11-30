package com.example.one_stop_network.evaluation.roster;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 学生信息批量导入接口（仅管理员角色可调用）。
 *
 * <p>辅导员等无权限角色在前端不渲染入口，直接调用也会被服务端拦截；
 * 校验与入库分离：{@code /preview} 只解析与校验并保存待确认批次，
 * {@code /imports/{id}/confirm} 才真正写入。</p>
 */
@RestController
@RequestMapping("/api/evaluation/roster")
public class StudentRosterController {

    private final StudentRosterService service;
    private final PasswordResetService passwordReset;

    public StudentRosterController(StudentRosterService service, PasswordResetService passwordReset) {
        this.service = service;
        this.passwordReset = passwordReset;
    }

    /** 标准模板下载：固定 8 列表头，不接受自定义列名。 */
    @GetMapping("/template")
    public ResponseEntity<byte[]> template() {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("student-import-template.xlsx", StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(StudentRosterService.template());
    }

    /** 上传并校验：返回总行数、新增/更新/跳过/失败行数与逐行错误明细，不写库。 */
    @PostMapping(value = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public StudentRosterService.PreviewView preview(@RequestPart("file") MultipartFile file,
                                                    @RequestParam(required = false) String mode,
                                                    @RequestParam(required = false) String duplicatePolicy) {
        return service.preview(file, mode, duplicatePolicy);
    }

    @GetMapping("/imports")
    public List<StudentRosterService.BatchView> imports() {
        return service.list();
    }

    @GetMapping("/imports/{id}")
    public StudentRosterService.BatchView detail(@PathVariable Long id) {
        return service.detail(id);
    }

    /** 确认入库；全量覆盖必须带 confirmFullOverwrite=true（前端二次确认后提交）。 */
    @PostMapping("/imports/{id}/confirm")
    public StudentRosterService.BatchView confirm(@PathVariable Long id,
                                                  @RequestBody(required = false) ConfirmInput body) {
        return service.confirm(id, body != null && body.confirmFullOverwrite(),
                body == null ? null : body.note());
    }

    @PostMapping("/imports/{id}/cancel")
    public StudentRosterService.BatchView cancel(@PathVariable Long id,
                                                 @RequestBody(required = false) CancelInput body) {
        return service.cancel(id, body == null ? null : body.reason());
    }

    /** 撤销导入预检：返回会删除/恢复多少条，以及不能撤销的原因（如学生已有申报）。 */
    @GetMapping("/imports/{id}/rollback-preview")
    public StudentRosterService.RollbackImpact rollbackPreview(@PathVariable Long id) {
        return service.rollbackImpact(id);
    }

    /** 撤销已入库的学生导入：删除本批次新建账号、恢复被覆盖档案、恢复被移出名单的学生。 */
    @PostMapping("/imports/{id}/rollback")
    public StudentRosterService.RollbackResult rollback(@PathVariable Long id,
                                                        @RequestBody(required = false) CancelInput body) {
        return service.rollback(id, body == null ? null : body.reason());
    }

    /** 学院-专业-班级字典，导入校验与前端提示共用。 */
    @GetMapping("/dictionary")
    public StudentRosterService.DictionaryView dictionary() {
        return service.dictionary();
    }

    @PostMapping("/dictionary")
    public StudentRosterService.OrgUnitView addOrgUnit(@RequestBody OrgUnitInput body) {
        if (body == null) throw com.example.one_stop_network.common.exception.BizException.badRequest("字典内容不能为空");
        return service.addOrgUnit(body.college(), body.major(), body.className());
    }

    public record ConfirmInput(boolean confirmFullOverwrite, String note) {}
    public record CancelInput(String reason) {}
    public record OrgUnitInput(String college, String major, String className) {}

    /** 把学生账号重置为初始密码（默认 123456），下次登录强制修改。 */
    @PostMapping("/students/{studentId}/password/reset")
    public PasswordResetService.ResetView resetStudentPassword(@PathVariable Long studentId) {
        return passwordReset.resetStudent(studentId);
    }
}
