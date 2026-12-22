package com.coursenest.audit.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.coursenest.audit.entity.AuditLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AuditLogMapper extends BaseMapper<AuditLog> {

    @Select("""
            <script>
            SELECT COUNT(*)
            FROM audit_logs a
            JOIN course_repositories r ON r.id = a.repository_id
            WHERE r.visibility = 'PUBLIC'
              AND r.deleted_at IS NULL
            <if test="repositoryId != null">
              AND a.repository_id = #{repositoryId}
            </if>
            <if test="action != null">
              AND a.action = #{action}
            </if>
            <if test="operatorId != null">
              AND a.actor_id = #{operatorId}
            </if>
            <if test="startTime != null">
              AND a.created_at &gt;= #{startTime}
            </if>
            <if test="endTime != null">
              AND a.created_at &lt;= #{endTime}
            </if>
            </script>
            """)
    long countPublicRepositoryAudits(
            @Param("repositoryId") Long repositoryId,
            @Param("action") String action,
            @Param("operatorId") Long operatorId,
            @Param("startTime") LocalDateTime startTime,
            @Param("endTime") LocalDateTime endTime
    );

    @Select("""
            <script>
            SELECT a.*
            FROM audit_logs a
            JOIN course_repositories r ON r.id = a.repository_id
            WHERE r.visibility = 'PUBLIC'
              AND r.deleted_at IS NULL
            <if test="repositoryId != null">
              AND a.repository_id = #{repositoryId}
            </if>
            <if test="action != null">
              AND a.action = #{action}
            </if>
            <if test="operatorId != null">
              AND a.actor_id = #{operatorId}
            </if>
            <if test="startTime != null">
              AND a.created_at &gt;= #{startTime}
            </if>
            <if test="endTime != null">
              AND a.created_at &lt;= #{endTime}
            </if>
            ORDER BY a.created_at DESC, a.id DESC
            LIMIT #{size} OFFSET #{offset}
            </script>
            """)
    List<AuditLog> selectPublicRepositoryAudits(
            @Param("repositoryId") Long repositoryId,
            @Param("action") String action,
            @Param("operatorId") Long operatorId,
            @Param("startTime") LocalDateTime startTime,
            @Param("endTime") LocalDateTime endTime,
            @Param("offset") long offset,
            @Param("size") int size
    );

    @Select("""
            <script>
            SELECT COUNT(*)
            FROM audit_logs a
            WHERE a.repository_id = #{repositoryId}
            <if test="action != null">
              AND a.action = #{action}
            </if>
            <if test="operatorId != null">
              AND a.actor_id = #{operatorId}
            </if>
            <if test="startTime != null">
              AND a.created_at &gt;= #{startTime}
            </if>
            <if test="endTime != null">
              AND a.created_at &lt;= #{endTime}
            </if>
            </script>
            """)
    long countRepositoryAudits(
            @Param("repositoryId") Long repositoryId,
            @Param("action") String action,
            @Param("operatorId") Long operatorId,
            @Param("startTime") LocalDateTime startTime,
            @Param("endTime") LocalDateTime endTime
    );

    @Select("""
            <script>
            SELECT a.*
            FROM audit_logs a
            WHERE a.repository_id = #{repositoryId}
            <if test="action != null">
              AND a.action = #{action}
            </if>
            <if test="operatorId != null">
              AND a.actor_id = #{operatorId}
            </if>
            <if test="startTime != null">
              AND a.created_at &gt;= #{startTime}
            </if>
            <if test="endTime != null">
              AND a.created_at &lt;= #{endTime}
            </if>
            ORDER BY a.created_at DESC, a.id DESC
            LIMIT #{size} OFFSET #{offset}
            </script>
            """)
    List<AuditLog> selectRepositoryAudits(
            @Param("repositoryId") Long repositoryId,
            @Param("action") String action,
            @Param("operatorId") Long operatorId,
            @Param("startTime") LocalDateTime startTime,
            @Param("endTime") LocalDateTime endTime,
            @Param("offset") long offset,
            @Param("size") int size
    );
}
