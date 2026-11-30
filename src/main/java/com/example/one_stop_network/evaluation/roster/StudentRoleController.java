package com.example.one_stop_network.evaluation.roster;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 学生角色权限等级接口。
 *
 * <p>学生本人只能查看自己的角色；调整等级仅限辅导员（管理员）与超管，
 * 每次调整写入审计日志（对象类型：角色权限）。</p>
 */
@RestController
@RequestMapping("/api/evaluation/students")
public class StudentRoleController {

    private final StudentRoleService service;

    public StudentRoleController(StudentRoleService service) {
        this.service = service;
    }

    @GetMapping("/roles")
    public List<StudentRoleService.RoleView> all() {
        return service.all();
    }

    @GetMapping("/{id}/role")
    public StudentRoleService.RoleView view(@PathVariable Long id) {
        return service.view(id);
    }

    @PutMapping("/{id}/role")
    public StudentRoleService.RoleView update(@PathVariable Long id,
                                              @RequestBody RoleInput body) {
        if (body == null) throw com.example.one_stop_network.common.exception.BizException.badRequest("角色内容不能为空");
        return service.update(id, body.roleCode(), body.remark());
    }

    public record RoleInput(String roleCode, String remark) {}
}
