package com.example.one_stop_network.search.controller;

import com.example.one_stop_network.search.dto.SearchHistoryView;
import com.example.one_stop_network.search.dto.SearchOptionsView;
import com.example.one_stop_network.search.dto.SearchPageView;
import com.example.one_stop_network.search.dto.SearchRequest;
import com.example.one_stop_network.search.service.GlobalSearchService;
import com.example.one_stop_network.search.service.SearchHistoryService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 全局搜索接口。
 *
 * 公开接口（未登录可用）：检索与筛选项（结果自动收敛为已发布内容）；
 * 需登录：最近检索历史（按账号隔离）。
 */
@RestController
@RequestMapping("/api/search")
public class GlobalSearchController {

    private final GlobalSearchService searchService;
    private final SearchHistoryService historyService;

    public GlobalSearchController(GlobalSearchService searchService,
                                  SearchHistoryService historyService) {
        this.searchService = searchService;
        this.historyService = historyService;
    }

    /**
     * 全局检索。
     *
     * @param keyword   关键词，空格分隔多词为「与」关系
     * @param range     快捷区间：7d / 30d / custom
     * @param from      起始日期 yyyy-MM-dd（含）
     * @param to        截止日期 yyyy-MM-dd（含）
     * @param columnId  栏目
     * @param publisher 发文部门 / 来源
     * @param status    公告状态（后台管理端）
     * @param sort      publish_desc（默认）/ publish_asc / relevance
     * @param page      页码，从 0 开始
     * @param size      每页条数（默认 20，上限 50）
     */
    @GetMapping
    public SearchPageView search(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String range,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long columnId,
            @RequestParam(required = false) String publisher,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "publish_desc") String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return searchService.search(new SearchRequest(
                keyword, range, from, to, columnId, publisher, status, sort, page, size));
    }

    /** 筛选项：栏目、发文部门、公告状态（仅管理员）、排序方式、每页条数 */
    @GetMapping("/options")
    public SearchOptionsView options() {
        return searchService.options();
    }

    /** 最近检索历史（需登录，最多 10 条，按时间倒序） */
    @GetMapping("/history")
    public List<SearchHistoryView> history() {
        return historyService.list();
    }

    /** 清空检索历史 */
    @DeleteMapping("/history")
    public void clearHistory() {
        historyService.clear();
    }

    /** 删除单条检索历史 */
    @DeleteMapping("/history/{id}")
    public void deleteHistory(@PathVariable Long id) {
        historyService.deleteOne(id);
    }
}
