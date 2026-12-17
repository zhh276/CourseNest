package com.coursenest.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("ai_citations")
public class AiCitation {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long messageId;
    private Long chunkId;
}
