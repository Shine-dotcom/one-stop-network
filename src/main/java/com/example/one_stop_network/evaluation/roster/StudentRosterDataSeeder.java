package com.example.one_stop_network.evaluation.roster;

import com.example.one_stop_network.evaluation.domain.EvaluationStudent;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 学生名单导入的基础数据（幂等）：
 * - 学院-专业-班级字典：首次启动时写入数字技术应用产业学院的常见组合，
 *   管理员可继续在管理端追加；导入时班级不存在会直接报错，词典不能由导入自动生成；
 * - 历史学生档案补建角色：已存在的学生按“普通学生”补齐角色记录，
 *   避免导入功能上线前的老数据在学生列表里缺一列。
 */
@Component
@Order(30)
public class StudentRosterDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(StudentRosterDataSeeder.class);

    private static final String COLLEGE = "数字技术应用产业学院";

    private static final List<String[]> UNITS = List.of(
            new String[]{"计算机科学与技术", "计科2026级1班"},
            new String[]{"计算机科学与技术", "计科2026级2班"},
            new String[]{"计算机科学与技术", "计科2025级1班"},
            new String[]{"计算机科学与技术", "计科2024级1班"},
            new String[]{"软件工程", "软工2026级1班"},
            new String[]{"软件工程", "软工2025级1班"},
            new String[]{"数据科学与大数据技术", "数据2026级1班"},
            new String[]{"数据科学与大数据技术", "数据2025级1班"});

    private final StudentOrgUnitRepository orgUnits;
    private final EvaluationStudentRepository students;
    private final StudentRoleRepository roles;

    public StudentRosterDataSeeder(StudentOrgUnitRepository orgUnits, EvaluationStudentRepository students,
                                   StudentRoleRepository roles) {
        this.orgUnits = orgUnits;
        this.students = students;
        this.roles = roles;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (orgUnits.count() == 0) {
            for (String[] unit : UNITS) {
                StudentOrgUnit row = new StudentOrgUnit();
                row.setCollege(COLLEGE);
                row.setMajor(unit[0]);
                row.setClassName(unit[1]);
                row.setEnabled(true);
                row.setCreatedBy("system");
                orgUnits.save(row);
            }
            log.info("已初始化学生组织字典 {} 条（{}-专业-班级）", UNITS.size(), COLLEGE);
        }

        int created = 0;
        for (EvaluationStudent student : students.findAll()) {
            if (student.getStudentNumber() == null) continue;
            if (roles.findByStudentId(student.getId()).isPresent()) continue;
            StudentRole role = new StudentRole();
            role.setStudentId(student.getId());
            role.setStudentNumber(student.getStudentNumber());
            role.setRoleCode(StudentRoleLevel.STUDENT.getCode());
            role.setRoleLevel(StudentRoleLevel.STUDENT.getLevel());
            role.setAuthorities(String.join(",", StudentRoleLevel.STUDENT.getAuthorities()));
            role.setEnabled(true);
            role.setRemark("历史学生档案补建默认角色");
            role.setUpdatedByName("系统");
            roles.save(role);
            created++;
        }
        if (created > 0) log.info("已为 {} 名历史学生补建默认学生角色", created);
    }
}
