package com.example.one_stop_network.news.controller;

import com.example.one_stop_network.news.dto.NewsColumnRequest;
import com.example.one_stop_network.news.dto.NewsColumnView;
import com.example.one_stop_network.news.service.NewsColumnService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 栏目接口：前台读取栏目导航；管理员维护栏目。
 * 4.1：新闻依靠栏目实现检索，不使用标签。
 */
@RestController
@RequestMapping("/api/columns")
public class NewsColumnController {

    private final NewsColumnService columnService;

    public NewsColumnController(NewsColumnService columnService) {
        this.columnService = columnService;
    }

    /** 前台栏目导航（仅启用） */
    @GetMapping
    public List<NewsColumnView> listEnabled() {
        return columnService.listEnabled();
    }

    /** 管理端栏目列表（含停用） */
    @GetMapping("/admin")
    public List<NewsColumnView> listAll() {
        return columnService.listAll();
    }

    /** 新建栏目（管理员） */
    @PostMapping
    public NewsColumnView create(@RequestBody NewsColumnRequest req) {
        return columnService.create(req);
    }

    /** 修改栏目（管理员） */
    @PutMapping("/{id}")
    public NewsColumnView update(@PathVariable Long id, @RequestBody NewsColumnRequest req) {
        return columnService.update(id, req);
    }

    /** 删除栏目（管理员） */
    @DeleteMapping("/{id}")
    public void delete(@PathVariable Long id) {
        columnService.delete(id);
    }
}
