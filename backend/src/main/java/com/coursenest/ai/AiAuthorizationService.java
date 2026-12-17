package com.coursenest.ai;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.coursenest.ai.entity.AiConversation;
import com.coursenest.ai.entity.DocumentChunk;
import com.coursenest.ai.mapper.AiConversationMapper;
import com.coursenest.ai.mapper.DocumentChunkMapper;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.content.ContentType;
import com.coursenest.content.entity.RepositoryContent;
import com.coursenest.content.mapper.RepositoryContentMapper;
import com.coursenest.repository.CourseRepositoryAccessService;
import com.coursenest.repository.entity.CourseRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A 侧 AI 调用前的统一授权服务。
 *
 * <p>AI 检索和回答生成只能使用本服务返回的仓库与片段。仓库访问规则直接复用
 * {@link CourseRepositoryAccessService}，避免 AI 接口形成绕过权限的入口。</p>
 */
@Service
public class AiAuthorizationService {

    public static final String RETRIEVAL_SCOPE = "CURRENT_REPOSITORY_ONLY";
    private static final String PARSE_SUCCESS = "SUCCESS";

    private final CourseRepositoryAccessService repositoryAccessService;
    private final AiConversationMapper conversationMapper;
    private final RepositoryContentMapper contentMapper;
    private final DocumentChunkMapper chunkMapper;

    public AiAuthorizationService(
            CourseRepositoryAccessService repositoryAccessService,
            AiConversationMapper conversationMapper,
            RepositoryContentMapper contentMapper,
            DocumentChunkMapper chunkMapper
    ) {
        this.repositoryAccessService = repositoryAccessService;
        this.conversationMapper = conversationMapper;
        this.contentMapper = contentMapper;
        this.chunkMapper = chunkMapper;
    }

    /**
     * AI 调用前读取鉴权：公开仓库允许所有登录用户，私密仓库仅所有者。
     */
    public CourseRepository authorizeRepositoryCall(
            Long repositoryId,
            AuthenticatedUser currentUser
    ) {
        return repositoryAccessService.requireReadable(
                repositoryId,
                currentUser.getId()
        );
    }

    /**
     * 创建会话等写操作使用行锁复核仓库权限，避免与可见性切换并发竞争。
     */
    public CourseRepository authorizeRepositoryForUpdate(
            Long repositoryId,
            AuthenticatedUser currentUser
    ) {
        return repositoryAccessService.requireReadableForUpdate(
                repositoryId,
                currentUser.getId()
        );
    }

    /**
     * 读取会话前授权。
     *
     * <p>会话不存在、属于他人或所属仓库当前不可读时，统一返回
     * {@code CONVERSATION_NOT_FOUND}，避免泄露他人会话和私密仓库的存在性。</p>
     */
    public AuthorizedConversation authorizeConversationCall(
            Long conversationId,
            AuthenticatedUser currentUser
    ) {
        return requireConversation(conversationId, currentUser, false);
    }

    /**
     * 写入消息前锁定仓库并复核会话归属。
     *
     * <p>与公开转私密、仓库删除并发时，后到的消息写入会读取到最新可见性并失败。</p>
     */
    public AuthorizedConversation authorizeConversationForUpdate(
            Long conversationId,
            AuthenticatedUser currentUser
    ) {
        return requireConversation(conversationId, currentUser, true);
    }

    /**
     * 返回当前用户在指定仓库中允许检索的全部文本片段。
     */
    public List<DocumentChunk> loadAuthorizedChunks(
            Long repositoryId,
            AuthenticatedUser currentUser
    ) {
        authorizeRepositoryCall(repositoryId, currentUser);
        return findAuthorizedChunks(repositoryId);
    }

    /**
     * 校验 B 侧提交的引用片段均属于当前仓库的有效资料文件。
     */
    public List<DocumentChunk> requireAuthorizedChunks(
            Long repositoryId,
            Collection<Long> requestedChunkIds,
            AuthenticatedUser currentUser
    ) {
        // 即使没有引用片段也必须先鉴权，避免空列表参数绕过仓库访问校验。
        authorizeRepositoryCall(repositoryId, currentUser);
        if (requestedChunkIds == null || requestedChunkIds.isEmpty()) {
            return List.of();
        }

        // 只与当前仓库允许检索的片段求交集；其他仓库、失败或已删除内容的片段都不在 allowed 中。
        Map<Long, DocumentChunk> allowed = findAuthorizedChunks(repositoryId).stream()
                .collect(Collectors.toMap(DocumentChunk::getId, Function.identity()));
        // 使用 LinkedHashSet 去重并保留调用方顺序，后续引用表因此不会重复插入同一片段。
        LinkedHashSet<Long> distinctIds = new LinkedHashSet<>(requestedChunkIds);
        List<DocumentChunk> result = new ArrayList<>(distinctIds.size());
        for (Long chunkId : distinctIds) {
            DocumentChunk chunk = allowed.get(chunkId);
            if (chunk == null) {
                throw chunkNotFound();
            }
            result.add(chunk);
        }
        return result;
    }

    private AuthorizedConversation requireConversation(
            Long conversationId,
            AuthenticatedUser currentUser,
            boolean forUpdate
    ) {
        AiConversation conversation = conversationMapper.selectById(conversationId);
        if (conversation == null
                || !Objects.equals(conversation.getUserId(), currentUser.getId())) {
            throw conversationNotFound();
        }

        CourseRepository repository;
        try {
            repository = forUpdate
                    ? repositoryAccessService.requireReadableForUpdate(
                            conversation.getRepositoryId(),
                            currentUser.getId()
                    )
                    : repositoryAccessService.requireReadable(
                            conversation.getRepositoryId(),
                            currentUser.getId()
                    );
        } catch (ApiException exception) {
            if (exception.getStatus() == HttpStatus.NOT_FOUND) {
                throw conversationNotFound();
            }
            throw exception;
        }
        return new AuthorizedConversation(repository, conversation);
    }

    private List<DocumentChunk> findAuthorizedChunks(Long repositoryId) {
        // 先按仓库、文件类型、解析成功和未删除四个条件确定内容范围，再由该范围查询片段。
        List<RepositoryContent> files = contentMapper.selectList(
                Wrappers.<RepositoryContent>lambdaQuery()
                        .eq(RepositoryContent::getRepositoryId, repositoryId)
                        .eq(RepositoryContent::getContentType, ContentType.FILE.name())
                        .eq(RepositoryContent::getParseStatus, PARSE_SUCCESS)
                        .isNull(RepositoryContent::getDeletedAt)
        );
        List<Long> contentIds = files.stream()
                .map(RepositoryContent::getId)
                .toList();
        if (contentIds.isEmpty()) {
            return List.of();
        }
        return chunkMapper.selectList(
                Wrappers.<DocumentChunk>lambdaQuery()
                        .in(DocumentChunk::getContentId, contentIds)
                        .orderByAsc(DocumentChunk::getId)
        );
    }

    private ApiException conversationNotFound() {
        // 不区分“不存在、非本人、仓库转私密”，统一返回同一错误码和报文。
        return new ApiException(
                HttpStatus.NOT_FOUND,
                "CONVERSATION_NOT_FOUND",
                "对话不存在"
        );
    }

    private ApiException chunkNotFound() {
        return new ApiException(
                HttpStatus.NOT_FOUND,
                "CHUNK_NOT_FOUND",
                "引用片段不存在"
        );
    }

    public record AuthorizedConversation(
            CourseRepository repository,
            AiConversation conversation
    ) {
    }
}
