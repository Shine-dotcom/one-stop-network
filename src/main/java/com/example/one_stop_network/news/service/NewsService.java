package com.example.one_stop_network.news.service;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.common.text.HtmlSanitizer;
import com.example.one_stop_network.news.dto.DeleteLogView;
import com.example.one_stop_network.news.dto.NewsCreateRequest;
import com.example.one_stop_network.news.dto.NewsReviewRequest;
import com.example.one_stop_network.news.dto.NewsUpdateRequest;
import com.example.one_stop_network.news.dto.NewsView;
import com.example.one_stop_network.news.dto.ReviewRecordView;
import com.example.one_stop_network.news.dto.TransitionLogView;
import com.example.one_stop_network.news.entity.News;
import com.example.one_stop_network.news.entity.NewsColumn;
import com.example.one_stop_network.news.entity.NewsDeleteLog;
import com.example.one_stop_network.news.entity.NewsReviewRecord;
import com.example.one_stop_network.news.entity.NewsTransitionLog;
import com.example.one_stop_network.news.enums.NewsStatus;
import com.example.one_stop_network.news.enums.ReviewAction;
import com.example.one_stop_network.news.enums.ReviewLevel;
import com.example.one_stop_network.news.enums.RoleType;
import com.example.one_stop_network.news.enums.TransitionAction;
import com.example.one_stop_network.news.file.NewsFileService;
import com.example.one_stop_network.news.repository.NewsColumnRepository;
import com.example.one_stop_network.news.repository.NewsDeleteLogRepository;
import com.example.one_stop_network.news.repository.NewsRepository;
import com.example.one_stop_network.news.repository.NewsReviewRecordRepository;
import com.example.one_stop_network.news.repository.NewsTransitionLogRepository;
import com.example.one_stop_network.security.CurrentUser;
import com.example.one_stop_network.security.CurrentUserResolver;
import jakarta.persistence.criteria.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * 新闻服务（模块二核心）。
 *
 * 对外：新闻只有「草稿 / 已发布」两种状态（NewsView.displayStatus）。
 * 内部：保留三级逐级审核工作流（第三级学生会/班委 → 第二级普通老师 → 第一级校领导），
 * 审核通过后由管理员发布。
 *
 * 硬性规则：
 * - 已发布新闻所有内容字段锁定，后端拒绝修改；不可撤回发布；
 *   调整内容唯一途径：删除原新闻 → 重新发布一条新新闻（新 ID，不关联旧记录）。
 * - 删除权限：已发布新闻仅管理员可删；普通作者只能删自己的草稿。
 * - 删除原因必填；删除日志独立持久化、只增不改不删，记录删除人账号与姓名快照、
 *   删除时间（服务器本地时间，精确到秒）。
 * - 发布时快照发布人姓名；展示固定携带发布人姓名与发布时间。
 * - 审核规则：普通审核人只能在当前级别审核他人新闻；超级管理员可审核任意作者的新闻
 *   （包括自己提交的），且不受当前级别所需角色限制，但仍需按级别逐级流转。
 */
@Service
public class NewsService {

    private static final Logger log = LoggerFactory.getLogger(NewsService.class);

    private final NewsRepository newsRepository;
    private final NewsColumnRepository columnRepository;
    private final NewsReviewRecordRepository reviewRecordRepository;
    private final NewsDeleteLogRepository deleteLogRepository;
    private final NewsTransitionLogRepository transitionLogRepository;
    private final CurrentUserResolver currentUserResolver;
    private final NewsFileService newsFileService;

    private final long reviewTimeoutDays;
    private final double similarityThreshold;

    public NewsService(NewsRepository newsRepository,
                       NewsColumnRepository columnRepository,
                       NewsReviewRecordRepository reviewRecordRepository,
                       NewsDeleteLogRepository deleteLogRepository,
                       NewsTransitionLogRepository transitionLogRepository,
                       CurrentUserResolver currentUserResolver,
                       NewsFileService newsFileService,
                       @Value("${app.news.review-timeout-days:4}") long reviewTimeoutDays,
                       @Value("${app.news.similarity-threshold:0.9}") double similarityThreshold) {
        this.newsRepository = newsRepository;
        this.columnRepository = columnRepository;
        this.reviewRecordRepository = reviewRecordRepository;
        this.deleteLogRepository = deleteLogRepository;
        this.transitionLogRepository = transitionLogRepository;
        this.currentUserResolver = currentUserResolver;
        this.newsFileService = newsFileService;
        this.reviewTimeoutDays = reviewTimeoutDays;
        this.similarityThreshold = similarityThreshold;
    }

