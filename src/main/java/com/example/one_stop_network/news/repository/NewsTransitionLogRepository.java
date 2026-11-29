package com.example.one_stop_network.news.repository;

import com.example.one_stop_network.news.entity.NewsTransitionLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface NewsTransitionLogRepository extends JpaRepository<NewsTransitionLog, Long> {

    /** 一条新闻的完整流转轨迹，按时间正序 */
    List<NewsTransitionLog> findByNewsIdOrderByCreatedAtAsc(Long newsId);
}
