package com.example.one_stop_network.search.service;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.news.entity.News;
import com.example.one_stop_network.news.entity.NewsColumn;
import com.example.one_stop_network.news.enums.NewsStatus;
import com.example.one_stop_network.news.enums.RoleType;
import com.example.one_stop_network.news.repository.NewsColumnRepository;
import com.example.one_stop_network.news.repository.NewsRepository;
import com.example.one_stop_network.search.dto.SearchHitView;
import com.example.one_stop_network.search.dto.SearchOptionsView;
import com.example.one_stop_network.search.dto.SearchPageView;
import com.example.one_stop_network.search.dto.SearchRequest;
import com.example.one_stop_network.search.enums.SearchSort;
import com.example.one_stop_network.search.repository.GlobalSearchRepository;
import com.example.one_stop_network.search.repository.SearchCriteria;
import com.example.one_stop_network.search.util.SearchHighlighter;
import com.example.one_stop_network.security.CurrentUser;
import com.example.one_stop_network.security.CurrentUserResolver;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * 全局搜索：跨栏目、跨历史公告的一次性关键词检索。
 *
 * 能力：
 * - 关键词对标题 / 摘要 / 正文 / 发文部门模糊匹配，多个词之间为「与」关系；
 * - 发布时间支持起止日期与快捷区间（近 7 天 / 近 30 天 / 自定义）；
 * - 发布栏目、发文部门（发布人快照）筛选；
 * - 公告状态仅后台管理端可用；
 * - 结果默认按发布时间倒序，可切正序或相关度；
 * - 结果受当前账号权限约束：管理员可见全部状态，登录用户可见「已发布 + 本人内容」，
 *   未登录仅已发布；标题/摘要中的命中词以片段形式返回，供前端高亮。
 */
@Service
public class GlobalSearchService {

    public static final String SCOPE_ADMIN_ALL = "ADMIN_ALL";
    public static final String SCOPE_VISIBLE_TO_ME = "VISIBLE_TO_ME";
    public static final String SCOPE_PUBLIC_ONLY = "PUBLIC_ONLY";

    private static final ZoneId ZONE = ZoneId.systemDefault();
    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 50;
    private static final List<Integer> PAGE_SIZES = List.of(10, 20, 50);

    private final GlobalSearchRepository searchRepository;
    private final NewsColumnRepository columnRepository;
    private final NewsRepository newsRepository;
    private final SearchHistoryService historyService;
    private final CurrentUserResolver currentUserResolver;

    public GlobalSearchService(GlobalSearchRepository searchRepository,
                               NewsColumnRepository columnRepository,
                               NewsRepository newsRepository,
                               SearchHistoryService historyService,
                               CurrentUserResolver currentUserResolver) {
        this.searchRepository = searchRepository;
        this.columnRepository = columnRepository;
        this.newsRepository = newsRepository;
        this.historyService = historyService;
        this.currentUserResolver = currentUserResolver;
    }

    @Transactional
    public SearchPageView search(SearchRequest req) {
        long started = System.nanoTime();

        List<String> terms = SearchHighlighter.tokenize(req.keyword());
        CurrentUser user = currentUserOrNull();
        boolean admin = user != null && user.hasRole(RoleType.ADMIN);

        // 可见范围：管理员全部；登录用户已发布 + 本人内容；未登录仅已发布
        Set<NewsStatus> visibleStatuses = admin
                ? EnumSet.allOf(NewsStatus.class)
                : EnumSet.of(NewsStatus.PUBLISHED);
        Long ownUserId = !admin && user != null ? user.id() : null;
        String scope = admin ? SCOPE_ADMIN_ALL : (user != null ? SCOPE_VISIBLE_TO_ME : SCOPE_PUBLIC_ONLY);

        // 快捷区间 → 起止日期（相对今天计算，历史回放时同样按当天计算）
        LocalDate fromDate = req.from();
        LocalDate toDate = req.to();
        String range = req.range() == null ? "" : req.range().trim();
        if ("7d".equals(range)) {
            fromDate = LocalDate.now(ZONE).minusDays(6);
            toDate = LocalDate.now(ZONE);
        } else if ("30d".equals(range)) {
            fromDate = LocalDate.now(ZONE).minusDays(29);
            toDate = LocalDate.now(ZONE);
        }
        if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
            throw BizException.badRequest("发布时间起始日期不能晚于截止日期");
        }

