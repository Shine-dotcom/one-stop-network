package com.example.one_stop_network.news.repository;

import com.example.one_stop_network.news.entity.News;
import com.example.one_stop_network.news.enums.NewsStatus;
import com.example.one_stop_network.news.enums.ReviewLevel;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface NewsRepository extends JpaRepository<News, Long>, JpaSpecificationExecutor<News> {

    /** 前台检索：按栏目查已发布新闻（4.1 依靠栏目实现检索），按发布时间倒序 */
    @Query("select n from News n join fetch n.column c " +
            "where c.id = :columnId and n.status = :status order by n.publishTime desc")
    Page<News> findByColumnAndStatus(@Param("columnId") Long columnId,
                                     @Param("status") NewsStatus status,
                                     Pageable pageable);

    /** 审核人待办：某级别下排队/在审的新闻（逐级审核，只能看到自己当前级别的） */
    List<News> findByCurrentReviewLevelAndStatusInOrderBySubmittedAtAsc(
            ReviewLevel level, Collection<NewsStatus> statuses);

    /** 审核人待办：当前用户拥有审核权限的所有级别（多角色时可见所有可审级别） */
    List<News> findByCurrentReviewLevelInAndStatusInOrderBySubmittedAtAsc(
            Collection<ReviewLevel> levels, Collection<NewsStatus> statuses);

    /** 超时未审核：当前处于审核队列且已过截止时间 */
    List<News> findByStatusInAndReviewDeadlineBefore(Collection<NewsStatus> statuses, Instant deadline);

    /** 审核中的新闻（相似度校验用：不得重复进入两个待审核） */
    List<News> findByStatusIn(Collection<NewsStatus> statuses);

    /** 详情查询（连同栏目一起取出，避免懒加载） */
    @Query("select n from News n join fetch n.column c where n.id = :id")
    News findDetailById(@Param("id") Long id);

    /** 管理端：按状态浏览 */
    Page<News> findByStatus(NewsStatus status, Pageable pageable);

    /** 全局检索：已发布公告里出现过的发文部门/发布人（去重、按名称排序） */
    @Query("select distinct n.publisherName from News n " +
            "where n.status = :status and n.publisherName is not null and n.publisherName <> '' " +
            "order by n.publisherName asc")
    List<String> findDistinctPublisherNames(@Param("status") NewsStatus status);
}
