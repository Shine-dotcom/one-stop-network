package com.example.one_stop_network.news.repository;

import com.example.one_stop_network.news.entity.NewsReviewRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface NewsReviewRecordRepository extends JpaRepository<NewsReviewRecord, Long> {

    /** 一条新闻的完整审核轨迹，按时间正序（从最低级到最高级） */
    List<NewsReviewRecord> findByNewsIdOrderByCreatedAtAsc(Long newsId);

    /** 删除新闻前清理审核明细（外键约束），流转/删除日志仍保留 */
    void deleteByNewsId(Long newsId);
}
