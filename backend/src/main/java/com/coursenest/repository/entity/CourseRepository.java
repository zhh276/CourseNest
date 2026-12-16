package com.coursenest.repository.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@TableName("course_repositories")
public class CourseRepository {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long ownerId;
    private String courseCode;
    private String name;
    private String description;
    private String visibility;
    private LocalDateTime deletedAt;
    private Long deletedBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

}
