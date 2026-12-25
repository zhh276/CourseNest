package com.coursenest.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

/** 文件元数据，主键即 repository_contents.id。 */
@Getter
@Setter
@TableName("repository_files")
public class RepositoryFile {

    @TableId(type = IdType.INPUT)
    private Long contentId;
    private String storagePath;
    private String originalName;
    private String mimeType;
    private Long fileSize;
}
