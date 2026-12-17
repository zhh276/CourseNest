package com.coursenest.ai;

import com.coursenest.ai.dto.AiConversationDetailResponse;
import com.coursenest.ai.dto.AiConversationResponse;
import com.coursenest.ai.dto.AiMessageResponse;
import com.coursenest.ai.dto.CreateAiConversationRequest;
import com.coursenest.ai.entity.DocumentChunk;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.user.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class AiConversationServiceTest {

    @Autowired
    private AiAuthorizationService authorizationService;

    @Autowired
    private AiConversationService conversationService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    @AfterEach
    void clearDatabase() {
        jdbcTemplate.update("DELETE FROM ai_citations");
        jdbcTemplate.update("DELETE FROM ai_messages");
        jdbcTemplate.update("DELETE FROM ai_conversations");
        jdbcTemplate.update("DELETE FROM document_chunks");
        jdbcTemplate.update("DELETE FROM audit_logs");
        jdbcTemplate.update("DELETE FROM repository_contents");
        jdbcTemplate.update("DELETE FROM course_repositories");
        jdbcTemplate.update("DELETE FROM users");
    }

    @Test
    @DisplayName("检索范围只包含当前仓库未删除且解析成功的文件片段")
    void authorizedChunksAreLimitedToCurrentActiveRepositoryFiles() {
        TestUser owner = insertUser("owner01", "STUDENT");
        TestUser student = insertUser("student01", "STUDENT");
        long repositoryId = insertRepository(owner.id(), "AI-SCOPE-1", "PUBLIC");
        long otherRepositoryId = insertRepository(owner.id(), "AI-SCOPE-2", "PUBLIC");

        long activeFileA = insertContent(repositoryId, owner.id(), "FILE", "成功.pdf", "SUCCESS", null);
        long activeFileB = insertContent(repositoryId, owner.id(), "FILE", "成功二.pdf", "SUCCESS", null);
        insertContent(repositoryId, owner.id(), "FILE", "失败.pdf", "FAILED", null);
        insertContent(repositoryId, owner.id(), "FILE", "已删除.pdf", "SUCCESS", "CURRENT_TIMESTAMP");
        insertContent(repositoryId, owner.id(), "NOTE", "笔记", null, null);
        long otherFile = insertContent(otherRepositoryId, owner.id(), "FILE", "其他仓库.pdf", "SUCCESS", null);
        long chunkA1 = insertChunk(activeFileA, "第 1 页", "片段一");
        long chunkA2 = insertChunk(activeFileB, "第 2 页", "片段二");
        long otherChunk = insertChunk(otherFile, "第 1 页", "跨仓库片段");

        List<DocumentChunk> chunks = authorizationService.loadAuthorizedChunks(
                repositoryId,
                student.user()
        );

        assertThat(chunks).extracting(DocumentChunk::getId)
                .containsExactly(chunkA1, chunkA2);
        assertApiError(
                () -> authorizationService.requireAuthorizedChunks(
                        repositoryId,
                        List.of(chunkA1, otherChunk),
                        student.user()
                ),
                HttpStatus.NOT_FOUND,
                "CHUNK_NOT_FOUND"
        );
    }

    @Test
    @DisplayName("公开转私密或仓库删除后拒绝AI鉴权和片段读取")
    void privateAndDeletedRepositoriesRejectAiAuthorization() {
        TestUser owner = insertUser("owner01", "STUDENT");
        TestUser student = insertUser("student01", "STUDENT");
        TestUser admin = insertUser("admin01", "ADMIN");
        long repositoryId = insertRepository(owner.id(), "AI-SCOPE-3", "PRIVATE");
        long deletedRepositoryId = insertRepository(owner.id(), "AI-SCOPE-4", "PUBLIC");
        markRepositoryDeleted(deletedRepositoryId, owner.id());

        assertApiError(
                () -> authorizationService.authorizeRepositoryCall(
                        repositoryId,
                        student.user()
                ),
                HttpStatus.NOT_FOUND,
                "REPOSITORY_NOT_FOUND"
        );
        assertApiError(
                () -> authorizationService.authorizeRepositoryCall(
                        repositoryId,
                        admin.user()
                ),
                HttpStatus.NOT_FOUND,
                "REPOSITORY_NOT_FOUND"
        );
        assertApiError(
                () -> authorizationService.authorizeRepositoryCall(
                        deletedRepositoryId,
                        owner.user()
                ),
                HttpStatus.NOT_FOUND,
                "REPOSITORY_NOT_FOUND"
        );
        assertApiError(
                () -> authorizationService.loadAuthorizedChunks(
                        repositoryId,
                        student.user()
                ),
                HttpStatus.NOT_FOUND,
                "REPOSITORY_NOT_FOUND"
        );
    }

    @Test
    @DisplayName("保存问答引用时去重并可在会话详情中回读")
    void messagesAndCitationsAreStoredAndReturnedInOrder() {
        TestUser owner = insertUser("owner01", "STUDENT");
        long repositoryId = insertRepository(owner.id(), "AI-SCOPE-5", "PUBLIC");
        long fileId = insertContent(repositoryId, owner.id(), "FILE", "讲义.pdf", "SUCCESS", null);
        long chunkId = insertChunk(fileId, "第 3 页", "授权原文");
        AiConversationResponse conversation = conversationService.createConversation(
                repositoryId,
                new CreateAiConversationRequest("  课程问答  "),
                owner.user()
        );

        AiMessageResponse question = conversationService.appendUserMessage(
                conversation.id(),
                "这个知识点怎么理解？",
                owner.user()
        );
        AiMessageResponse answer = conversationService.appendAssistantMessage(
                conversation.id(),
                "请结合原文理解。",
                List.of(chunkId, chunkId),
                owner.user()
        );

        assertThat(question.role()).isEqualTo("USER");
        assertThat(question.citations()).isEmpty();
        assertThat(answer.role()).isEqualTo("ASSISTANT");
        assertThat(answer.citations()).hasSize(1);
        assertThat(answer.citations().getFirst().chunkId()).isEqualTo(chunkId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_citations WHERE message_id = ?",
                Long.class,
                answer.id()
        )).isEqualTo(1L);

        AiConversationDetailResponse detail = conversationService.getConversationDetail(
                conversation.id(),
                owner.user()
        );
        assertThat(detail.title()).isEqualTo("课程问答");
        assertThat(detail.messages()).extracting(AiMessageResponse::role)
                .containsExactly("USER", "ASSISTANT");
        assertThat(detail.messages().get(1).citations()).hasSize(1);
        assertThat(detail.messages().get(1).citations().getFirst().locationLabel())
                .isEqualTo("第 3 页");
    }

    @Test
    @DisplayName("引用跨仓库片段时回答和引用整体回滚")
    void crossRepositoryCitationRollsBackMessageAndCitations() {
        TestUser owner = insertUser("owner01", "STUDENT");
        long repositoryId = insertRepository(owner.id(), "AI-SCOPE-6", "PUBLIC");
        long otherRepositoryId = insertRepository(owner.id(), "AI-SCOPE-7", "PUBLIC");
        long foreignFile = insertContent(
                otherRepositoryId,
                owner.id(),
                "FILE",
                "其他仓库.pdf",
                "SUCCESS",
                null
        );
        long foreignChunk = insertChunk(foreignFile, "第 1 页", "不应被引用");
        AiConversationResponse conversation = conversationService.createConversation(
                repositoryId,
                new CreateAiConversationRequest("跨仓库测试"),
                owner.user()
        );
        conversationService.appendUserMessage(
                conversation.id(),
                "问题",
                owner.user()
        );

        assertApiError(
                () -> conversationService.appendAssistantMessage(
                        conversation.id(),
                        "伪造回答",
                        List.of(foreignChunk),
                        owner.user()
                ),
                HttpStatus.NOT_FOUND,
                "CHUNK_NOT_FOUND"
        );

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_messages WHERE conversation_id = ?",
                Long.class,
                conversation.id()
        )).isEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_citations",
                Long.class
        )).isZero();
    }

    @Test
    @DisplayName("资料未覆盖时允许保存无引用回答")
    void assistantAnswerWithoutCitationsIsAllowed() {
        TestUser owner = insertUser("owner01", "STUDENT");
        long repositoryId = insertRepository(owner.id(), "AI-SCOPE-8", "PUBLIC");
        AiConversationResponse conversation = conversationService.createConversation(
                repositoryId,
                new CreateAiConversationRequest("无资料问题"),
                owner.user()
        );

        AiMessageResponse answer = conversationService.appendAssistantMessage(
                conversation.id(),
                "当前资料未涉及",
                List.of(),
                owner.user()
        );

        assertThat(answer.content()).isEqualTo("当前资料未涉及");
        assertThat(answer.citations()).isEmpty();
    }

    private TestUser insertUser(String username, String role) {
        jdbcTemplate.update(
                """
                INSERT INTO users(username, password_hash, global_role, status)
                VALUES (?, ?, ?, ?)
                """,
                username,
                "not-used-in-ai-test",
                role,
                "ACTIVE"
        );
        long id = jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE username = ?",
                Long.class,
                username
        );
        User user = new User();
        user.setId(id);
        user.setUsername(username);
        user.setPasswordHash("not-used-in-ai-test");
        user.setGlobalRole(role);
        user.setStatus("ACTIVE");
        return new TestUser(id, new AuthenticatedUser(user));
    }

    private long insertRepository(long ownerId, String courseCode, String visibility) {
        jdbcTemplate.update(
                """
                INSERT INTO course_repositories(owner_id, course_code, name, visibility)
                VALUES (?, ?, ?, ?)
                """,
                ownerId,
                courseCode,
                "AI测试仓库-" + courseCode,
                visibility
        );
        return jdbcTemplate.queryForObject(
                "SELECT id FROM course_repositories WHERE course_code = ?",
                Long.class,
                courseCode
        );
    }

    private void markRepositoryDeleted(long repositoryId, long deletedBy) {
        jdbcTemplate.update(
                """
                UPDATE course_repositories
                SET deleted_at = CURRENT_TIMESTAMP, deleted_by = ?
                WHERE id = ?
                """,
                deletedBy,
                repositoryId
        );
    }

    private long insertContent(
            long repositoryId,
            long authorId,
            String contentType,
            String title,
            String parseStatus,
            String deletedExpression
    ) {
        String sql = """
                INSERT INTO repository_contents(
                    repository_id, author_id, content_type, title, body_text,
                    parse_status, deleted_at
                )
                VALUES (?, ?, ?, ?, NULL, ?, %s)
                """.formatted(
                deletedExpression == null ? "NULL" : deletedExpression
        );
        jdbcTemplate.update(
                sql,
                repositoryId,
                authorId,
                contentType,
                title,
                parseStatus
        );
        return jdbcTemplate.queryForObject(
                "SELECT id FROM repository_contents WHERE repository_id = ? AND title = ?",
                Long.class,
                repositoryId,
                title
        );
    }

    private long insertChunk(long contentId, String locationLabel, String textContent) {
        jdbcTemplate.update(
                """
                INSERT INTO document_chunks(content_id, location_label, text_content)
                VALUES (?, ?, ?)
                """,
                contentId,
                locationLabel,
                textContent
        );
        return jdbcTemplate.queryForObject(
                "SELECT id FROM document_chunks WHERE content_id = ?",
                Long.class,
                contentId
        );
    }

    private void assertApiError(
            org.assertj.core.api.ThrowableAssert.ThrowingCallable action,
            HttpStatus expectedStatus,
            String expectedCode
    ) {
        assertThatThrownBy(action)
                .isInstanceOfSatisfying(ApiException.class, exception -> {
                    assertThat(exception.getStatus()).isEqualTo(expectedStatus);
                    assertThat(exception.getCode()).isEqualTo(expectedCode);
                });
    }

    private record TestUser(long id, AuthenticatedUser user) {
    }
}
