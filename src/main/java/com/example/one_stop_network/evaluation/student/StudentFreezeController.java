package com.example.one_stop_network.evaluation.student;

import com.example.one_stop_network.evaluation.domain.EvaluationStudent;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 学生账号冻结 / 解冻接口，仅管理员可用。
 *
 * <p>冻结即时生效：冻结后学生端申报入口置灰，服务端提交接口也会拦截；
 * 冻结与解冻都会写入审计日志，解冻必须备注原因。</p>
 */
@RestController
@RequestMapping("/api/evaluation/students")
public class StudentFreezeController {

    private final StudentFreezeService service;

    public StudentFreezeController(StudentFreezeService service) {
        this.service = service;
    }

    @PostMapping("/{id}/freeze")
    public EvaluationStudent freeze(@PathVariable Long id,
                                    @RequestBody(required = false) StudentFreezeService.FreezeInput body) {
        return service.freeze(id, body == null ? null : body.reason());
    }

    @PostMapping("/{id}/unfreeze")
    public EvaluationStudent unfreeze(@PathVariable Long id,
                                      @RequestBody(required = false) StudentFreezeService.FreezeInput body) {
        return service.unfreeze(id, body == null ? null : body.reason());
    }
}
