package com.example.one_stop_network.news.file;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface NewsFileRepository extends JpaRepository<NewsFile, Long> {

    List<NewsFile> findByNewsIdOrderByIdAsc(Long newsId);

    List<NewsFile> findByIdIn(List<Long> ids);

    void deleteByNewsId(Long newsId);
}
