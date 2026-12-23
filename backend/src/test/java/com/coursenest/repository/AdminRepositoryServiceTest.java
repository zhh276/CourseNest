package com.coursenest.repository;

import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.content.RepositoryContentService;
import com.coursenest.repository.mapper.CourseRepositoryMapper;
import com.coursenest.user.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class AdminRepositoryServiceTest {

    @Test
    @DisplayName("非管理员直接调用服务层也不能查询公开课程列表")
    void nonAdminCannotListPublicRepositoriesAtServiceLayer() {
        CourseRepositoryMapper mapper = mock(CourseRepositoryMapper.class);
        AdminRepositoryService service = new AdminRepositoryService(
                mapper,
                mock(CourseRepositoryAccessService.class),
                mock(CourseRepositoryService.class),
                mock(RepositoryContentService.class),
                mock(com.coursenest.audit.AuditService.class)
        );

        assertThatThrownBy(() -> service.list(
                null,
                null,
                null,
                user(2L, "STUDENT")
        ))
                .isInstanceOfSatisfying(ApiException.class, exception -> {
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(exception.getCode()).isEqualTo("FORBIDDEN");
                });
        verifyNoInteractions(mapper);
    }

    private AuthenticatedUser user(Long id, String role) {
        User user = new User();
        user.setId(id);
        user.setUsername("student");
        user.setPasswordHash("password-hash");
        user.setGlobalRole(role);
        user.setStatus("ACTIVE");
        return new AuthenticatedUser(user);
    }
}
