package com.example.one_stop_network.workflow.controller;

import com.example.one_stop_network.workflow.dto.WorkflowInstanceView;
import com.example.one_stop_network.workflow.service.WorkflowEngine;
import org.springframework.web.bind.annotation.*;

/**
 * 工作流接口（骨架，不填具体内容）。
 * TODO: 权限控制（辅导员角色校验）待接入。
 */
@RestController
@RequestMapping("/api/workflow")
public class WorkflowController {

    private final WorkflowEngine engine;

    public WorkflowController(WorkflowEngine engine) {
        this.engine = engine;
    }

    /** 创建工作流实例（开始流程）。 */
    @PostMapping("/instances")
    public WorkflowInstanceView start(@RequestParam Long initiatorUserId) {
        return WorkflowInstanceView.from(engine.start(initiatorUserId));
    }

    /** 推进到下一步。 */
    @PostMapping("/instances/{id}/advance")
    public WorkflowInstanceView advance(@PathVariable Long id, @RequestParam(required = false) Long operatorUserId) {
        return WorkflowInstanceView.from(engine.advance(id, operatorUserId));
    }

    /** 查询工作流实例。 */
    @GetMapping("/instances/{id}")
    public WorkflowInstanceView get(@PathVariable Long id) {
        return WorkflowInstanceView.from(engine.get(id));
    }
}
