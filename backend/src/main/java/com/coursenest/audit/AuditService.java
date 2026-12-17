package com.coursenest.audit;

import com.coursenest.audit.entity.AuditLog;
import com.coursenest.audit.mapper.AuditLogMapper;
import com.coursenest.content.entity.RepositoryContent;
import com.coursenest.repository.entity.CourseRepository;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/**
 * 审计记录写入服务。
 *
 * <p>审计写入强制加入调用方事务，使业务修改和审计记录要么一起成功，要么一起回滚。
 * 审计只追加，不提供修改或删除能力。</p>
 */
@Service
public class AuditService {

    private static final String RESULT_SUCCESS = "SUCCESS";
    private static final int TARGET_NAME_MAX_LENGTH = 128;

    private final AuditLogMapper auditLogMapper;
    private final ObjectMapper objectMapper;

    public AuditService(AuditLogMapper auditLogMapper, ObjectMapper objectMapper) {
        this.auditLogMapper = auditLogMapper;
        // 审计数据需要明确保留 description=null 等字段，不能沿用接口响应的省略空值策略。
        this.objectMapper = objectMapper.copy()
                .setSerializationInclusion(JsonInclude.Include.ALWAYS);
    }

    /**
     * 记录一次仓库操作。
     *
     * <p>目标名称和课程编号保存操作时的快照；beforeData 与 afterData 只记录本次操作
     * 实际发生变化的字段。</p>
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordRepositoryAction(
            CourseRepository repository,
            Long actorId,
            AuditAction action,
            Map<String, Object> beforeData,
            Map<String, Object> afterData
    ) {
        AuditLog auditLog = new AuditLog();
        auditLog.setRepositoryId(repository.getId());
        auditLog.setActorId(actorId);
        auditLog.setAction(action.name());
        auditLog.setTargetType(AuditTargetType.REPOSITORY.name());
        auditLog.setTargetId(repository.getId());
        auditLog.setTargetName(repository.getName());
        auditLog.setTargetCourseCode(repository.getCourseCode());
        auditLog.setBeforeData(toJson(beforeData));
        auditLog.setAfterData(toJson(afterData));
        auditLog.setResult(RESULT_SUCCESS);
        auditLogMapper.insert(auditLog);
    }

    /**
     * 记录一次内容操作。
     *
     * <p>审计仍归属内容所在仓库，目标对象指向内容记录。标题快照按审计表字段长度截断，
     * 完整内容信息保留在 beforeData/afterData 中。</p>
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordContentAction(
            CourseRepository repository,
            RepositoryContent content,
            Long actorId,
            AuditAction action,
            Map<String, Object> beforeData,
            Map<String, Object> afterData
    ) {
        AuditLog auditLog = new AuditLog();
        auditLog.setRepositoryId(repository.getId());
        auditLog.setActorId(actorId);
        auditLog.setAction(action.name());
        auditLog.setTargetType(AuditTargetType.CONTENT.name());
        auditLog.setTargetId(content.getId());
        auditLog.setTargetName(truncate(content.getTitle(), TARGET_NAME_MAX_LENGTH));
        auditLog.setTargetCourseCode(repository.getCourseCode());
        auditLog.setBeforeData(toJson(beforeData));
        auditLog.setAfterData(toJson(afterData));
        auditLog.setResult(RESULT_SUCCESS);
        auditLogMapper.insert(auditLog);
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    private String toJson(Map<String, Object> data) {
        if (data == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(data);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("审计数据序列化失败", exception);
        }
    }
}
