package com.example.one_stop_network.search.repository;

import com.example.one_stop_network.news.entity.News;
import com.example.one_stop_network.search.enums.SearchSort;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 全局检索查询（Criteria API）。
 *
 * 之所以不用 Specification + Pageable：相关度排序需要在 SQL 里按
 * 「标题命中 → 摘要命中 → 其他」分档，再叠加发布时间排序，
 * 直接构造 CriteriaQuery 更清晰，也能保证 count 与列表使用同一组条件。
 */
@Repository
public class GlobalSearchRepository {

    /** LIKE 转义字符 */
    private static final char LIKE_ESCAPE = '\\';

    @PersistenceContext
    private EntityManager em;

    /** 命中总数（与列表条件完全一致） */
    public long count(SearchCriteria c) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Long> cq = cb.createQuery(Long.class);
        Root<News> root = cq.from(News.class);
        cq.select(cb.count(root)).where(predicates(cb, root, c).toArray(new Predicate[0]));
        return em.createQuery(cq).getSingleResult();
    }

    /** 当前页结果（按发布时间或相关度排序） */
    public List<News> findPage(SearchCriteria c) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<News> cq = cb.createQuery(News.class);
        Root<News> root = cq.from(News.class);
        root.fetch("column", JoinType.LEFT);
        cq.select(root)
                .where(predicates(cb, root, c).toArray(new Predicate[0]))
                .orderBy(orders(cb, root, c));

        TypedQuery<News> query = em.createQuery(cq);
        query.setFirstResult(Math.max(c.page(), 0) * c.size());
        query.setMaxResults(c.size());
        return query.getResultList();
    }

    private List<Predicate> predicates(CriteriaBuilder cb, Root<News> root, SearchCriteria c) {
        List<Predicate> ps = new ArrayList<>();

        // 权限可见性：普通用户 = 已发布 + 本人未发布；管理员 = 全部状态
        if (c.ownUserId() != null) {
            ps.add(cb.or(
                    root.get("status").in(c.visibleStatuses()),
                    cb.equal(root.get("authorId"), c.ownUserId())));
        } else {
            ps.add(root.get("status").in(c.visibleStatuses()));
        }
        if (c.requestedStatus() != null) {
            ps.add(cb.equal(root.get("status"), c.requestedStatus()));
        }

        if (c.columnId() != null) {
            ps.add(cb.equal(root.get("column").get("id"), c.columnId()));
        }
        if (c.publisher() != null && !c.publisher().isBlank()) {
            ps.add(cb.like(cb.lower(root.get("publisherName")),
                    "%" + escapeLike(c.publisher().trim().toLowerCase()) + "%", LIKE_ESCAPE));
        }

        // 发布时间：已发布用 publishTime，未发布（草稿等）退回 createdAt，避免筛时间时把草稿全部丢掉
        Expression<Instant> effectiveTime = cb.coalesce(
                root.<Instant>get("publishTime"), root.<Instant>get("createdAt"));
        if (c.from() != null) {
            ps.add(cb.greaterThanOrEqualTo(effectiveTime, c.from()));
        }
        if (c.to() != null) {
            ps.add(cb.lessThanOrEqualTo(effectiveTime, c.to()));
        }

        // 关键词：标题 / 摘要 / 正文 / 发文部门 模糊匹配；多词之间「与」
        for (String term : c.terms()) {
            String like = "%" + escapeLike(term.toLowerCase()) + "%";
            ps.add(cb.or(
                    cb.like(cb.lower(root.get("title")), like, LIKE_ESCAPE),
                    cb.like(cb.lower(root.get("summary")), like, LIKE_ESCAPE),
                    cb.like(cb.lower(root.get("content")), like, LIKE_ESCAPE),
                    cb.like(cb.lower(root.get("publisherName")), like, LIKE_ESCAPE)));
        }
        return ps;
    }

    private List<Order> orders(CriteriaBuilder cb, Root<News> root, SearchCriteria c) {
        List<Order> orders = new ArrayList<>();
        Expression<Instant> effectiveTime = cb.coalesce(
                root.<Instant>get("publishTime"), root.<Instant>get("createdAt"));

        if (c.sort() == SearchSort.RELEVANCE && !c.terms().isEmpty()) {
            String first = "%" + escapeLike(c.terms().get(0).toLowerCase()) + "%";
            Expression<Integer> rank = cb.<Integer>selectCase()
                    .when(cb.like(cb.lower(root.get("title")), first, LIKE_ESCAPE), 0)
                    .when(cb.like(cb.lower(root.get("summary")), first, LIKE_ESCAPE), 1)
                    .when(cb.like(cb.lower(root.get("publisherName")), first, LIKE_ESCAPE), 2)
                    .otherwise(3);
            orders.add(cb.asc(rank));
        }

        if (c.sort() == SearchSort.PUBLISH_ASC) {
            orders.add(cb.asc(effectiveTime));
        } else {
            orders.add(cb.desc(effectiveTime));
        }
        orders.add(cb.desc(root.get("id")));
        return orders;
    }

    /** 转义 LIKE 通配符，避免用户输入 % / _ 变成通配 */
    private String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
