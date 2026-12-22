package org.example.aiintergrationplatform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.example.aiintergrationplatform.entity.UsageLog;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 操作 usage_log 表的 Mapper。
 *
 * 分页 + 多条件筛选用 MyBatis 的 <script> 动态 SQL：
 * 每个 <if> 只有在参数不为 null 时才把对应的 AND 条件拼进去。
 * 注意：SQL 里的 >= / < 要写成 &gt;= / &lt;（XML 转义）。
 */
@Mapper
public interface UsageLogMapper extends BaseMapper<UsageLog> {

    /** 统计满足筛选条件的总条数（分页器用） */
    @Select("""
            <script>
            SELECT COUNT(*)
            FROM usage_log
            <where>
                <if test="provider != null"> AND provider_name = #{provider} </if>
                <if test="success != null"> AND success = #{success} </if>
                <if test="apiKeyId != null"> AND api_key_id = #{apiKeyId} </if>
                <if test="startTime != null"> AND created_at &gt;= #{startTime} </if>
                <if test="endTime != null"> AND created_at &lt; #{endTime} </if>
            </where>
            </script>
            """)
    long count(@Param("provider") String provider,
               @Param("success") Boolean success,
               @Param("apiKeyId") Long apiKeyId,
               @Param("startTime") LocalDateTime startTime,
               @Param("endTime") LocalDateTime endTime);

    /** 分页查询（created_at 倒序；同一时刻按 id 倒序） */
    @Select("""
            <script>
            SELECT id, request_id, api_key_id, provider_name, model,
                   prompt_tokens, completion_tokens, total_tokens, latency_ms,
                   success, fallback_used, error_message, created_at
            FROM usage_log
            <where>
                <if test="provider != null"> AND provider_name = #{provider} </if>
                <if test="success != null"> AND success = #{success} </if>
                <if test="apiKeyId != null"> AND api_key_id = #{apiKeyId} </if>
                <if test="startTime != null"> AND created_at &gt;= #{startTime} </if>
                <if test="endTime != null"> AND created_at &lt; #{endTime} </if>
            </where>
            ORDER BY created_at DESC, id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<UsageLog> selectPage(@Param("provider") String provider,
                              @Param("success") Boolean success,
                              @Param("apiKeyId") Long apiKeyId,
                              @Param("startTime") LocalDateTime startTime,
                              @Param("endTime") LocalDateTime endTime,
                              @Param("limit") int limit,
                              @Param("offset") long offset);

    /** 新增一条调用日志（chat 模块用） */
    @Insert("""
            INSERT INTO usage_log (request_id, api_key_id, provider_name, model,
                                   prompt_tokens, completion_tokens, total_tokens,
                                   latency_ms, success, fallback_used, error_message, created_at)
            VALUES (#{requestId}, #{apiKeyId}, #{providerName}, #{model},
                    #{promptTokens}, #{completionTokens}, #{totalTokens},
                    #{latencyMs}, #{success}, #{fallbackUsed}, #{errorMessage,jdbcType=VARCHAR}, #{createdAt})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(UsageLog log);
}
