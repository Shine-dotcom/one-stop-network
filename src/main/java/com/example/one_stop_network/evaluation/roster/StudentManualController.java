package com.example.one_stop_network.evaluation.roster;

import org.springframework.web.bind.annotation.*;

/**
 * 网页端手动新增 / 编辑学生（单条录入），仅管理员可用。
 *
 * <p>与 Excel 批量导入同一套字段与校验：学号唯一、必填项、学院/专业/班级字典项；
 * 新增时同步创建登录账号（账号=学号）与默认“普通学生”角色，后期角色等级在
 * {@code PUT /api/evaluation/students/{id}/role} 调整。</p>
 */
@RestController
@RequestMapping("/api/evaluation/students")
public class StudentManualController {

    private final StudentManualService service;

    public StudentManualController(StudentManualService service) {
        this.service = service;
    }
    @PostMapping("/manual")
    public StudentManualService.StudentView create(@RequestBody StudentManualService.ManualInput body) {
        return service.create(body);
    }

    @PutMapping("/{id}/manual")
    public StudentManualService.StudentView update(@PathVariable Long id,
                                                   @RequestBody StudentManualService.ManualInput body) {
        return service.update(id, body);
    }
}
