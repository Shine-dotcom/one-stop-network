package com.example.one_stop_network.news.service;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.news.dto.NewsColumnRequest;
import com.example.one_stop_network.news.dto.NewsColumnView;
import com.example.one_stop_network.news.entity.NewsColumn;
import com.example.one_stop_network.news.enums.RoleType;
import com.example.one_stop_network.news.repository.NewsColumnRepository;
import com.example.one_stop_network.security.CurrentUser;
import com.example.one_stop_network.security.CurrentUserResolver;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 栏目服务：栏目是新闻的唯一检索维度（不使用标签），由管理员维护。
 */
@Service
public class NewsColumnService {

    private final NewsColumnRepository columnRepository;
    private final CurrentUserResolver currentUserResolver;

    public NewsColumnService(NewsColumnRepository columnRepository,
                             CurrentUserResolver currentUserResolver) {
        this.columnRepository = columnRepository;
        this.currentUserResolver = currentUserResolver;
    }

    /** 前台栏目导航（仅启用） */
    @Transactional(readOnly = true)
    public List<NewsColumnView> listEnabled() {
        return columnRepository.findByEnabledTrueOrderBySortOrderAsc()
                .stream().map(NewsColumnView::from).toList();
    }

    /** 管理端栏目列表（含停用）：仅管理员，避免登录用户看到隐藏栏目 */
    @Transactional(readOnly = true)
    public List<NewsColumnView> listAll() {
        requireAdmin();
        return columnRepository.findAll().stream().map(NewsColumnView::from).toList();
    }

    @Transactional
    public NewsColumnView create(NewsColumnRequest req) {
        requireAdmin();
        NewsColumn c = new NewsColumn();
        apply(c, req);
        return NewsColumnView.from(columnRepository.save(c));
    }

    @Transactional
    public NewsColumnView update(Long id, NewsColumnRequest req) {
        requireAdmin();
        NewsColumn c = columnRepository.findById(id)
                .orElseThrow(() -> BizException.notFound("栏目"));
        if (Boolean.TRUE.equals(c.getBuiltin()) && isRename(c, req)) {
            throw BizException.forbidden("固定栏目不可改名；如需新分类请新建栏目");
        }
        apply(c, req);
        return NewsColumnView.from(columnRepository.save(c));
    }

    @Transactional
    public void delete(Long id) {
        requireAdmin();
        NewsColumn c = columnRepository.findById(id)
                .orElseThrow(() -> BizException.notFound("栏目"));
        if (Boolean.TRUE.equals(c.getBuiltin())) {
            throw BizException.forbidden("固定栏目不可删除；如不想展示请停用");
        }
        // TODO：栏目下存在新闻时禁止删除或要求先迁移（与产品确认后补实现）
        columnRepository.delete(c);
    }

    /** 请求里带了名称且与当前名称不同，才算改名 */
    private boolean isRename(NewsColumn c, NewsColumnRequest req) {
        return req.name() != null && !req.name().isBlank() && !req.name().trim().equals(c.getName());
    }

    private void apply(NewsColumn c, NewsColumnRequest req) {
        if (req.name() != null && !req.name().isBlank()) {
            c.setName(req.name().trim());
        }
        if (req.description() != null) {
            c.setDescription(req.description());
        }
        if (req.sortOrder() != null) {
            c.setSortOrder(req.sortOrder());
        }
        if (req.enabled() != null) {
            c.setEnabled(req.enabled());
        }
    }

    private void requireAdmin() {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        if (!user.hasRole(RoleType.ADMIN)) {
            throw BizException.forbidden("仅管理员可维护栏目");
        }
    }
}
