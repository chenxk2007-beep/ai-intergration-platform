package org.example.aiintergrationplatform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.example.aiintergrationplatform.entity.AiTask;

import java.util.List;

/**
 * 操作 ai_task 表的 Mapper。
 */
@Mapper
public interface TaskMapper extends BaseMapper<AiTask> {

    @Insert("""
            INSERT INTO ai_task (task_id, api_key_id, goal, state, retry_count, max_retry, created_at, updated_at)
            VALUES (#{taskId}, #{apiKeyId}, #{goal}, #{state}, #{retryCount}, #{maxRetry}, #{createdAt}, #{updatedAt})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(AiTask task);

    @Select("""
            SELECT id, task_id, api_key_id, goal, state, retry_count, max_retry,
                   draft_content, final_content, last_error, last_review_comment, created_at, updated_at, lease_until
            FROM ai_task
            WHERE task_id = #{taskId}
            """)
    AiTask selectByTaskId(@Param("taskId") String taskId);

    /**
     * 条件更新（CAS）：只有当前 state 还是 fromState 时才更新。
     * 返回 0 = 状态已被别人改了（例如刚被取消），调用方应停止推进。
     */
    @Update("""
            UPDATE ai_task
            SET state = #{t.state},
                retry_count = #{t.retryCount},
                draft_content = #{t.draftContent},
                final_content = #{t.finalContent},
                last_error = #{t.lastError},
                last_review_comment = #{t.lastReviewComment},
                updated_at = #{t.updatedAt}
            WHERE task_id = #{t.taskId} AND state = #{fromState}
            """)
    int updateIfState(@Param("t") AiTask task, @Param("fromState") String fromState);

    /** 分页查询（apiKeyId 为空 = 管理员看全部） */
    @Select("""
            <script>
            SELECT id, task_id, api_key_id, goal, state, retry_count, max_retry,
                   draft_content, final_content, last_error, last_review_comment, created_at, updated_at, lease_until
            FROM ai_task
            <where>
                <if test="apiKeyId != null"> AND api_key_id = #{apiKeyId} </if>
                <if test="state != null"> AND state = #{state} </if>
            </where>
            ORDER BY created_at DESC, id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<AiTask> selectPage(@Param("apiKeyId") Long apiKeyId,
                            @Param("state") String state,
                            @Param("limit") int limit,
                            @Param("offset") long offset);

    @Select("""
            <script>
            SELECT COUNT(*)
            FROM ai_task
            <where>
                <if test="apiKeyId != null"> AND api_key_id = #{apiKeyId} </if>
                <if test="state != null"> AND state = #{state} </if>
            </where>
            </script>
            """)
    long count(@Param("apiKeyId") Long apiKeyId, @Param("state") String state);

    /** 租约过期（僵尸）任务：非终态 且 租约不存在或已过期（now 由调用方按 UTC 算好传入） */
    @Select("""
            SELECT id, task_id, api_key_id, goal, state, retry_count, max_retry,
                   draft_content, final_content, last_error, last_review_comment, created_at, updated_at, lease_until
            FROM ai_task
            WHERE state NOT IN ('COMPLETED', 'FAILED', 'CANCELLED')
              AND (lease_until IS NULL OR lease_until < #{now})
            ORDER BY id ASC
            LIMIT 50
            """)
    List<AiTask> selectStuck(@Param("now") java.time.LocalDateTime now);

    /** 抢占租约（CAS）：只有租约不存在 / 已过期才成功；返回 1 = 抢到（防并发双跑） */
    @Update("""
            UPDATE ai_task SET lease_until = #{leaseUntil}
            WHERE task_id = #{taskId}
              AND state NOT IN ('COMPLETED', 'FAILED', 'CANCELLED')
              AND (lease_until IS NULL OR lease_until < #{now})
            """)
    int claimLease(@Param("taskId") String taskId,
                   @Param("leaseUntil") java.time.LocalDateTime leaseUntil,
                   @Param("now") java.time.LocalDateTime now);

    /** 心跳续租 */
    @Update("""
            UPDATE ai_task SET lease_until = #{leaseUntil}
            WHERE task_id = #{taskId}
              AND state NOT IN ('COMPLETED', 'FAILED', 'CANCELLED')
            """)
    int renewLease(@Param("taskId") String taskId, @Param("leaseUntil") java.time.LocalDateTime leaseUntil);
}
