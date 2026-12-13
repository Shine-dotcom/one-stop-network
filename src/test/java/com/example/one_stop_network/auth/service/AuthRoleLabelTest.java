package com.example.one_stop_network.auth.service;

import com.example.one_stop_network.auth.dto.AuthUserView;
import com.example.one_stop_network.auth.dto.LoginRequest;
import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 当前用户角色标签：普通学生默认显示“普通学生”，不能被翻译成新闻审核第三级的“学生会/班委”。
 */
class AuthRoleLabelTest {

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private static AuthUserView loginAs(String authorities) {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        User user = new User();
        user.setUsername("2026000001");
        user.setDisplayName("董云帆");
        user.setPassword("hash");
        user.setAuthorities(authorities);
        user.setEnabled(true);
        when(users.findByUsername("2026000001")).thenReturn(Optional.of(user));
        when(encoder.matches("123456", "hash")).thenReturn(true);

        AuthService service = new AuthService(users, mock(EvaluationStudentRepository.class), encoder,
                mock(HttpSessionSecurityContextRepository.class), mock(LoginAttemptService.class));
        return service.login(new LoginRequest("2026000001", "123456"),
                mock(HttpServletRequest.class), mock(HttpServletResponse.class));
    }

    @Test
    void plainStudentShowsOrdinaryStudentOnly() {
        assertEquals(List.of("普通学生"), loginAs("ROLE_STUDENT").roleLabels());
    }

    @Test
    void higherStudentLevelsReplaceOrdinaryLabel() {
        assertEquals(List.of("班委"), loginAs("ROLE_CLASS_COMMITTEE,ROLE_STUDENT").roleLabels());
        assertEquals(List.of("院学生会"), loginAs("ROLE_STUDENT,ROLE_STUDENT_UNION").roleLabels());
        assertEquals(List.of("校学生会"),
                loginAs("ROLE_SCHOOL_UNION,ROLE_STUDENT_UNION,ROLE_STUDENT").roleLabels());
    }

    @Test
    void staffRolesStayVisibleAndSuppressStudentLabel() {
        assertEquals(List.of("超级管理员", "管理员", "校领导", "普通老师"),
                loginAs("ROLE_SUPER_ADMIN,ROLE_ADMIN,ROLE_STUDENT,ROLE_TEACHER,ROLE_SCHOOL_LEADER")
                        .roleLabels());
        assertEquals(List.of("普通老师"), loginAs("ROLE_TEACHER,ROLE_STUDENT").roleLabels());
    }

    @Test
    void unknownAuthorityFallsBackToRawString() {
        assertEquals(List.of("ROLE_CUSTOM"), loginAs("ROLE_CUSTOM").roleLabels());
    }
}
