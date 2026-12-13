package com.example.one_stop_network.news;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.news.dto.NewsColumnRequest;
import com.example.one_stop_network.news.dto.NewsColumnView;
import com.example.one_stop_network.news.entity.NewsColumn;
import com.example.one_stop_network.news.repository.NewsColumnRepository;
import com.example.one_stop_network.news.service.NewsColumnService;
import com.example.one_stop_network.security.CurrentUser;
import com.example.one_stop_network.security.CurrentUserResolver;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 固定栏目（builtin）保护：不可删除、不可改名，其余属性仍可维护。
 */
class NewsColumnServiceTest {

    private final NewsColumnRepository columnRepository = mock(NewsColumnRepository.class);
    private final CurrentUserResolver currentUserResolver = mock(CurrentUserResolver.class);

    private NewsColumnService service() {
        when(currentUserResolver.requireCurrentUser())
                .thenReturn(new CurrentUser(1L, "superadmin", "系统管理员", Set.of("ROLE_ADMIN")));
        when(columnRepository.save(any(NewsColumn.class))).thenAnswer(inv -> inv.getArgument(0));
        return new NewsColumnService(columnRepository, currentUserResolver);
    }

    private NewsColumn column(String name, boolean builtin) {
        NewsColumn c = new NewsColumn();
        c.setName(name);
        c.setDescription("原简介");
        c.setSortOrder(1);
        c.setEnabled(true);
        c.setBuiltin(builtin);
        return c;
    }

    @Test
    void builtinColumnCannotBeDeleted() {
        NewsColumn c = column("通知公告", true);
        when(columnRepository.findById(1L)).thenReturn(Optional.of(c));

        BizException ex = assertThrows(BizException.class, () -> service().delete(1L));

        assertEquals(403, ex.getCode());
        verify(columnRepository, never()).delete(any(NewsColumn.class));
    }

    @Test
    void builtinColumnCannotBeRenamed() {
        NewsColumn c = column("通知公告", true);
        when(columnRepository.findById(1L)).thenReturn(Optional.of(c));

        BizException ex = assertThrows(BizException.class,
                () -> service().update(1L, new NewsColumnRequest("教务处通知", null, null, null)));

        assertEquals(403, ex.getCode());
        assertEquals("通知公告", c.getName());
    }

    @Test
    void builtinColumnStillAllowsDescriptionSortAndToggle() {
        NewsColumn c = column("通知公告", true);
        when(columnRepository.findById(1L)).thenReturn(Optional.of(c));

        NewsColumnView view = service().update(1L,
                new NewsColumnRequest(null, "新的简介", 9, false));

        assertEquals("新的简介", view.description());
        assertEquals(9, view.sortOrder());
        assertEquals(false, view.enabled());
        assertTrue(view.builtin());
    }

    @Test
    void customColumnCanBeRenamedAndDeleted() {
        NewsColumn c = column("临时栏目", false);
        when(columnRepository.findById(2L)).thenReturn(Optional.of(c));

        NewsColumnView view = service().update(2L,
                new NewsColumnRequest("临时栏目改名", null, null, null));
        assertEquals("临时栏目改名", view.name());

        service().delete(2L);
        verify(columnRepository).delete(c);
    }
}
