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
 * 师生档案 · 教师部分接口（档案、手动新增/编辑、名单导入）。仅管理员可用，
 * 教师本人可通过 GET 查看自己的档案。
 */
@RestController
@RequestMapping("/api/evaluation/teachers")
public class TeacherProfileController {

    private final TeacherProfileService profileService;
    private final TeacherRosterService rosterService;
    private final PasswordResetService passwordReset;

    public TeacherProfileController(TeacherProfileService profileService, TeacherRosterService rosterService,
                                    PasswordResetService passwordReset) {
        this.profileService = profileService;
        this.rosterService = rosterService;
        this.passwordReset = passwordReset;
    }

    /** 把教师账号重置为初始密码（默认 123456），下次登录强制修改。 */
    @PostMapping("/{id}/password/reset")
    public PasswordResetService.ResetView resetPassword(@PathVariable Long id) {
        return passwordReset.resetTeacher(id);
    }

    /* ---------------- 档案 ---------------- */

    @GetMapping
    public List<TeacherProfileService.TeacherView> list() {
        return profileService.list();
    }

    @GetMapping("/{id}")
    public TeacherProfileService.TeacherView detail(@PathVariable Long id) {
        return profileService.detail(id);
    }

    @PostMapping("/manual")
    public TeacherProfileService.TeacherView create(@RequestBody TeacherProfileService.TeacherInput body) {
        return profileService.create(body);
    }

    @PutMapping("/{id}/manual")
    public TeacherProfileService.TeacherView update(@PathVariable Long id,
                                                    @RequestBody TeacherProfileService.TeacherInput body) {
        return profileService.update(id, body);
    }

    /** 停用 / 启用教师：只停用账号与在册标记，档案与历史数据保留。 */
    @PostMapping("/{id}/active")
    public TeacherProfileService.TeacherView toggleActive(@PathVariable Long id,
                                                          @RequestBody(required = false) ActiveInput body) {
        boolean active = body == null || body.active();
        return profileService.toggleActive(id, active, body == null ? null : body.reason());
    }

    /** 调整教师角色（可多选叠加）与班主任绑定班级：同步账号权限并写入审计日志。 */
    @PutMapping("/{id}/roles")
    public TeacherProfileService.TeacherView changeRoles(@PathVariable Long id,
                                                         @RequestBody(required = false) RoleInput body) {
        if (body == null) throw com.example.one_stop_network.common.exception.BizException.badRequest("角色内容不能为空");
        return profileService.changeRoles(id, body.roles(), body.classNames(), body.reason());
    }

    /* ---------------- 名单导入 ---------------- */

    @GetMapping("/import/template")
    public ResponseEntity<byte[]> template() {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("teacher-import-template.xlsx", StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(TeacherRosterService.template());
    }

    @PostMapping(value = "/import/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public TeacherRosterService.PreviewView preview(@RequestPart("file") MultipartFile file,
                                                    @RequestParam(required = false) String mode,
                                                    @RequestParam(required = false) String duplicatePolicy) {
        return rosterService.preview(file, mode, duplicatePolicy);
    }

    @GetMapping("/import/batches")
    public List<TeacherRosterService.BatchView> batches() {
        return rosterService.list();
    }

    @GetMapping("/import/batches/{id}")
    public TeacherRosterService.BatchView batch(@PathVariable Long id) {
        return rosterService.detail(id);
    }

    @PostMapping("/import/batches/{id}/confirm")
    public TeacherRosterService.BatchView confirm(@PathVariable Long id,
                                                  @RequestBody(required = false) ConfirmInput body) {
        return rosterService.confirm(id, body != null && body.confirmFullOverwrite(),
                body == null ? null : body.note());
    }

    /** 撤销教师导入预检：返回会删除/恢复多少条，以及不能撤销的原因。 */
    @GetMapping("/import/batches/{id}/rollback-preview")
    public TeacherRosterService.RollbackImpact rollbackPreview(@PathVariable Long id) {
        return rosterService.rollbackImpact(id);
    }

    /** 撤销已入库的教师导入：删除本批次新建账号、还原被覆盖档案、恢复被移出名单的教师。 */
    @PostMapping("/import/batches/{id}/rollback")
    public TeacherRosterService.RollbackResult rollback(@PathVariable Long id,
                                                        @RequestBody(required = false) CancelInput body) {
        return rosterService.rollback(id, body == null ? null : body.reason());
    }

    public record ActiveInput(boolean active, String reason) {}
    public record RoleInput(List<String> roles, List<String> classNames, String reason) {}
    public record ConfirmInput(boolean confirmFullOverwrite, String note) {}
    public record CancelInput(String reason) {}
}
