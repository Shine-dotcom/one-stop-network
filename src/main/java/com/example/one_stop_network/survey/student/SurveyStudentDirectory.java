package com.example.one_stop_network.survey.student;

import java.util.Optional;

/**
 * 学号身份目录：问卷模块只依赖这个接口取「登录人的学号」，不直接耦合学生库实现。
 *
 * <p>实现由学生库（综测模块）提供，绑定关系以学生库为准；
 * 学生库未收录或已被移出名单的账号拿不到身份，绑定学号的问卷因此不能提交。</p>
 */
public interface SurveyStudentDirectory {

    /**
     * 按登录用户 ID 查学号身份。
     *
     * @param userId 登录用户 ID
     * @return 未在学生库中、或已被移出名单时返回 empty
     */
    Optional<StudentIdentity> findByUserId(Long userId);

    /**
     * 学生身份快照。
     *
     * @param studentNumber 学号（唯一身份）
     * @param className     班级
     * @param rosterActive  是否在册：被移出名单的账号视为不在学生库中
     * @param frozen        是否毕业冻结：冻结账号禁止填报
     */
    record StudentIdentity(String studentNumber,
                           String className,
                           boolean rosterActive,
                           boolean frozen) {
    }
}
