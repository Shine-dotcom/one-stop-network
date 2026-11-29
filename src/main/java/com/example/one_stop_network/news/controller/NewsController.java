package com.example.one_stop_network.news.controller;

import com.example.one_stop_network.news.dto.DeleteLogView;
import com.example.one_stop_network.news.dto.NewsCreateRequest;
import com.example.one_stop_network.news.dto.NewsReviewRequest;
import com.example.one_stop_network.news.dto.NewsUpdateRequest;
import com.example.one_stop_network.news.dto.NewsView;
import com.example.one_stop_network.news.dto.ReviewRecordView;
import com.example.one_stop_network.news.dto.TransitionLogView;
import com.example.one_stop_network.news.enums.NewsStatus;
import com.example.one_stop_network.news.service.NewsService;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/**
 * 新闻接口（模块二）。
 *
 * 对外：新闻只呈现「草稿/已发布」两态（NewsView.displayStatus）；
 * 内部：保留三级逐级审核（第三级学生会/班委 → 第二级普通老师 → 第一级校领导）。
 * 已发布内容全部锁定不可编辑；调整内容唯一途径为删除后重新发布新新闻。
 */
@RestController
@RequestMapping("/api/news")
public class NewsController {

    private final NewsService newsService;

    public NewsController(NewsService newsService) {
        this.newsService = newsService;
    }

    // ---------------- 前台 ----------------

    /** 前台检索：按栏目分页浏览已发布新闻（4.1 依靠栏目检索） */
    @GetMapping
    public Page<NewsView> listPublished(@RequestParam Long columnId,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "10") int size) {
        return newsService.listPublishedByColumn(columnId, page, size);
    }

    /** 新闻详情（发布人姓名 + 完整发布时间，含展示格式字段） */
    @GetMapping("/{id}")
    public NewsView detail(@PathVariable Long id) {
        return newsService.detail(id);
    }

    // ---------------- 编辑端 ----------------

    /** 我的新闻（对外两态展示，按内部状态筛选可选） */
    @GetMapping("/my")
    public Page<NewsView> myNews(@RequestParam(required = false) NewsStatus status,
                                 @RequestParam(defaultValue = "0") int page,
                                 @RequestParam(defaultValue = "20") int size) {
        return newsService.listMine(status, page, size);
    }

    /** 新建草稿（含摘要、封面图、配图、栏目） */
    @PostMapping
    public NewsView create(@RequestBody NewsCreateRequest req) {
        return newsService.createDraft(req);
    }

    /** 编辑（仅草稿/被打回；已发布全部字段锁定，前端按钮置灰并同步后端拒绝） */
    @PutMapping("/{id}")
    public NewsView update(@PathVariable Long id, @RequestBody NewsUpdateRequest req) {
        return newsService.updateDraft(id, req);
    }

    /** 提交审核（相似度 ≥90% 拦截；版本+1，从第三级起逐级审核） */
    @PostMapping("/{id}/submit")
    public NewsView submit(@PathVariable Long id) {
        return newsService.submitForReview(id);
    }

    /** 撤回审核（审核人处理前）→ 草稿 */
    @PostMapping("/{id}/withdraw")
    public NewsView withdraw(@PathVariable Long id) {
        return newsService.withdraw(id);
    }

    // ---------------- 审核端 ----------------

    /** 我的审核待办（当前级别：排队 + 在审） */
    @GetMapping("/review/pending")
    public List<NewsView> myPendingReviews() {
        return newsService.listPendingForCurrentReviewer();
    }

    /** 认领审核：待审核 → 审核中 */
    @PostMapping("/{id}/claim")
    public NewsView claim(@PathVariable Long id) {
        return newsService.claim(id);
    }

    /** 审核：通过（进入上一级 / 已通过待发布）或驳回（意见必填，状态=被打回） */
    @PostMapping("/{id}/review")
    public NewsView review(@PathVariable Long id, @RequestBody NewsReviewRequest req) {
        return newsService.review(id, req);
    }

    /** 逐级审核轨迹 */
    @GetMapping("/{id}/reviews")
    public List<ReviewRecordView> reviewRecords(@PathVariable Long id) {
        return newsService.listReviewRecords(id);
    }

    /** 单条新闻流转审计（含版本号、意见、前后快照） */
    @GetMapping("/{id}/history")
    public List<TransitionLogView> history(@PathVariable Long id) {
        return newsService.listHistory(id);
    }

    // ---------------- 管理端（仅管理员） ----------------

    /** 管理端列表：按状态、提交人、时间、是否被打回过、关键字筛选 */
    @GetMapping("/admin")
    public Page<NewsView> listForAdmin(@RequestParam(required = false) NewsStatus status,
                                       @RequestParam(required = false) Long authorId,
                                       @RequestParam(required = false) Boolean everRejected,
                                       @RequestParam(required = false) Instant from,
                                       @RequestParam(required = false) Instant to,
                                       @RequestParam(required = false) String keyword,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        return newsService.searchForAdmin(status, authorId, everRejected, from, to, keyword, page, size);
    }

    /** 发布（仅管理员；发布即锁定，快照发布人姓名与发布时间） */
    @PostMapping("/{id}/publish")
    public NewsView publish(@PathVariable Long id) {
        return newsService.publish(id);
    }

    /**
     * 删除（原因必填）：
     * - 已发布新闻仅管理员可删（前端需二次确认：删除后不可恢复，仅留日志）；
     * - 普通作者只能删除自己的草稿；
     * - 写入独立、不可篡改的删除日志。
     */
    @DeleteMapping("/{id}")
    public void delete(@PathVariable Long id, @RequestParam String reason) {
        newsService.delete(id, reason);
    }

    /** 删除日志（管理员可查；日志只读，不随新闻删除） */
    @GetMapping("/admin/delete-logs")
    public List<DeleteLogView> deleteLogs() {
        return newsService.listDeleteLogs();
    }
}
