package com.coursenest.auth;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.coursenest.user.entity.User;
import com.coursenest.user.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 启动时按环境变量初始化管理员账号。
 *
 * <p>只在配置了用户名和密码且账号不存在时创建，不修改已有账号。</p>
 */
@Component
public class AdminAccountInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminAccountInitializer.class);

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final String username;
    private final String password;

    public AdminAccountInitializer(
            UserMapper userMapper,
            PasswordEncoder passwordEncoder,
            @Value("${coursenest.admin.username:}") String username,
            @Value("${coursenest.admin.password:}") String password
    ) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.username = username == null ? "" : username.trim();
        this.password = password == null ? "" : password;
    }

    @Override
    public void run(ApplicationArguments args) {
        boolean usernameConfigured = !username.isEmpty();
        boolean passwordConfigured = !password.isBlank();
        if (!usernameConfigured && !passwordConfigured) {
            return;
        }
        if (!usernameConfigured || !passwordConfigured) {
            throw new IllegalStateException(
                    "COURSENEST_ADMIN_USERNAME 和 COURSENEST_ADMIN_PASSWORD 必须同时配置"
            );
        }
        validateCredentials();

        User existing = userMapper.selectOne(
                Wrappers.<User>lambdaQuery().eq(User::getUsername, username)
        );
        if (existing != null) {
            if ("ADMIN".equals(existing.getGlobalRole())) {
                log.info("管理员账号已存在，跳过初始化：username={}", username);
            } else {
                log.warn(
                        "账号 {} 已存在但角色不是 ADMIN，跳过初始化；请更换管理员用户名或手动调整角色",
                        username
                );
            }
            return;
        }

        User admin = new User();
        admin.setUsername(username);
        admin.setPasswordHash(passwordEncoder.encode(password));
        admin.setGlobalRole("ADMIN");
        admin.setStatus("ACTIVE");
        userMapper.insert(admin);
        log.info("已初始化管理员账号：username={}", username);
    }

    private void validateCredentials() {
        if (username.length() < 3 || username.length() > 15) {
            throw new IllegalStateException("管理员用户名长度必须为 3 到 15 个字符");
        }
        if (password.length() < 8 || password.length() > 64) {
            throw new IllegalStateException("管理员密码长度必须为 8 到 64 个字符");
        }
    }
}
