package com.coursenest.content.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.coursenest.content.entity.RepositoryFile;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface RepositoryFileMapper extends BaseMapper<RepositoryFile> {

    @Select("""
            SELECT COALESCE(SUM(f.file_size), 0)
            FROM repository_files f
            JOIN repository_contents c ON c.id = f.content_id
            WHERE c.repository_id = #{repositoryId}
              AND c.deleted_at IS NULL
            """)
    long sumActiveFileSizeByRepositoryId(
            @Param("repositoryId") Long repositoryId
    );
}
