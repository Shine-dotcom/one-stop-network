package com.example.one_stop_network.news.repository;

import com.example.one_stop_network.news.entity.NewsColumn;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface NewsColumnRepository extends JpaRepository<NewsColumn, Long> {

    Optional<NewsColumn> findByName(String name);

    /** 前台栏目导航：仅启用，按排序权重排序 */
    List<NewsColumn> findByEnabledTrueOrderBySortOrderAsc();
}
