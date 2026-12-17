package com.coursenest.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@TableName("repository_contents")
public class RepositoryContent {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long repositoryId;
    private Long authorId;
    private String contentType;
    private String title;
    private String bodyText;
    private String parseStatus;
    private LocalDateTime deletedAt;
    private Long deletedBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
