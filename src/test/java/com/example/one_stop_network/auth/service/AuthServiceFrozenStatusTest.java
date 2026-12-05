package com.example.one_stop_network.auth.service;

import com.example.one_stop_network.auth.dto.AuthUserView;
import com.example.one_stop_network.auth.dto.LoginRequest;
import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.evaluation.domain.EvaluationStudent;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuthServiceFrozenStatusTest {

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test void loginStillSucceedsButCarriesFrozenStatusAndMessage() {
        var users = mock(UserRepository.class);
        var students = mock(EvaluationStudentRepository.class);
        var encoder = mock(PasswordEncoder.class);
        var service = new AuthService(users, students, encoder, mock(HttpSessionSecurityContextRepository.class),
                mock(LoginAttemptService.class));

        var user = new User();
        user.setUsername("student");
        user.setPassword("hash");
        user.setDisplayName("林小满");
        user.setAuthorities("ROLE_STUDENT");
        user.setEnabled(true);
        when(users.findByUsername("student")).thenReturn(Optional.of(user));
        when(encoder.matches("123456", "hash")).thenReturn(true);

        var student = new EvaluationStudent();
        student.setUserId(1L);
        student.setGraduatedFrozen(true);
        student.setFrozenAt(Instant.now().minusSeconds(60));
        student.setFrozenReason("2026 届毕业");
        when(students.findByUserId(user.getId())).thenReturn(Optional.of(student));

        AuthUserView view = service.login(new LoginRequest("student", "123456"),
                mock(HttpServletRequest.class), mock(HttpServletResponse.class));

        // 冻结账号仍可登录查看历史，但登录响应必须携带冻结标识与提示，供前端立即禁用申报入口。
        assertTrue(view.frozen());
        assertEquals("FROZEN", view.accountStatus());
        assertEquals("账号已冻结，无法申报", view.frozenMessage());
        assertEquals("2026 届毕业", view.frozenReason());
        assertNotNull(view.frozenAt());
    }

    @Test void activeStudentHasNoFrozenNotice() {
        var users = mock(UserRepository.class);
        var students = mock(EvaluationStudentRepository.class);
        var encoder = mock(PasswordEncoder.class);
        var service = new AuthService(users, students, encoder, mock(HttpSessionSecurityContextRepository.class),
                mock(LoginAttemptService.class));

        var user = new User();
        user.setUsername("student");
        user.setPassword("hash");
        user.setDisplayName("林小满");
        user.setAuthorities("ROLE_STUDENT");
        user.setEnabled(true);
        when(users.findByUsername("student")).thenReturn(Optional.of(user));
        when(encoder.matches("123456", "hash")).thenReturn(true);
        when(students.findByUserId(user.getId())).thenReturn(Optional.empty());

        AuthUserView view = service.login(new LoginRequest("student", "123456"),
                mock(HttpServletRequest.class), mock(HttpServletResponse.class));

        assertFalse(view.frozen());
        assertEquals("ACTIVE", view.accountStatus());
        assertNull(view.frozenMessage());
    }
}
