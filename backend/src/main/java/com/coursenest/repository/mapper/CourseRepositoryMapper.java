package com.coursenest.repository.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.coursenest.repository.dto.AdminRepositoryRow;
import com.coursenest.repository.entity.CourseRepository;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface CourseRepositoryMapper extends BaseMapper<CourseRepository> {

    @Select("""
            <script>
            SELECT COUNT(*)
            FROM course_repositories r
            JOIN users u ON u.id = r.owner_id
            WHERE r.visibility = 'PUBLIC'
              AND r.deleted_at IS NULL
            <if test="keyword != null">
              AND (
                r.name LIKE CONCAT('%', #{keyword}, '%')
                OR r.course_code LIKE CONCAT('%', #{keyword}, '%')
                OR u.username LIKE CONCAT('%', #{keyword}, '%')
              )
            </if>
            </script>
            """)
    long countPublicRepositories(@Param("keyword") String keyword);

    @Select("""
            <script>
            SELECT r.id,
                   r.owner_id,
                   u.username AS owner_username,
                   r.course_code,
                   r.name,
                   r.description,
                   r.visibility,
                   (
                     SELECT COUNT(*)
                     FROM repository_contents c
                     WHERE c.repository_id = r.id
                       AND c.deleted_at IS NULL
                       AND (
                         c.parse_status IS NULL
                         OR c.parse_status != 'FAILED'
                       )
                   ) AS content_count,
                   r.created_at,
                   r.updated_at
            FROM course_repositories r
            JOIN users u ON u.id = r.owner_id
            WHERE r.visibility = 'PUBLIC'
              AND r.deleted_at IS NULL
            <if test="keyword != null">
              AND (
                r.name LIKE CONCAT('%', #{keyword}, '%')
                OR r.course_code LIKE CONCAT('%', #{keyword}, '%')
                OR u.username LIKE CONCAT('%', #{keyword}, '%')
              )
            </if>
            ORDER BY r.updated_at DESC, r.id DESC
            LIMIT #{size} OFFSET #{offset}
            </script>
            """)
    List<AdminRepositoryRow> selectPublicRepositories(
            @Param("keyword") String keyword,
            @Param("offset") long offset,
            @Param("size") int size
    );

    @Select("""
            SELECT r.id,
                   r.owner_id,
                   u.username AS owner_username,
                   r.course_code,
                   r.name,
                   r.description,
                   r.visibility,
                   (
                     SELECT COUNT(*)
                     FROM repository_contents c
                     WHERE c.repository_id = r.id
                       AND c.deleted_at IS NULL
                       AND (
                         c.parse_status IS NULL
                         OR c.parse_status != 'FAILED'
                       )
                   ) AS content_count,
                   r.created_at,
                   r.updated_at
            FROM course_repositories r
            JOIN users u ON u.id = r.owner_id
            WHERE r.id = #{repositoryId}
              AND r.visibility = 'PUBLIC'
              AND r.deleted_at IS NULL
            """)
    AdminRepositoryRow selectPublicRepository(@Param("repositoryId") Long repositoryId);
}
