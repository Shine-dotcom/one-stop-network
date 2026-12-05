package com.example.one_stop_network.workflow.controller;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.news.enums.RoleType;
import com.example.one_stop_network.security.CurrentUser;
import com.example.one_stop_network.security.CurrentUserResolver;
import com.example.one_stop_network.workflow.dto.WorkflowInstanceView;
import com.example.one_stop_network.workflow.service.WorkflowEngine;
import org.springframework.web.bind.annotation.*;

/**
 * 工作流接口（骨架，不填具体内容）。
 *
 * <p>权限：创建与推进仅管理员（辅导员）/超级管理员；查询仅发起人本人或管理员。
 * 发起人、操作人一律取自登录态，<b>不接受客户端传入的用户 ID</b>，
 * 否则任何登录用户都能冒名创建/推进流程（审计也会失真）。</p>
 */
@RestController
@RequestMapping("/api/workflow")
public class WorkflowController {

    private final WorkflowEngine engine;
    private final CurrentUserResolver users;

    public WorkflowController(WorkflowEngine engine, CurrentUserResolver users) {
        this.engine = engine;
        this.users = users;
    }

    /** 创建工作流实例（开始流程）：发起人 = 当前登录用户，忽略客户端传值。 */
    @PostMapping("/instances")
    public WorkflowInstanceView start(@RequestParam(required = false) Long initiatorUserId) {
        CurrentUser operator = requireAdmin();
        return WorkflowInstanceView.from(engine.start(operator.id()));
    }

    /** 推进到下一步：操作人 = 当前登录用户。 */
    @PostMapping("/instances/{id}/advance")
    public WorkflowInstanceView advance(@PathVariable Long id,
                                        @RequestParam(required = false) Long operatorUserId) {
        CurrentUser operator = requireAdmin();
        return WorkflowInstanceView.from(engine.advance(id, operator.id()));
    }

    /** 查询工作流实例：仅发起人本人或管理员。 */
    @GetMapping("/instances/{id}")
    public WorkflowInstanceView get(@PathVariable Long id) {
        CurrentUser user = users.requireCurrentUser();
        var instance = engine.get(id);
        if (!isAdmin(user) && !user.id().equals(instance.getInitiatorUserId())) {
            throw BizException.forbidden("仅发起人或管理员可查看该流程");
        }
        return WorkflowInstanceView.from(instance);
    }

    private CurrentUser requireAdmin() {
        CurrentUser user = users.requireCurrentUser();
        if (!isAdmin(user)) {
            throw BizException.forbidden("仅辅导员/管理员可管理综测流程");
        }
        return user;
    }

    private boolean isAdmin(CurrentUser user) {
        return user.hasRole(RoleType.ADMIN) || user.hasRole(RoleType.SUPER_ADMIN);
    }
}