    // ===============================================================
    // 查询
    // ===============================================================

    /** 前台检索：按栏目分页浏览已发布新闻（4.1 依靠栏目检索，不使用标签） */
    @Transactional(readOnly = true)
    public Page<NewsView> listPublishedByColumn(Long columnId, int page, int size) {
        return newsRepository.findByColumnAndStatus(columnId, NewsStatus.PUBLISHED, pageOf(page, size))
                .map(NewsView::from);
    }

    /** 新闻详情：已发布对外可见；其余仅登录用户可看（并给出可编辑/可删除标记） */
    @Transactional(readOnly = true)
    public NewsView detail(Long id) {
        News n = findDetail(id);
        if (n.getStatus() != NewsStatus.PUBLISHED) {
            currentUserResolver.requireCurrentUser();
        }
        CurrentUser user = currentUserOrNull();
        return viewFor(n, user);
    }

    /** 编辑端：我的新闻（对外按草稿/已发布展示，内部状态供操作判断） */
    @Transactional(readOnly = true)
    public Page<NewsView> listMine(NewsStatus status, int page, int size) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        Specification<News> spec = (root, query, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            if (user.id() != null) {
                ps.add(cb.equal(root.get("authorId"), user.id()));
            } else {
                ps.add(cb.equal(root.get("authorName"), user.name()));
            }
            if (status != null) {
                ps.add(cb.equal(root.get("status"), status));
            }
            return cb.and(ps.toArray(new Predicate[0]));
        };
        return newsRepository.findAll(spec, pageOf(page, size))
                .map(n -> viewFor(n, user));
    }

    /**
     * 审核人待办：只显示我当前可审核级别下“排队”与“在审”的新闻（多角色时可审多个级别）。
     * 超级管理员可审核任意级别，因此可看到全部级别的待办（含自己提交的新闻）。
     */
    @Transactional(readOnly = true)
    public List<NewsView> listPendingForCurrentReviewer() {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        List<ReviewLevel> levels;
        if (isSuperAdmin(user)) {
            levels = Arrays.asList(ReviewLevel.values());
        } else {
            levels = Arrays.stream(ReviewLevel.values())
                    .filter(level -> user.hasRole(level.requiredRole()))
                    .toList();
            if (levels.isEmpty()) {
                throw BizException.forbidden("您没有审核角色（学生会/班委、普通老师、校领导）");
            }
        }
        return newsRepository.findByCurrentReviewLevelInAndStatusInOrderBySubmittedAtAsc(
                        levels, Set.of(NewsStatus.PENDING_REVIEW, NewsStatus.IN_REVIEW))
                .stream()
                .map(n -> viewFor(n, user))
                .toList();
    }

    /** 管理端：按状态/提交人/时间/是否被打回过/关键字筛选 */
    @Transactional(readOnly = true)
    public Page<NewsView> searchForAdmin(NewsStatus status, Long authorId, Boolean everRejected,
                                         Instant from, Instant to, String keyword,
                                         int page, int size) {
        CurrentUser admin = requireAdmin();
        Specification<News> spec = (root, query, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            if (status != null) {
                ps.add(cb.equal(root.get("status"), status));
            }
            if (authorId != null) {
                ps.add(cb.equal(root.get("authorId"), authorId));
            }
            if (everRejected != null) {
                ps.add(cb.equal(root.get("everRejected"), everRejected));
            }
            if (from != null) {
                ps.add(cb.greaterThanOrEqualTo(root.get("createdAt"), from));
            }
            if (to != null) {
                ps.add(cb.lessThanOrEqualTo(root.get("createdAt"), to));
            }
            if (keyword != null && !keyword.isBlank()) {
                String like = "%" + keyword.trim() + "%";
                ps.add(cb.or(cb.like(root.get("title"), like), cb.like(root.get("content"), like)));
            }
            return cb.and(ps.toArray(new Predicate[0]));
        };
        Pageable pageable = PageRequest.of(Math.max(page, 0), clamp(size),
                Sort.by(Sort.Direction.DESC, "updatedAt"));
        return newsRepository.findAll(spec, pageable).map(n -> viewFor(n, admin));
    }

    /** 一条新闻的逐级审核轨迹：仅作者、审核类角色或管理员可看 */
    @Transactional(readOnly = true)
    public List<ReviewRecordView> listReviewRecords(Long newsId) {
        requireNewsTrailViewer(newsId);
        return reviewRecordRepository.findByNewsIdOrderByCreatedAtAsc(newsId)
                .stream().map(ReviewRecordView::from).toList();
    }

    /** 单条新闻流转审计：同上 */
    @Transactional(readOnly = true)
    public List<TransitionLogView> listHistory(Long newsId) {
        requireNewsTrailViewer(newsId);
        return transitionLogRepository.findByNewsIdOrderByCreatedAtAsc(newsId)
                .stream().map(TransitionLogView::from).toList();
    }

    /**
     * 审核轨迹/流转日志的可见范围：作者本人、管理员/超管、具备审核职责的角色（老师、校领导）。
     * 之前这里完全没有校验，任何登录学生都能读任意草稿的驳回理由与审核人姓名。
     */
    private void requireNewsTrailViewer(Long newsId) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        if (user.hasRole(RoleType.ADMIN) || user.hasRole(RoleType.SUPER_ADMIN)
                || user.hasRole(RoleType.TEACHER) || user.hasRole(RoleType.SCHOOL_LEADER)) {
            return;
        }
        News news = newsRepository.findById(newsId).orElseThrow(() -> BizException.notFound("新闻"));
        if (!isAuthor(user, news)) {
            throw BizException.forbidden("仅作者或审核人员可查看该新闻的审核轨迹");
        }
    }

    /** 删除日志（管理员可查；日志只读） */
    @Transactional(readOnly = true)
    public List<DeleteLogView> listDeleteLogs() {
        requireAdmin();
        return deleteLogRepository.findAll().stream().map(DeleteLogView::from).toList();
    }

    // ===============================================================
    // 编辑：草稿 / 修改 / 提交 / 撤回
    // ===============================================================

    /** 新建草稿（任何登录用户），作者=创建人 */
    @Transactional
    public NewsView createDraft(NewsCreateRequest req) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        NewsColumn column = requireColumn(req.columnId());

        News n = new News();
        n.setTitle(requireText(req.title(), "标题"));
        n.setSummary(req.summary());
        // 正文是唯一用 v-html 渲染的字段，必须在这里做白名单清洗（见 HtmlSanitizer）
        n.setContent(HtmlSanitizer.sanitize(req.content()));
        n.setCoverImageUrl(req.coverImageUrl());
        n.setImageUrls(req.imageUrls());
        n.setColumn(column);
        n.setStatus(NewsStatus.DRAFT);
        n.setAuthorId(user.id());
        n.setAuthorName(user.name());
        News saved = newsRepository.save(n);
        newsFileService.bindFiles(saved.getId(), req.fileIds(), saved.getContent(), saved.getCoverImageUrl());

        logTransition(saved, TransitionAction.CREATE, null, NewsStatus.DRAFT, user, null);
        return viewFor(saved, user);
    }

    /**
     * 修改内容：仅草稿/被打回。
     * 已发布状态全部字段锁定，直接拒绝（前端按钮应为置灰/隐藏，后端同步校验）。
     */
    @Transactional
    public NewsView updateDraft(Long id, NewsUpdateRequest req) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        News n = findDetail(id);
        requireAuthorOrAdmin(user, n);

        if (n.getStatus() == NewsStatus.PUBLISHED) {
            throw BizException.forbidden("已发布新闻不可编辑；如需调整请删除后重新发布新新闻");
        }
        if (n.getStatus().isInReviewQueue()) {
            throw BizException.badRequest("审核中内容已锁定，如需修改请先撤回");
        }
        if (!n.getStatus().isEditable()) {
            throw BizException.badRequest("当前状态不可修改：" + n.getStatus().getLabel());
        }

        String beforeTitle = n.getTitle();
        String beforeContent = n.getContent();
        NewsStatus from = n.getStatus();

        if (req.title() != null) {
            n.setTitle(requireText(req.title(), "标题"));
        }
        if (req.summary() != null) {
            n.setSummary(req.summary());
        }
        if (req.content() != null) {
            // 与新建同一条清洗规则，避免“新建时干净、编辑时注入”
            n.setContent(HtmlSanitizer.sanitize(req.content()));
        }
        if (req.coverImageUrl() != null) {
            n.setCoverImageUrl(req.coverImageUrl());
        }
        if (req.imageUrls() != null) {
            n.setImageUrls(req.imageUrls());
        }
        if (req.columnId() != null) {
            n.setColumn(requireColumn(req.columnId()));
        }
        News saved = newsRepository.save(n);
        newsFileService.bindFiles(saved.getId(), req.fileIds(), saved.getContent(), saved.getCoverImageUrl());
        logTransition(saved, TransitionAction.EDIT, from, from, user, null,
                beforeTitle, beforeContent);
        return viewFor(saved, user);
    }

    /**
     * 提交审核：草稿/被打回 → 待审核，回到最低级（第三级）从头逐级审核。
     * 进入队列前做相似度校验（≥90% 重复内容不允许进入两个待审核）。
     */
    @Transactional
    public NewsView submitForReview(Long id) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        News n = findDetail(id);
        requireAuthorOrAdmin(user, n);

        if (!n.getStatus().isEditable()) {
            throw BizException.badRequest("仅草稿或被打回的新闻可提交审核，当前状态：" + n.getStatus().getLabel());
        }
        checkDuplicateInQueue(n);

        NewsStatus from = n.getStatus();
        n.setStatus(NewsStatus.PENDING_REVIEW);
        n.setCurrentReviewLevel(ReviewLevel.bottom());
        n.setVersion(n.getVersion() + 1);
        n.setSubmittedAt(Instant.now());
        n.setReviewDeadline(deadline());
        clearClaim(n);
        News saved = newsRepository.save(n);
        logTransition(saved, TransitionAction.SUBMIT, from, NewsStatus.PENDING_REVIEW, user, null);
        return viewFor(saved, user);
    }

    /** 撤回：提交后、审核人处理前（排队或已认领未处理）可撤回为草稿 */
    @Transactional
    public NewsView withdraw(Long id) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        News n = findDetail(id);
        requireAuthorOrAdmin(user, n);

        if (!n.getStatus().isInReviewQueue()) {
            throw BizException.badRequest("当前状态不可撤回：" + n.getStatus().getLabel());
        }
        NewsStatus from = n.getStatus();
        n.setStatus(NewsStatus.DRAFT);
        n.setCurrentReviewLevel(null);
        n.setSubmittedAt(null);
        n.setReviewDeadline(null);
        clearClaim(n);
        News saved = newsRepository.save(n);
        logTransition(saved, TransitionAction.WITHDRAW, from, NewsStatus.DRAFT, user, null);
        return viewFor(saved, user);
    }

    // ===============================================================
    // 审核（第三级 → 第二级 → 第一级，逐级向上）
    // ===============================================================

    /** 认领：待审核 → 审核中，区分“排队等”与“正在看”，并暴露审核截止时间 */
    @Transactional
    public NewsView claim(Long id) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        News n = findDetail(id);

        if (n.getStatus() != NewsStatus.PENDING_REVIEW) {
            throw BizException.badRequest("仅待审核新闻可认领，当前状态：" + n.getStatus().getLabel());
        }
        requireNotSelf(user, n);
        ReviewLevel level = requireLevel(n);
        requireLevelRole(user, level);
        if (n.getClaimedAt() != null && !isClaimedBy(user, n)) {
            throw BizException.badRequest("该新闻已被其他审核人认领：" + n.getClaimedByName());
        }
        n.setStatus(NewsStatus.IN_REVIEW);
        n.setClaimedById(user.id());
        n.setClaimedByName(user.name());
        n.setClaimedAt(Instant.now());
        News saved = newsRepository.save(n);
        logTransition(saved, TransitionAction.CLAIM, NewsStatus.PENDING_REVIEW, NewsStatus.IN_REVIEW, user, null);
        return viewFor(saved, user);
    }

    /**
     * 审核通过/驳回：
     * - 普通审核人必须是当前级别对应角色，且不能审核自己提交的新闻；
     * - 超级管理员可审核任意作者的新闻（包括自己提交的），并可跨级别角色审核；
     * - 驳回意见必填；
     * - 通过后进入上一级，最高级通过后为“已通过（待发布）”；
     * - 驳回后状态为“被打回”，保留意见，不回落草稿。
     */
    @Transactional
    public NewsView review(Long id, NewsReviewRequest req) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        if (req == null || req.action() == null) {
            throw BizException.badRequest("缺少审核动作（APPROVE/REJECT）");
        }
        News n = findDetail(id);
        if (!n.getStatus().isInReviewQueue()) {
            throw BizException.badRequest("该新闻当前不在审核流程中，状态：" + n.getStatus().getLabel());
        }
        requireNotSelf(user, n);
        ReviewLevel level = requireLevel(n);
        requireLevelRole(user, level);
        if (n.getClaimedAt() != null && !isClaimedBy(user, n)) {
            throw BizException.badRequest("该新闻已被其他审核人认领：" + n.getClaimedByName());
        }
        if (req.action() == ReviewAction.REJECT && (req.comment() == null || req.comment().isBlank())) {
            throw BizException.badRequest("驳回意见必填，不能为空");
        }

        NewsStatus from = n.getStatus();
        NewsReviewRecord record = new NewsReviewRecord();
        record.setNews(n);
        record.setLevel(level);
        record.setVersion(n.getVersion());
        record.setReviewerId(user.id());
        record.setReviewerName(user.name());
        record.setAction(req.action());
        record.setComment(req.comment());
        reviewRecordRepository.save(record);

        if (req.action() == ReviewAction.REJECT) {
            n.setStatus(NewsStatus.REJECTED);
            n.setEverRejected(true);
            n.setRejectCount(n.getRejectCount() + 1);
            n.setLastRejectComment(req.comment());
            n.setCurrentReviewLevel(null);
            n.setReviewDeadline(null);
            clearClaim(n);
            News saved = newsRepository.save(n);
            logTransition(saved, TransitionAction.REJECT, from, NewsStatus.REJECTED, user, req.comment());
            return viewFor(saved, user);
        }

        ReviewLevel next = level.nextUp();
        if (next == null) {
            n.setStatus(NewsStatus.APPROVED);
            n.setCurrentReviewLevel(null);
            n.setReviewDeadline(null);
            clearClaim(n);
            News saved = newsRepository.save(n);
            logTransition(saved, TransitionAction.APPROVED_ALL, from, NewsStatus.APPROVED, user, req.comment());
            return viewFor(saved, user);
        }
        n.setStatus(NewsStatus.PENDING_REVIEW);
        n.setCurrentReviewLevel(next);
        n.setReviewDeadline(deadline());
        clearClaim(n);
        News saved = newsRepository.save(n);
        logTransition(saved, TransitionAction.APPROVE_LEVEL, from, NewsStatus.PENDING_REVIEW, user, req.comment());
        return viewFor(saved, user);
    }

    // ===============================================================
    // 发布 / 删除（管理员）
    // ===============================================================

    /** 发布：仅管理员；须“已通过”。发布即锁定，并快照发布人姓名与发布时间（4.1/3.2） */
    @Transactional
    public NewsView publish(Long id) {
        CurrentUser admin = requireAdmin();
        News n = findDetail(id);
        if (n.getStatus() != NewsStatus.APPROVED) {
            throw BizException.badRequest("仅已通过审核的新闻可发布，当前状态：" + n.getStatus().getLabel());
        }
        n.setStatus(NewsStatus.PUBLISHED);
        n.setPublisherId(admin.id());
        n.setPublisherName(admin.name());
        n.setPublishTime(Instant.now());
        News saved = newsRepository.save(n);
        logTransition(saved, TransitionAction.PUBLISH, NewsStatus.APPROVED, NewsStatus.PUBLISHED, admin, null);
        return viewFor(saved, admin);
    }

    /**
     * 删除：
     * - 已发布新闻仅管理员可删（作者不可删已发布内容，只能走管理员删除后重发）；
     * - 普通作者只能删除自己的草稿（含被打回）；
     * - 删除原因必填；
     * - 写独立删除日志（删除人账号/姓名快照、删除时间秒级、原因），日志不随新闻删除。
     */
    @Transactional
    public void delete(Long id, String reason) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        if (reason == null || reason.isBlank()) {
            throw BizException.badRequest("删除原因必填");
        }
        News n = findDetail(id);

        if (n.getStatus() == NewsStatus.PUBLISHED) {
            if (!user.hasRole(RoleType.ADMIN)) {
                throw BizException.forbidden("已发布新闻仅管理员可删除");
            }
        } else {
            requireAuthorOrAdmin(user, n);
        }

        NewsDeleteLog logEntry = new NewsDeleteLog();
        logEntry.setNewsId(n.getId());
        logEntry.setNewsTitle(n.getTitle());
        logEntry.setDeletedById(user.id());
        logEntry.setDeletedByAccount(user.account());
        logEntry.setDeletedByName(user.name());
        logEntry.setDeletedAt(LocalDateTime.now().withNano(0));
        logEntry.setReason(reason.trim());
        deleteLogRepository.save(logEntry);

        logTransition(n, TransitionAction.DELETE, n.getStatus(), null, user, reason.trim());
        // 审核明细有外键约束，先清理；流转日志与删除日志独立保留
        reviewRecordRepository.deleteByNewsId(n.getId());
        newsFileService.deleteByNewsId(n.getId());
        newsRepository.delete(n);
    }

    // ===============================================================
    // 定时任务支持（4 天未审核自动打回）
    // ===============================================================

    /** 超时未审核的新闻 ID 列表 */
    @Transactional(readOnly = true)
    public List<Long> listExpiredReviewIds() {
        return newsRepository.findByStatusInAndReviewDeadlineBefore(
                        Set.of(NewsStatus.PENDING_REVIEW, NewsStatus.IN_REVIEW), Instant.now())
                .stream().map(News::getId).toList();
    }

    /** 单条超时自动打回：状态置为“被打回”，意见为系统提示 */
    @Transactional
    public void autoRejectOne(Long id) {
        News n = newsRepository.findDetailById(id);
        if (n == null || !n.getStatus().isInReviewQueue()) {
            return;
        }
        if (n.getReviewDeadline() == null || n.getReviewDeadline().isAfter(Instant.now())) {
            return;
        }
        ReviewLevel level = n.getCurrentReviewLevel();
        String comment = "超过 " + reviewTimeoutDays + " 天未审核，系统自动打回";

        if (level != null) {
            NewsReviewRecord record = new NewsReviewRecord();
            record.setNews(n);
            record.setLevel(level);
            record.setVersion(n.getVersion());
            record.setReviewerId(0L);
            record.setReviewerName("系统");
            record.setAction(ReviewAction.REJECT);
            record.setComment(comment);
            reviewRecordRepository.save(record);
        }

        NewsStatus from = n.getStatus();
        n.setStatus(NewsStatus.REJECTED);
        n.setEverRejected(true);
        n.setRejectCount(n.getRejectCount() + 1);
        n.setLastRejectComment(comment);
        n.setCurrentReviewLevel(null);
        n.setReviewDeadline(null);
        clearClaim(n);
        News saved = newsRepository.save(n);
        logTransition(saved, TransitionAction.AUTO_REJECT, from, NewsStatus.REJECTED, null, comment);
        log.warn("新闻 {} 超过 {} 天未审核，已自动打回", id, reviewTimeoutDays);
    }

    // ===============================================================
    // 视图与内部工具
    // ===============================================================

    /** 构造视图：计算可编辑/可删除/可撤回标记，驱动前端按钮（置灰或隐藏） */
    private NewsView viewFor(News n, CurrentUser user) {
        boolean admin = user != null && user.hasRole(RoleType.ADMIN);
        boolean author = user != null && isAuthor(user, n);
        boolean editable = n.getStatus().isEditable() && (author || admin);
        boolean deletable;
        if (n.getStatus() == NewsStatus.PUBLISHED) {
            deletable = admin;
        } else {
            deletable = author || admin;
        }
        boolean canWithdraw = n.getStatus().isInReviewQueue() && (author || admin);
        return NewsView.of(n, editable, deletable, canWithdraw, canReview(user, n),
                newsFileService.listByNewsId(n.getId()));
    }

    /**
     * 当前用户能否对该新闻执行审核动作（认领/通过/驳回）：
     * - 仅审核队列中的新闻；
     * - 超级管理员可审核任意作者（含本人），且不受级别角色限制；
     * - 普通审核人须具备当前级别角色、不能审核自己的新闻，且不能操作已被他人认领的新闻。
     */
    private boolean canReview(CurrentUser user, News n) {
        if (user == null || !n.getStatus().isInReviewQueue() || n.getCurrentReviewLevel() == null) {
            return false;
        }
        if (n.getClaimedAt() != null && !isClaimedBy(user, n)) {
            return false;
        }
        if (isSuperAdmin(user)) {
            return true;
        }
        return !isAuthor(user, n) && user.hasRole(n.getCurrentReviewLevel().requiredRole());
    }

    private News findDetail(Long id) {
        News n = newsRepository.findDetailById(id);
        if (n == null) {
            throw BizException.notFound("新闻");
        }
        return n;
    }

    private NewsColumn requireColumn(Long columnId) {
        if (columnId == null) {
            throw BizException.badRequest("必须选择栏目");
        }
        return columnRepository.findById(columnId)
                .orElseThrow(() -> BizException.notFound("栏目"));
    }

    private String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw BizException.badRequest(field + "不能为空");
        }
        return value.trim();
    }

    private CurrentUser requireAdmin() {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        if (!user.hasRole(RoleType.ADMIN)) {
            throw BizException.forbidden("仅管理员可执行该操作");
        }
        return user;
    }

    private CurrentUser currentUserOrNull() {
        try {
            return currentUserResolver.requireCurrentUser();
        } catch (BizException e) {
            return null;
        }
    }

    private void requireAuthorOrAdmin(CurrentUser user, News n) {
        if (!isAuthor(user, n) && !user.hasRole(RoleType.ADMIN)) {
            throw BizException.forbidden("仅作者本人或管理员可执行该操作");
        }
    }

    private boolean isAuthor(CurrentUser user, News n) {
        if (user.id() != null) {
            return user.id().equals(n.getAuthorId());
        }
        return user.name() != null && user.name().equals(n.getAuthorName());
    }

    /** 不能自己审自己；超级管理员例外，可审核自己提交的新闻 */
    private void requireNotSelf(CurrentUser user, News n) {
        if (isSuperAdmin(user)) {
            return;
        }
        if (isAuthor(user, n)) {
            throw BizException.forbidden("不能审核自己提交的新闻");
        }
    }

    /** 超级管理员可跨级别审核，不受当前级别所需角色限制 */
    private void requireLevelRole(CurrentUser user, ReviewLevel level) {
        if (isSuperAdmin(user)) {
            return;
        }
        if (!user.hasRole(level.requiredRole())) {
            throw BizException.forbidden("当前级别【" + level.getLabel() + "】需要对应角色审核，您无权在此级别操作");
        }
    }

    private boolean isSuperAdmin(CurrentUser user) {
        return user != null && user.hasRole(RoleType.SUPER_ADMIN);
    }

    private ReviewLevel requireLevel(News n) {
        if (n.getCurrentReviewLevel() == null) {
            throw BizException.badRequest("该新闻没有待处理的审核级别");
        }
        return n.getCurrentReviewLevel();
    }

    private boolean isClaimedBy(CurrentUser user, News n) {
        if (n.getClaimedById() == null) {
            return false;
        }
        if (user.id() != null) {
            return user.id().equals(n.getClaimedById());
        }
        return user.name() != null && user.name().equals(n.getClaimedByName());
    }

    private void clearClaim(News n) {
        n.setClaimedById(null);
        n.setClaimedByName(null);
        n.setClaimedAt(null);
    }

    private Instant deadline() {
        return Instant.now().plus(reviewTimeoutDays, ChronoUnit.DAYS);
    }

    private ReviewLevel resolveReviewerLevel(CurrentUser user) {
        if (user.hasRole(RoleType.STUDENT)) {
            return ReviewLevel.LEVEL3_STUDENT;
        }
        if (user.hasRole(RoleType.TEACHER)) {
            return ReviewLevel.LEVEL2_TEACHER;
        }
        if (user.hasRole(RoleType.SCHOOL_LEADER)) {
            return ReviewLevel.LEVEL1_SCHOOL_LEADER;
        }
        throw BizException.forbidden("您没有审核角色（学生会/班委、普通老师、校领导）");
    }

    private Pageable pageOf(int page, int size) {
        return PageRequest.of(Math.max(page, 0), clamp(size));
    }

    private int clamp(int size) {
        return Math.min(Math.max(size, 1), 100);
    }

    /** 相似度校验：与审核队列（待审核/审核中）中的内容比对，≥阈值不允许提交 */
    private void checkDuplicateInQueue(News n) {
        String candidate = buildComparableText(n.getTitle(), n.getContent());
        if (candidate.isBlank()) {
            return;
        }
        List<News> queue = newsRepository.findByStatusIn(
                Set.of(NewsStatus.PENDING_REVIEW, NewsStatus.IN_REVIEW));
        for (News other : queue) {
            if (other.getId().equals(n.getId())) {
                continue;
            }
            double ratio = NewsSimilarity.similarity(candidate,
                    buildComparableText(other.getTitle(), other.getContent()));
            if (ratio >= similarityThreshold) {
                throw BizException.badRequest(String.format(
                        "内容与待审核新闻《%s》相似度 %.0f%%，超过 %.0f%% 限制，请勿重复提交",
                        other.getTitle(), ratio * 100, similarityThreshold * 100));
            }
        }
    }

    private String buildComparableText(String title, String content) {
        String c = content == null ? "" : content;
        return c.isBlank() ? (title == null ? "" : title) : c;
    }

    private void logTransition(News n, TransitionAction action, NewsStatus from, NewsStatus to,
                               CurrentUser actor, String comment) {
        logTransition(n, action, from, to, actor, comment, null, null);
    }

    /**
     * 写流转审计：before/after 为操作前/后的内容快照（可为空）。
     * actor 为 null 表示系统自动操作。
     */
    private void logTransition(News n, TransitionAction action, NewsStatus from, NewsStatus to,
                               CurrentUser actor, String comment,
                               String beforeTitle, String beforeContent) {
        NewsTransitionLog entry = new NewsTransitionLog();
        entry.setNewsId(n.getId());
        entry.setVersion(n.getVersion());
        entry.setAction(action);
        entry.setFromStatus(from);
        entry.setToStatus(to);
        if (actor != null) {
            entry.setActorId(actor.id());
            entry.setActorName(actor.name());
            entry.setActorRole(resolveActorRole(actor));
        } else {
            entry.setActorId(0L);
            entry.setActorName("系统");
            entry.setActorRole("SYSTEM");
        }
        entry.setComment(comment);
        entry.setBeforeTitle(beforeTitle);
        entry.setBeforeContent(beforeContent);
        entry.setAfterTitle(n.getTitle());
        entry.setAfterContent(n.getContent());
        transitionLogRepository.save(entry);
    }

    private String resolveActorRole(CurrentUser user) {
        for (RoleType role : RoleType.values()) {
            if (user.hasRole(role)) {
                return role.authority();
            }
        }
        return "ROLE_USER";
    }
}
