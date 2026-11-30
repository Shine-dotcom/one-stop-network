package com.example.one_stop_network.evaluation.material;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WatermarkStyleServiceTest {
    private final WatermarkStyleRepository repository = mock(WatermarkStyleRepository.class);
    private final EvaluationAccess access = mock(EvaluationAccess.class);
    private final WatermarkStyleService service = new WatermarkStyleService(repository, access,
            mock(com.example.one_stop_network.evaluation.audit.EvaluationAuditService.class));

    @Test
    void rejectsIllegalStyleValues() {
        when(access.current()).thenReturn(null);
        when(repository.findById(WatermarkStyle.SINGLETON_ID)).thenReturn(Optional.of(new WatermarkStyle()));
        assertThrows(BizException.class, () -> service.update(new WatermarkStyleService.Input(
                "TILE", 80, 28, -30, "#C81E1E", 48, "")));
        assertThrows(BizException.class, () -> service.update(new WatermarkStyleService.Input(
                "TILE", 18, 28, -30, "red", 48, "")));
        assertThrows(BizException.class, () -> service.update(new WatermarkStyleService.Input(
                "DIAGONAL", 18, 28, -30, "#C81E1E", 48, "")));
        verify(repository, never()).save(any());
    }

    @Test
    void persistsNormalizedStyle() {
        when(access.current()).thenReturn(new com.example.one_stop_network.security.CurrentUser(
                1L, "admin", "辅导员", java.util.Set.of("ROLE_ADMIN")));
        when(repository.findById(WatermarkStyle.SINGLETON_ID)).thenReturn(Optional.of(new WatermarkStyle()));
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        var saved = service.update(new WatermarkStyleService.Input(
                "bottom_right", 25, 30, 0, "#336699", 60, " 仅供本学年综测审核使用 "));
        assertEquals("BOTTOM_RIGHT", saved.getPosition());
        assertEquals(25, saved.getOpacity());
        assertEquals("#336699", saved.getColor());
        assertEquals("仅供本学年综测审核使用", saved.getExtraText());
        assertNotNull(saved.getUpdatedAt());
    }
}
