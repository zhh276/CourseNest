package com.coursenest.learning;

import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.api.ApiResponse;
import com.coursenest.learning.dto.CreateLearningRecordRequest;
import com.coursenest.learning.dto.LearningRecordPageResponse;
import com.coursenest.learning.dto.LearningRecordResponse;
import com.coursenest.learning.dto.UpdateLearningRecordRequest;
import com.coursenest.learning.dto.UpdateReviewedRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "错题与学习记录")
@RestController
@RequestMapping("/api/learning-records")
public class LearningRecordController {

    private final LearningRecordService learningRecordService;

    public LearningRecordController(LearningRecordService learningRecordService) {
        this.learningRecordService = learningRecordService;
    }

    @Operation(summary = "分页查询当前用户的错题与学习记录")
    @GetMapping
    public ApiResponse<LearningRecordPageResponse> list(
            @RequestParam(required = false) Long repositoryId,
            @RequestParam(required = false) String knowledgePoint,
            @RequestParam(required = false) Boolean reviewed,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                learningRecordService.list(
                        repositoryId,
                        knowledgePoint,
                        reviewed,
                        page,
                        size,
                        currentUser
                )
        );
    }

    @Operation(summary = "记录一道错题")
    @PostMapping
    public ApiResponse<LearningRecordResponse> create(
            @Valid @RequestBody CreateLearningRecordRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                learningRecordService.create(request, currentUser)
        );
    }

    @Operation(summary = "修改自己的错题记录")
    @PutMapping("/{recordId}")
    public ApiResponse<LearningRecordResponse> update(
            @PathVariable Long recordId,
            @Valid @RequestBody UpdateLearningRecordRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                learningRecordService.update(recordId, request, currentUser)
        );
    }

    @Operation(summary = "标记或取消已复盘")
    @PatchMapping("/{recordId}/reviewed")
    public ApiResponse<LearningRecordResponse> updateReviewed(
            @PathVariable Long recordId,
            @Valid @RequestBody UpdateReviewedRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ApiResponse.success(
                learningRecordService.updateReviewed(
                        recordId,
                        request,
                        currentUser
                )
        );
    }

    @Operation(summary = "删除自己的错题记录")
    @DeleteMapping("/{recordId}")
    public ApiResponse<Void> delete(
            @PathVariable Long recordId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        learningRecordService.delete(recordId, currentUser);
        return ApiResponse.success(null);
    }
}
