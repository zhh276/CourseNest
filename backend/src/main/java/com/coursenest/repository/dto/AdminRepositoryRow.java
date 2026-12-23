package com.coursenest.repository.dto;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 管理员公开仓库查询行。
 *
 * <p>供 MyBatis 接收仓库、所有者和内容数聚合结果，不直接作为接口响应返回。</p>
 */
@Getter
@Setter
public class AdminRepositoryRow {

    private Long id;
    private Long ownerId;
    private String ownerUsername;
    private String courseCode;
    private String name;
    private String description;
    private String visibility;
    private Long contentCount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
