package com.example.one_stop_network.auth.service;

import com.example.one_stop_network.auth.dto.AuthUserView;
import com.example.one_stop_network.auth.dto.ChangePasswordRequest;
import com.example.one_stop_network.auth.dto.LoginRequest;
import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 初始密码与强制改密：导入账号登录携带标记，改密校验规则与清零标记。 */
class AuthPasswordChangeTest {

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private static User user(boolean mustChange) {
        User user = new User();
        user.setUsername("2026000001");
        user.setPassword("hash-old");
        user.setDisplayName("张三");
        user.setAuthorities("ROLE_STUDENT");
        user.setEnabled(true);
        user.setMustChangePassword(mustChange);
        return user;
    }

    private static AuthService service(UserRepository users, PasswordEncoder encoder) {
        return new AuthService(users, mock(EvaluationStudentRepository.class), encoder,
                mock(HttpSessionSecurityContextRepository.class), mock(LoginAttemptService.class));
    }

    private static Authentication auth(String account) {
        return UsernamePasswordAuthenticationToken.authenticated(account, null, List.of());
    }

    @Test void importedAccountLoginCarriesMustChangePasswordFlag() {
        var users = mock(UserRepository.class);
        var encoder = mock(PasswordEncoder.class);
        var user = user(true);
        when(users.findByUsername("2026000001")).thenReturn(Optional.of(user));
        when(encoder.matches("123456", "hash-old")).thenReturn(true);

        AuthUserView view = service(users, encoder).login(new LoginRequest("2026000001", "123456"),
                mock(HttpServletRequest.class), mock(HttpServletResponse.class));

        assertTrue(view.mustChangePassword());
        assertEquals("2026000001", view.username());
    }

    @Test void changePasswordClearsFlagAndStoresNewHash() {
        var users = mock(UserRepository.class);
        var encoder = mock(PasswordEncoder.class);
        var user = user(true);
        when(users.findByUsername("2026000001")).thenReturn(Optional.of(user));
        when(encoder.matches("123456", "hash-old")).thenReturn(true);
        when(encoder.encode("newPass#2026")).thenReturn("hash-new");

        AuthUserView view = service(users, encoder)
                .changePassword(auth("2026000001"), new ChangePasswordRequest("123456", "newPass#2026"));

        assertFalse(view.mustChangePassword());
        assertEquals("hash-new", user.getPassword());
        assertFalse(user.getMustChangePassword());
        assertNotNull(user.getPasswordChangedAt());
        verify(users).save(user);
    }

    @Test void rejectsWrongOldPasswordWeakPasswordOrSameAsAccount() {
        var users = mock(UserRepository.class);
        var encoder = mock(PasswordEncoder.class);
        var user = user(true);
        when(users.findByUsername("2026000001")).thenReturn(Optional.of(user));
        when(encoder.matches("wrong", "hash-old")).thenReturn(false);
        when(encoder.matches("123456", "hash-old")).thenReturn(true);
        var service = service(users, encoder);

        var wrongOld = assertThrows(BizException.class, () -> service.changePassword(
                auth("2026000001"), new ChangePasswordRequest("wrong", "abcdef1")));
        assertTrue(wrongOld.getMessage().contains("原密码不正确"), wrongOld.getMessage());

        var tooShort = assertThrows(BizException.class, () -> service.changePassword(
                auth("2026000001"), new ChangePasswordRequest("123456", "123")));
        assertTrue(tooShort.getMessage().contains("8~32 位"), tooShort.getMessage());

        var same = assertThrows(BizException.class, () -> service.changePassword(
                auth("2026000001"), new ChangePasswordRequest("123456", "123456")));
        assertTrue(same.getMessage().contains("不能与原密码相同"), same.getMessage());

        var asAccount = assertThrows(BizException.class, () -> service.changePassword(
                auth("2026000001"), new ChangePasswordRequest("123456", "2026000001")));
        assertTrue(asAccount.getMessage().contains("不能与账号"), asAccount.getMessage());
        verify(users, never()).save(any());
    }

    @Test void resetToInitialPasswordSetsFlagAndHash() {
        var users = mock(UserRepository.class);
        var encoder = mock(PasswordEncoder.class);
        var user = user(false);
        when(encoder.encode("123456")).thenReturn("hash-init");
        when(users.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        new AuthService(users, mock(EvaluationStudentRepository.class), encoder,
                mock(HttpSessionSecurityContextRepository.class), mock(LoginAttemptService.class))
                .resetToInitialPassword(user, "123456");

        assertEquals("hash-init", user.getPassword());
        assertTrue(user.getMustChangePassword());
    }
}
