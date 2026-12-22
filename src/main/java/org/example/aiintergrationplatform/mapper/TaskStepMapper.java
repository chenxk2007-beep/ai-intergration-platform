package org.example.aiintergrationplatform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.example.aiintergrationplatform.entity.AiTaskStep;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 操作 ai_task_step（步骤表）的 Mapper。
 */
@Mapper
public interface TaskStepMapper extends BaseMapper<AiTaskStep> {

    @Insert("""
            INSERT INTO ai_task_step (task_id, seq, step_name, status, attempt, updated_at)
            VALUES (#{taskId}, #{seq}, #{stepName}, #{status}, #{attempt}, #{updatedAt})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(AiTaskStep step);

    @Select("""
            SELECT id, task_id, seq, step_name, status, attempt, output, error,
                   started_at, finished_at, updated_at
            FROM ai_task_step
            WHERE task_id = #{taskId}
            ORDER BY seq ASC
            """)
    List<AiTaskStep> selectByTaskId(@Param("taskId") String taskId);

    /** 更新步骤状态 / 产物 / 时间 */
    @Update("""
            UPDATE ai_task_step
            SET status = #{status},
                attempt = #{attempt},
                output = #{output,jdbcType=VARCHAR},
                error = #{error,jdbcType=VARCHAR},
                started_at = #{startedAt,jdbcType=TIMESTAMP},
                finished_at = #{finishedAt,jdbcType=TIMESTAMP},
                updated_at = #{updatedAt}
            WHERE task_id = #{taskId} AND step_name = #{stepName}
            """)
    int update(AiTaskStep step);

    /** 审查驳回重写：把 generate / review 两个步骤重置为 PENDING，下一轮重新执行 */
    @Update("""
            UPDATE ai_task_step
            SET status = 'PENDING', output = NULL, error = NULL,
                started_at = NULL, finished_at = NULL, updated_at = #{updatedAt}
            WHERE task_id = #{taskId} AND step_name IN ('generate', 'review')
            """)
    int resetGenerateAndReview(@Param("taskId") String taskId, @Param("updatedAt") LocalDateTime updatedAt);
}
