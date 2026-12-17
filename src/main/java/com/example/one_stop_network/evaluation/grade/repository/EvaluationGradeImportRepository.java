package com.example.one_stop_network.evaluation.grade.repository;

import com.example.one_stop_network.evaluation.grade.domain.EvaluationGradeImport;
import com.example.one_stop_network.evaluation.grade.domain.GradeImportStatus;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface EvaluationGradeImportRepository extends JpaRepository<EvaluationGradeImport, Long> {

    @Query("select g from EvaluationGradeImport g where (g.deleted is null or g.deleted = false) "
            + "order by g.createdAt desc, g.id desc")
    List<EvaluationGradeImport> findActive(Pageable pageable);

    @Query("select g from EvaluationGradeImport g where g.academicYear = :academicYear "
            + "and g.className = :className and (g.deleted is null or g.deleted = false) "
            + "order by g.createdAt desc, g.id desc")
    List<EvaluationGradeImport> findActiveByScope(@Param("academicYear") String academicYear,
                                                  @Param("className") String className);

    @Query("select g from EvaluationGradeImport g where g.academicYear = :academicYear "
            + "and g.className = :className and g.term = :term and g.status = :status "
            + "and (g.deleted is null or g.deleted = false) order by g.createdAt desc, g.id desc")
    List<EvaluationGradeImport> findActiveLatest(@Param("academicYear") String academicYear,
                                                 @Param("className") String className,
                                                 @Param("term") String term,
                                                 @Param("status") GradeImportStatus status,
                                                 Pageable pageable);

    /**
     * 同一学年、班级、学期、状态下的全部未删除批次，按上传时间倒序。
     * 用于按学生合并“每生取最新已确认批次”的成绩视图。
     */
    @Query("select g from EvaluationGradeImport g where g.academicYear = :academicYear "
            + "and g.className = :className and g.term = :term and g.status = :status "
            + "and (g.deleted is null or g.deleted = false) order by g.createdAt desc, g.id desc")
    List<EvaluationGradeImport> findActiveAllByTermAndStatus(@Param("academicYear") String academicYear,
                                                             @Param("className") String className,
                                                             @Param("term") String term,
                                                             @Param("status") GradeImportStatus status);

    /* ---------------- 兼容旧调用：统一只返回未删除批次 ---------------- */

    default List<EvaluationGradeImport> findByAcademicYearAndClassNameOrderByCreatedAtDescIdDesc(
            String academicYear, String className) {
        return findActiveByScope(academicYear, className);
    }

    default List<EvaluationGradeImport> findTop100ByOrderByCreatedAtDescIdDesc() {
        return findActive(PageRequest.of(0, 100));
    }

    default java.util.Optional<EvaluationGradeImport> findFirstByAcademicYearAndClassNameAndTermAndStatusOrderByCreatedAtDescIdDesc(
            String academicYear, String className, String term, GradeImportStatus status) {
        return findActiveLatest(academicYear, className, term, status, PageRequest.of(0, 1))
                .stream().findFirst();
    }
}
