package com.coursenest.audit.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@TableName("audit_logs")
public class AuditLog {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long repositoryId;
    private Long actorId;
    private String action;
    private String targetType;
    private Long targetId;
    private String targetName;
    private String targetCourseCode;
    private String beforeData;
    private String afterData;
    private String result;
    private LocalDateTime createdAt;
}
