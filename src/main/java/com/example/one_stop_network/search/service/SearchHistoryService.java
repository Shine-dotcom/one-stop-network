package com.example.one_stop_network.search.service;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.search.dto.SearchHistoryView;
import com.example.one_stop_network.search.dto.SearchRequest;
import com.example.one_stop_network.search.entity.SearchHistory;
import com.example.one_stop_network.search.repository.SearchHistoryRepository;
import com.example.one_stop_network.security.CurrentUser;
import com.example.one_stop_network.security.CurrentUserResolver;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * 最近检索历史（按账号隔离，最多保留 {@value #MAX_HISTORY} 条）：
 * - 同一账号、同一组条件只保留一条，再次检索时刷新时间与结果数；
 * - 只记录带关键词的检索（纯筛选不计入），避免历史被浏览行为刷满；
 * - 支持一键清空与单条删除。
 */
@Service
public class SearchHistoryService {

    /** 每账号保留的历史条数 */
    static final int MAX_HISTORY = 10;

    private final SearchHistoryRepository historyRepository;
    private final CurrentUserResolver currentUserResolver;

    public SearchHistoryService(SearchHistoryRepository historyRepository,
                                CurrentUserResolver currentUserResolver) {
        this.historyRepository = historyRepository;
        this.currentUserResolver = currentUserResolver;
    }

    @Transactional
    public void record(CurrentUser user, SearchRequest req, Long columnId, String columnName, int resultCount) {
        if (user == null || user.id() == null) {
            return;
        }
        String keyword = req.keyword() == null ? "" : req.keyword().trim();
        if (keyword.isEmpty()) {
            return;
        }
        String range = blankToNull(req.range());
        String fromDate = req.from() == null ? null : req.from().toString();
        String toDate = req.to() == null ? null : req.to().toString();
        String publisher = blankToNull(req.publisher());
        String status = req.status() == null || req.status().isBlank()
                ? null : req.status().trim().toUpperCase();
        String sort = blankToNull(req.sort());
        Integer pageSize = req.size();

        String filtersKey = buildKey(keyword, range, fromDate, toDate, columnId, publisher, status, sort);

        historyRepository.deleteByUserIdAndFiltersKey(user.id(), filtersKey);

        SearchHistory h = new SearchHistory();
        h.setUserId(user.id());
        h.setAccount(user.account());
        h.setKeyword(keyword.length() > 200 ? keyword.substring(0, 200) : keyword);
        h.setFiltersKey(filtersKey);
        h.setRange(range);
        h.setFromDate(fromDate);
        h.setToDate(toDate);
        h.setColumnId(columnId);
        h.setColumnName(columnName);
        h.setPublisher(publisher);
        h.setStatus(status);
        h.setSort(sort);
        h.setPageSize(pageSize);
        h.setResultCount(resultCount);
        h.setSearchedAt(Instant.now());
        historyRepository.save(h);

        prune(user.id());
    }

    @Transactional(readOnly = true)
    public List<SearchHistoryView> list() {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        return historyRepository.findTop50ByUserIdOrderBySearchedAtDesc(user.id()).stream()
                .limit(MAX_HISTORY)
                .map(SearchHistoryView::from)
                .toList();
    }

    @Transactional
    public void deleteOne(Long id) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        SearchHistory h = historyRepository.findById(id)
                .orElseThrow(() -> BizException.notFound("检索历史"));
        if (!user.id().equals(h.getUserId())) {
            throw BizException.forbidden("只能删除自己的检索历史");
        }
        historyRepository.delete(h);
    }

    @Transactional
    public void clear() {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        historyRepository.deleteByUserId(user.id());
    }

    private void prune(Long userId) {
        List<SearchHistory> all = historyRepository.findTop50ByUserIdOrderBySearchedAtDesc(userId);
        if (all.size() > MAX_HISTORY) {
            historyRepository.deleteAll(all.subList(MAX_HISTORY, all.size()));
        }
    }

    private String buildKey(String keyword, String range, String fromDate, String toDate,
                            Long columnId, String publisher, String status, String sort) {
        String key = String.join("|",
                keyword.toLowerCase(),
                nullToEmpty(range),
                nullToEmpty(fromDate),
                nullToEmpty(toDate),
                columnId == null ? "" : columnId.toString(),
                nullToEmpty(publisher),
                nullToEmpty(status),
                nullToEmpty(sort));
        return key.length() > 400 ? key.substring(0, 400) : key;
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
