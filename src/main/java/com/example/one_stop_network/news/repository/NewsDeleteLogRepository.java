package com.example.one_stop_network.news.repository;

import com.example.one_stop_network.news.entity.NewsDeleteLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface NewsDeleteLogRepository extends JpaRepository<NewsDeleteLog, Long> {

    List<NewsDeleteLog> findByNewsId(Long newsId);
}
