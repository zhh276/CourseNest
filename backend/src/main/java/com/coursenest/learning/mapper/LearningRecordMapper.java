package com.coursenest.learning.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.coursenest.learning.dto.LearningRecordRow;
import com.coursenest.learning.dto.LearningRecordSummaryRow;
import com.coursenest.learning.entity.LearningRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface LearningRecordMapper extends BaseMapper<LearningRecord> {

    @Select("""
            <script>
            SELECT COUNT(*)
            FROM learning_records lr
            WHERE lr.user_id = #{userId}
            <if test="repositoryId != null">
              AND lr.repository_id = #{repositoryId}
            </if>
            <if test="knowledgePoint != null">
              AND lr.knowledge_point = #{knowledgePoint}
            </if>
            <if test="reviewed != null">
              AND lr.reviewed = #{reviewed}
            </if>
            </script>
            """)
    long countRecords(
            @Param("userId") Long userId,
            @Param("repositoryId") Long repositoryId,
            @Param("knowledgePoint") String knowledgePoint,
            @Param("reviewed") Boolean reviewed
    );

    @Select("""
            <script>
            SELECT lr.id,
                   lr.user_id,
                   lr.repository_id,
                   r.name AS repository_name,
                   lr.knowledge_point,
                   lr.question,
                   lr.reason,
                   lr.reviewed,
                   lr.reviewed_at,
                   lr.created_at,
                   lr.updated_at
            FROM learning_records lr
            LEFT JOIN course_repositories r ON r.id = lr.repository_id
            WHERE lr.user_id = #{userId}
            <if test="repositoryId != null">
              AND lr.repository_id = #{repositoryId}
            </if>
            <if test="knowledgePoint != null">
              AND lr.knowledge_point = #{knowledgePoint}
            </if>
            <if test="reviewed != null">
              AND lr.reviewed = #{reviewed}
            </if>
            ORDER BY lr.created_at DESC, lr.id DESC
            LIMIT #{size} OFFSET #{offset}
            </script>
            """)
    List<LearningRecordRow> selectRecords(
            @Param("userId") Long userId,
            @Param("repositoryId") Long repositoryId,
            @Param("knowledgePoint") String knowledgePoint,
            @Param("reviewed") Boolean reviewed,
            @Param("offset") long offset,
            @Param("size") int size
    );

    @Select("""
            SELECT lr.id,
                   lr.user_id,
                   lr.repository_id,
                   r.name AS repository_name,
                   lr.knowledge_point,
                   lr.question,
                   lr.reason,
                   lr.reviewed,
                   lr.reviewed_at,
                   lr.created_at,
                   lr.updated_at
            FROM learning_records lr
            LEFT JOIN course_repositories r ON r.id = lr.repository_id
            WHERE lr.id = #{recordId}
              AND lr.user_id = #{userId}
            """)
    LearningRecordRow selectRecord(
            @Param("userId") Long userId,
            @Param("recordId") Long recordId
    );

    @Select("""
            SELECT COUNT(*) AS total,
                   COALESCE(SUM(CASE WHEN reviewed = FALSE THEN 1 ELSE 0 END), 0) AS unreviewed,
                   COALESCE(SUM(CASE WHEN reviewed = TRUE THEN 1 ELSE 0 END), 0) AS reviewed_count
            FROM learning_records
            WHERE user_id = #{userId}
            """)
    LearningRecordSummaryRow selectSummary(@Param("userId") Long userId);

    @Select("""
            SELECT DISTINCT knowledge_point
            FROM learning_records
            WHERE user_id = #{userId}
            ORDER BY knowledge_point
            """)
    List<String> selectKnowledgePoints(@Param("userId") Long userId);
}
