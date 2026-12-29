package com.coursenest.auth;

import com.coursenest.user.entity.User;
import com.coursenest.user.mapper.UserMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminAccountInitializerTest {

    private final UserMapper userMapper = mock(UserMapper.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);

    @Test
    void doesNothingWhenAdminIsNotConfigured() {
        AdminAccountInitializer initializer =
                new AdminAccountInitializer(userMapper, passwordEncoder, "", "");

        assertDoesNotThrow(() -> initializer.run(null));

        verify(userMapper, never()).selectOne(any());
        verify(userMapper, never()).insert(any(User.class));
    }

    @Test
    void createsAdminWhenAccountDoesNotExist() {
        when(passwordEncoder.encode("strong-password")).thenReturn("encoded-password");
        AdminAccountInitializer initializer =
                new AdminAccountInitializer(userMapper, passwordEncoder, "admin", "strong-password");

        initializer.run(null);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(captor.capture());
        User admin = captor.getValue();
        assertEquals("admin", admin.getUsername());
        assertEquals("encoded-password", admin.getPasswordHash());
        assertEquals("ADMIN", admin.getGlobalRole());
        assertEquals("ACTIVE", admin.getStatus());
    }

    @Test
    void leavesExistingAdminUnchanged() {
        User existing = new User();
        existing.setUsername("admin");
        existing.setGlobalRole("ADMIN");
        when(userMapper.selectOne(any())).thenReturn(existing);
        AdminAccountInitializer initializer =
                new AdminAccountInitializer(userMapper, passwordEncoder, "admin", "strong-password");

        initializer.run(null);

        verify(userMapper, never()).insert(any(User.class));
        verify(passwordEncoder, never()).encode(any());
    }

    @Test
    void rejectsPartialConfiguration() {
        AdminAccountInitializer initializer =
                new AdminAccountInitializer(userMapper, passwordEncoder, "admin", "");

        assertThrows(IllegalStateException.class, () -> initializer.run(null));
    }

    @Test
    void rejectsInvalidCredentials() {
        AdminAccountInitializer shortPassword =
                new AdminAccountInitializer(userMapper, passwordEncoder, "admin", "short");
        AdminAccountInitializer shortUsername =
                new AdminAccountInitializer(userMapper, passwordEncoder, "ab", "strong-password");

        assertThrows(IllegalStateException.class, () -> shortPassword.run(null));
        assertThrows(IllegalStateException.class, () -> shortUsername.run(null));
        verify(userMapper, never()).selectOne(any());
    }
}
