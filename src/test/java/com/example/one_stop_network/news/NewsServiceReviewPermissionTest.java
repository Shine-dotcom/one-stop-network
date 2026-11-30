package com.example.one_stop_network.news;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.news.dto.NewsReviewRequest;
import com.example.one_stop_network.news.dto.NewsView;
import com.example.one_stop_network.news.entity.News;
import com.example.one_stop_network.news.entity.NewsColumn;
import com.example.one_stop_network.news.entity.NewsReviewRecord;
import com.example.one_stop_network.news.enums.NewsStatus;
import com.example.one_stop_network.news.enums.ReviewAction;
import com.example.one_stop_network.news.enums.ReviewLevel;
import com.example.one_stop_network.news.repository.NewsColumnRepository;
import com.example.one_stop_network.news.repository.NewsDeleteLogRepository;
import com.example.one_stop_network.news.repository.NewsRepository;
import com.example.one_stop_network.news.repository.NewsReviewRecordRepository;
import com.example.one_stop_network.news.repository.NewsTransitionLogRepository;
import com.example.one_stop_network.news.service.NewsService;
import com.example.one_stop_network.news.file.NewsFileService;
import com.example.one_stop_network.security.CurrentUser;
import com.example.one_stop_network.security.CurrentUserResolver;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 审核权限：超级管理员可审核任意人的新闻（包括自己），普通审核人仍受自审与级别角色限制。
 */
class NewsServiceReviewPermissionTest {

    private final NewsRepository newsRepository = mock(NewsRepository.class);
    private final NewsColumnRepository columnRepository = mock(NewsColumnRepository.class);
    private final NewsReviewRecordRepository reviewRecordRepository = mock(NewsReviewRecordRepository.class);
    private final NewsDeleteLogRepository deleteLogRepository = mock(NewsDeleteLogRepository.class);
    private final NewsTransitionLogRepository transitionLogRepository = mock(NewsTransitionLogRepository.class);
    private final CurrentUserResolver currentUserResolver = mock(CurrentUserResolver.class);

    private NewsService service() {
        when(newsRepository.save(any(News.class))).thenAnswer(inv -> inv.getArgument(0));
        when(reviewRecordRepository.save(any(NewsReviewRecord.class))).thenAnswer(inv -> inv.getArgument(0));
        return new NewsService(newsRepository, columnRepository, reviewRecordRepository,
                deleteLogRepository, transitionLogRepository, currentUserResolver,
                mock(NewsFileService.class), 4, 0.9);
    }

    @Test
    void superAdminCanApproveOwnNewsAndCrossLevelRole() {
        News n = pendingNews(7L, "系统管理员", ReviewLevel.LEVEL3_STUDENT);
        when(newsRepository.findDetailById(1L)).thenReturn(n);
        CurrentUser superAdmin = user(7L, "系统管理员", "ROLE_SUPER_ADMIN");
        when(currentUserResolver.requireCurrentUser()).thenReturn(superAdmin);

        NewsView view = service().review(1L, new NewsReviewRequest(ReviewAction.APPROVE, "同意"));

        assertEquals(NewsStatus.PENDING_REVIEW, n.getStatus());
        assertEquals(ReviewLevel.LEVEL2_TEACHER, n.getCurrentReviewLevel());
        assertTrue(view.canReview());
        verify(reviewRecordRepository).save(any(NewsReviewRecord.class));
    }

    @Test
    void superAdminCanClaimOwnNewsWithoutLevelRole() {
        News n = pendingNews(7L, "系统管理员", ReviewLevel.LEVEL1_SCHOOL_LEADER);
        when(newsRepository.findDetailById(1L)).thenReturn(n);
        when(currentUserResolver.requireCurrentUser())
                .thenReturn(user(7L, "系统管理员", "ROLE_SUPER_ADMIN"));

        NewsView view = service().claim(1L);

        assertEquals(NewsStatus.IN_REVIEW, n.getStatus());
        assertEquals(7L, n.getClaimedById());
        assertTrue(view.canReview());
    }

    @Test
    void superAdminPendingListCoversAllLevels() {
        News ownLevel1 = pendingNews(7L, "系统管理员", ReviewLevel.LEVEL1_SCHOOL_LEADER);
        when(newsRepository.findByCurrentReviewLevelInAndStatusInOrderBySubmittedAtAsc(
                anyCollection(), anyCollection())).thenReturn(List.of(ownLevel1));
        when(currentUserResolver.requireCurrentUser())
                .thenReturn(user(7L, "系统管理员", "ROLE_SUPER_ADMIN"));

        List<NewsView> pending = service().listPendingForCurrentReviewer();

        assertEquals(1, pending.size());
        assertTrue(pending.get(0).canReview());
        verify(newsRepository).findByCurrentReviewLevelInAndStatusInOrderBySubmittedAtAsc(
                org.mockito.ArgumentMatchers.argThat(levels ->
                        levels.containsAll(List.of(ReviewLevel.values()))),
                anyCollection());
    }

    @Test
    void normalReviewerStillCannotReviewOwnNews() {
        News n = pendingNews(8L, "张老师", ReviewLevel.LEVEL2_TEACHER);
        when(newsRepository.findDetailById(1L)).thenReturn(n);
        when(currentUserResolver.requireCurrentUser())
                .thenReturn(user(8L, "张老师", "ROLE_TEACHER"));

        assertThrows(BizException.class,
                () -> service().review(1L, new NewsReviewRequest(ReviewAction.APPROVE, "同意")));
    }

    @Test
    void normalReviewerCannotReviewAnotherLevel() {
        News n = pendingNews(8L, "张老师", ReviewLevel.LEVEL1_SCHOOL_LEADER);
        when(newsRepository.findDetailById(1L)).thenReturn(n);
        when(currentUserResolver.requireCurrentUser())
                .thenReturn(user(8L, "张老师", "ROLE_TEACHER"));

        assertThrows(BizException.class, () -> service().claim(1L));
    }

    private static CurrentUser user(Long id, String name, String... authorities) {
        return new CurrentUser(id, "u" + id, name, Set.of(authorities));
    }

    private static News pendingNews(Long authorId, String authorName, ReviewLevel level) {
        NewsColumn column = new NewsColumn();
        column.setName("校园新闻");

        News n = new News();
        n.setTitle("测试新闻");
        n.setContent("正文");
        n.setColumn(column);
        n.setStatus(NewsStatus.PENDING_REVIEW);
        n.setCurrentReviewLevel(level);
        n.setAuthorId(authorId);
        n.setAuthorName(authorName);
        n.setVersion(1);
        n.setEverRejected(false);
        n.setRejectCount(0);
        assertNotNull(n.getColumn());
        return n;
    }
}
