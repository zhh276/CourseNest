package com.coursenest.document.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@TableName("document_chunks")
public class DocumentChunk {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long contentId;
    private String locationLabel;
    private String textContent;
    /** 向量 JSON 字符串；由成员A 的模型网关填充，检索侧不依赖具体格式。 */
    private String embedding;
    private LocalDateTime createdAt;
}