        Instant from = fromDate == null ? null : fromDate.atStartOfDay(ZONE).toInstant();
        Instant to = toDate == null ? null : toDate.atTime(LocalTime.MAX).withNano(0).atZone(ZONE).toInstant();

        int page = Math.max(req.page(), 0);
        int size = clampSize(req.size());
        SearchSort sort = SearchSort.from(req.sort());
        String publisher = blankToNull(req.publisher());
        NewsStatus requestedStatus = resolveStatus(req.status());

        NewsColumn column = null;
        if (req.columnId() != null) {
            column = columnRepository.findById(req.columnId())
                    .orElseThrow(() -> BizException.notFound("栏目"));
        }

        SearchCriteria criteria = new SearchCriteria(
                terms, from, to,
                column == null ? null : column.getId(),
                publisher, visibleStatuses, ownUserId, requestedStatus, sort, page, size);

        long total = searchRepository.count(criteria);
        List<News> rows = total == 0 ? List.of() : searchRepository.findPage(criteria);
        List<SearchHitView> items = rows.stream()
                .map(n -> SearchHitView.of(n, terms))
                .toList();

        // 只记录带关键词的检索；重复条件合并为一条，最多保留 10 条
        historyService.record(user, req, column == null ? null : column.getId(),
                column == null ? null : column.getName(), (int) total);

        long tookMs = Math.max(0, (System.nanoTime() - started) / 1_000_000);
        return SearchPageView.of(req.keyword(), terms, sort, scope, total, page, size, tookMs, items);
    }

    /** 筛选项：栏目、发文部门、状态（仅管理员）、排序方式、可选每页条数 */
    @Transactional(readOnly = true)
    public SearchOptionsView options() {
        CurrentUser user = currentUserOrNull();
        boolean admin = user != null && user.hasRole(RoleType.ADMIN);
        String scope = admin ? SCOPE_ADMIN_ALL : (user != null ? SCOPE_VISIBLE_TO_ME : SCOPE_PUBLIC_ONLY);

        List<SearchOptionsView.ColumnOption> columns = columnRepository
                .findByEnabledTrueOrderBySortOrderAsc().stream()
                .map(c -> new SearchOptionsView.ColumnOption(c.getId(), c.getName()))
                .toList();

        List<String> publishers = newsRepository.findDistinctPublisherNames(NewsStatus.PUBLISHED);

        List<SearchOptionsView.StatusOption> statuses = new ArrayList<>();
        if (admin) {
            for (NewsStatus s : NewsStatus.values()) {
                statuses.add(new SearchOptionsView.StatusOption(s.name(), s.getLabel()));
            }
        } else {
            statuses.add(new SearchOptionsView.StatusOption(NewsStatus.PUBLISHED.name(),
                    NewsStatus.PUBLISHED.getLabel()));
        }

        List<SearchOptionsView.SortOption> sorts = new ArrayList<>();
        for (SearchSort s : SearchSort.values()) {
            sorts.add(new SearchOptionsView.SortOption(s.getCode(), s.getLabel()));
        }

        return new SearchOptionsView(scope, columns, publishers, statuses, sorts, PAGE_SIZES);
    }

    private CurrentUser currentUserOrNull() {
        try {
            CurrentUser user = currentUserResolver.requireCurrentUser();
            // Spring Security 的匿名认证也会通过 isAuthenticated()，这里统一视为未登录
            if (user.account() == null
                    || "anonymousUser".equals(user.account())
                    || (user.authorities() != null && user.authorities().contains("ROLE_ANONYMOUS"))) {
                return null;
            }
            return user;
        } catch (BizException e) {
            return null;
        }
    }

    private int clampSize(int size) {
        if (size <= 0) {
            return DEFAULT_PAGE_SIZE;
        }
        return Math.min(size, MAX_PAGE_SIZE);
    }

    /** 状态参数：空表示不限；非法值返回 400 而不是 500 */
    private NewsStatus resolveStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return NewsStatus.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw BizException.badRequest("公告状态不合法：" + raw);
        }
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
