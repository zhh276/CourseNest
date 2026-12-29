package com.coursenest.auth;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.coursenest.auth.dto.CurrentUserResponse;
import com.coursenest.auth.dto.LoginRequest;
import com.coursenest.auth.dto.RegisterRequest;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.user.entity.User;
import com.coursenest.user.mapper.UserMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository securityContextRepository;
    private final SessionAuthenticationStrategy sessionAuthenticationStrategy;

    public AuthService(
            UserMapper userMapper,
            PasswordEncoder passwordEncoder,
            AuthenticationManager authenticationManager,
            SecurityContextRepository securityContextRepository,
            SessionAuthenticationStrategy sessionAuthenticationStrategy
    ) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.securityContextRepository = securityContextRepository;
        this.sessionAuthenticationStrategy = sessionAuthenticationStrategy;
    }

    @Transactional
    public CurrentUserResponse register(RegisterRequest request) {
        if (!request.password().equals(request.confirmPassword())) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "两次输入的密码不一致"
            );
        }

        String username = request.username().trim();
        Long existingUsers = userMapper.selectCount(
                Wrappers.<User>lambdaQuery().eq(User::getUsername, username)
        );
        if (existingUsers > 0) {
            throw usernameUnavailable();
        }

        User user = new User();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setGlobalRole("STUDENT");
        user.setStatus("ACTIVE");

        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException exception) {
            throw usernameUnavailable();
        }

        return toResponse(user);
    }

    public CurrentUserResponse login(
            LoginRequest request,
            HttpServletRequest servletRequest,
            HttpServletResponse servletResponse
    ) {
        String username = request.username().trim();
        Long existingUsers = userMapper.selectCount(
                Wrappers.<User>lambdaQuery().eq(User::getUsername, username)
        );
        if (existingUsers == 0) {
            throw userNotFound();
        }

        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(
                            username,
                            request.password()
                    )
            );
        } catch (InternalAuthenticationServiceException exception) {
            if (exception.getCause() instanceof UsernameNotFoundException) {
                throw invalidCredentials();
            }
            throw new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "AUTH_SERVICE_UNAVAILABLE",
                    "登录服务暂时不可用"
            );
        } catch (AuthenticationException exception) {
            throw invalidCredentials();
        }

        sessionAuthenticationStrategy.onAuthentication(
                authentication,
                servletRequest,
                servletResponse
        );

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, servletRequest, servletResponse);

        return toResponse(authentication);
    }

    public CurrentUserResponse currentUser(Authentication authentication) {
        return toResponse(authentication);
    }

    private CurrentUserResponse toResponse(User user) {
        return new CurrentUserResponse(user.getId(), user.getUsername(), user.getGlobalRole());
    }

    private CurrentUserResponse toResponse(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return new CurrentUserResponse(user.getId(), user.getUsername(), user.getRole());
        }
        throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "请先登录");
    }

    private ApiException usernameUnavailable() {
        return new ApiException(HttpStatus.CONFLICT, "USERNAME_UNAVAILABLE", "用户名不可用");
    }

    private ApiException invalidCredentials() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "账号或密码错误");
    }

    private ApiException userNotFound() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "请先注册");
    }
}
