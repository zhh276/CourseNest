package com.coursenest.audit;

import com.coursenest.audit.dto.AuditLogQuery;
import com.coursenest.audit.mapper.AuditLogMapper;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.repository.CourseRepositoryAccessService;
import com.coursenest.user.entity.User;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class AuditQueryServiceTest {

    @Test
    @DisplayName("非管理员直接调用服务层也不能查询公开仓库审计")
    void nonAdminCannotQueryPublicAuditsAtServiceLayer() {
        AuditLogMapper mapper = mock(AuditLogMapper.class);
        AuditQueryService service = new AuditQueryService(
                mapper,
                mock(CourseRepositoryAccessService.class),
                new ObjectMapper()
        );
        AuditLogQuery query = new AuditLogQuery(
                null, null, null, null, null, null, null
        );

        assertThatThrownBy(() -> service.listPublicRepositoryAudits(
                query,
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
        user.setUsername("user01");
        user.setPasswordHash("password-hash");
        user.setGlobalRole(role);
        user.setStatus("ACTIVE");
        return new AuthenticatedUser(user);
    }
}
