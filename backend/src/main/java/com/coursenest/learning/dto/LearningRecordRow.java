package com.coursenest.learning.dto;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
public class LearningRecordRow {

    private Long id;
    private Long userId;
    private Long repositoryId;
    private String repositoryName;
    private String knowledgePoint;
    private String question;
    private String reason;
    private Boolean reviewed;
    private LocalDateTime reviewedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
