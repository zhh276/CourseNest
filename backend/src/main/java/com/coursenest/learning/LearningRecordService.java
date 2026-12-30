package com.coursenest.learning;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.learning.dto.CreateLearningRecordRequest;
import com.coursenest.learning.dto.LearningRecordPageResponse;
import com.coursenest.learning.dto.LearningRecordResponse;
import com.coursenest.learning.dto.LearningRecordRow;
import com.coursenest.learning.dto.LearningRecordSummaryResponse;
import com.coursenest.learning.dto.LearningRecordSummaryRow;
import com.coursenest.learning.dto.UpdateLearningRecordRequest;
import com.coursenest.learning.dto.UpdateReviewedRequest;
import com.coursenest.learning.entity.LearningRecord;
import com.coursenest.learning.mapper.LearningRecordMapper;
import com.coursenest.repository.CourseRepositoryAccessService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class LearningRecordService {

    private static final int DEFAULT_PAGE = 1;
    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 100;

    private final LearningRecordMapper recordMapper;
    private final CourseRepositoryAccessService repositoryAccessService;

    public LearningRecordService(
            LearningRecordMapper recordMapper,
            CourseRepositoryAccessService repositoryAccessService
    ) {
        this.recordMapper = recordMapper;
        this.repositoryAccessService = repositoryAccessService;
    }

    @Transactional(readOnly = true)
    public LearningRecordPageResponse list(
            Long repositoryId,
            String knowledgePoint,
            Boolean reviewed,
            Integer page,
            Integer size,
            AuthenticatedUser currentUser
    ) {
        Long userId = requireUserId(currentUser);
        int normalizedPage = page == null ? DEFAULT_PAGE : page;
        int normalizedSize = size == null ? DEFAULT_SIZE : size;
        if (normalizedPage < 1) {
            throw validationError("page：必须大于等于 1");
        }
        if (normalizedSize < 1 || normalizedSize > MAX_SIZE) {
            throw validationError("size：必须在 1 到 100 之间");
        }
        if (repositoryId != null && repositoryId <= 0) {
            throw validationError("repositoryId：必须大于 0");
        }
        String normalizedPoint = normalizeOptionalText(
                knowledgePoint,
                128,
                "knowledgePoint"
        );

        long total = recordMapper.countRecords(
                userId,
                repositoryId,
                normalizedPoint,
                reviewed
        );
        long offset = (long) (normalizedPage - 1) * normalizedSize;
        List<LearningRecordResponse> records = recordMapper.selectRecords(
                        userId,
                        repositoryId,
                        normalizedPoint,
                        reviewed,
                        offset,
                        normalizedSize
                )
                .stream()
                .map(this::toResponse)
                .toList();
        LearningRecordSummaryRow summaryRow = recordMapper.selectSummary(userId);
        List<String> knowledgePoints = recordMapper.selectKnowledgePoints(userId);
        LearningRecordSummaryResponse summary = new LearningRecordSummaryResponse(
                summaryRow == null ? 0 : summaryRow.getTotal(),
                summaryRow == null ? 0 : summaryRow.getUnreviewed(),
                summaryRow == null ? 0 : summaryRow.getReviewedCount(),
                knowledgePoints.size(),
                knowledgePoints
        );
        return LearningRecordPageResponse.of(
                records,
                total,
                normalizedPage,
                normalizedSize,
                summary
        );
    }

    @Transactional
    public LearningRecordResponse create(
            CreateLearningRecordRequest request,
            AuthenticatedUser currentUser
    ) {
        Long userId = requireUserId(currentUser);
        repositoryAccessService.requireReadable(request.repositoryId(), userId);

        LearningRecord record = new LearningRecord();
        record.setUserId(userId);
        record.setRepositoryId(request.repositoryId());
        record.setKnowledgePoint(requireText(
                request.knowledgePoint(),
                128,
                "知识点"
        ));
        record.setQuestion(requireText(
                request.question(),
                2000,
                "题目或疑问"
        ));
        record.setReason(normalizeOptionalText(request.reason(), 1000, "错因"));
        record.setReviewed(false);
        record.setReviewedAt(null);
        recordMapper.insert(record);
        return requireResponse(userId, record.getId());
    }

    @Transactional
    public LearningRecordResponse update(
            Long recordId,
            UpdateLearningRecordRequest request,
            AuthenticatedUser currentUser
    ) {
        Long userId = requireUserId(currentUser);
        requireOwnedRecord(userId, recordId);
        String knowledgePoint = requireText(
                request.knowledgePoint(),
                128,
                "知识点"
        );
        String question = requireText(
                request.question(),
                2000,
                "题目或疑问"
        );
        String reason = normalizeOptionalText(request.reason(), 1000, "错因");

        int updated = recordMapper.update(
                null,
                Wrappers.<LearningRecord>lambdaUpdate()
                        .eq(LearningRecord::getId, recordId)
                        .eq(LearningRecord::getUserId, userId)
                        .set(LearningRecord::getKnowledgePoint, knowledgePoint)
                        .set(LearningRecord::getQuestion, question)
                        .set(LearningRecord::getReason, reason)
        );
        if (updated != 1) {
            throw recordNotFound();
        }
        return requireResponse(userId, recordId);
    }

    @Transactional
    public LearningRecordResponse updateReviewed(
            Long recordId,
            UpdateReviewedRequest request,
            AuthenticatedUser currentUser
    ) {
        Long userId = requireUserId(currentUser);
        LearningRecord record = requireOwnedRecord(userId, recordId);
        boolean reviewed = request.reviewed();
        if (Boolean.valueOf(reviewed).equals(record.getReviewed())) {
            return requireResponse(userId, recordId);
        }

        int updated = recordMapper.update(
                null,
                Wrappers.<LearningRecord>lambdaUpdate()
                        .eq(LearningRecord::getId, recordId)
                        .eq(LearningRecord::getUserId, userId)
                        .set(LearningRecord::getReviewed, reviewed)
                        .set(
                                LearningRecord::getReviewedAt,
                                reviewed ? LocalDateTime.now() : null
                        )
        );
        if (updated != 1) {
            throw recordNotFound();
        }
        return requireResponse(userId, recordId);
    }

    @Transactional
    public void delete(Long recordId, AuthenticatedUser currentUser) {
        Long userId = requireUserId(currentUser);
        int deleted = recordMapper.delete(
                Wrappers.<LearningRecord>lambdaQuery()
                        .eq(LearningRecord::getId, recordId)
                        .eq(LearningRecord::getUserId, userId)
        );
        if (deleted != 1) {
            throw recordNotFound();
        }
    }

    private LearningRecord requireOwnedRecord(Long userId, Long recordId) {
        if (recordId == null || recordId <= 0) {
            throw recordNotFound();
        }
        LearningRecord record = recordMapper.selectOne(
                Wrappers.<LearningRecord>lambdaQuery()
                        .eq(LearningRecord::getId, recordId)
                        .eq(LearningRecord::getUserId, userId)
        );
        if (record == null) {
            throw recordNotFound();
        }
        return record;
    }

    private LearningRecordResponse requireResponse(Long userId, Long recordId) {
        LearningRecordRow row = recordMapper.selectRecord(userId, recordId);
        if (row == null) {
            throw recordNotFound();
        }
        return toResponse(row);
    }

    private LearningRecordResponse toResponse(LearningRecordRow row) {
        return new LearningRecordResponse(
                row.getId(),
                row.getUserId(),
                row.getRepositoryId(),
                row.getRepositoryName(),
                row.getKnowledgePoint(),
                row.getQuestion(),
                row.getReason(),
                Boolean.TRUE.equals(row.getReviewed()),
                row.getReviewedAt(),
                row.getCreatedAt(),
                row.getUpdatedAt()
        );
    }

    private Long requireUserId(AuthenticatedUser currentUser) {
        if (currentUser == null || currentUser.getId() == null) {
            throw new ApiException(
                    HttpStatus.UNAUTHORIZED,
                    "UNAUTHORIZED",
                    "请先登录"
            );
        }
        return currentUser.getId();
    }

    private String requireText(String value, int maxLength, String label) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty()) {
            throw validationError(label + "不能为空");
        }
        if (normalized.length() > maxLength) {
            throw validationError(label + "不能超过 " + maxLength + " 个字符");
        }
        return normalized;
    }

    private String normalizeOptionalText(String value, int maxLength, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        if (normalized.length() > maxLength) {
            throw validationError(field + "：不能超过 " + maxLength + " 个字符");
        }
        return normalized;
    }

    private ApiException recordNotFound() {
        return new ApiException(
                HttpStatus.NOT_FOUND,
                "LEARNING_RECORD_NOT_FOUND",
                "学习记录不存在"
        );
    }

    private ApiException validationError(String message) {
        return new ApiException(
                HttpStatus.BAD_REQUEST,
                "VALIDATION_ERROR",
                message
        );
    }
}
