package com.example.one_stop_network.search.repository;

import com.example.one_stop_network.search.entity.SearchHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SearchHistoryRepository extends JpaRepository<SearchHistory, Long> {

    /** 最近检索历史（按时间倒序，服务层再裁剪到 N 条） */
    List<SearchHistory> findTop50ByUserIdOrderBySearchedAtDesc(Long userId);

    /** 同一账号 + 同一组条件的历史全部清理（去重合并用） */
    void deleteByUserIdAndFiltersKey(Long userId, String filtersKey);

    void deleteByUserId(Long userId);
}
