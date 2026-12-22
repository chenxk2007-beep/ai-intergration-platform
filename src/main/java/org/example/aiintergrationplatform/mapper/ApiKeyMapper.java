package org.example.aiintergrationplatform.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.example.aiintergrationplatform.entity.ApiKey;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 操作 api_key 表的 Mapper（MyBatis 接口，注解 SQL 版）。
 */
@Mapper
public interface ApiKeyMapper {

    /** 查询所有密钥，按 id 升序（GET /api/v1/admin/keys） */
    @Select("""
            SELECT id, key_value, display_name, enabled, quota_tokens, used_tokens, created_at, updated_at
            FROM api_key
            ORDER BY id ASC
            """)
    List<ApiKey> selectAll();

    /** 按 id 查一把密钥 */
    @Select("""
            SELECT id, key_value, display_name, enabled, quota_tokens, used_tokens, created_at, updated_at
            FROM api_key
            WHERE id = #{id}
            """)
    ApiKey selectById(@Param("id") Long id);

    /** 新建密钥；useGeneratedKeys 让数据库自增的 id 回填到实体的 id 字段 */
    @Insert("""
            INSERT INTO api_key (key_value, display_name, enabled, quota_tokens, used_tokens, created_at, updated_at)
            VALUES (#{keyValue}, #{displayName}, #{enabled}, #{quotaTokens}, #{usedTokens}, #{createdAt}, #{updatedAt})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(ApiKey key);

    /** 启用/禁用；返回受影响行数（0 = 该 id 不存在） */
    @Update("""
            UPDATE api_key
            SET enabled = #{enabled}, updated_at = #{updatedAt}
            WHERE id = #{id}
            """)
    int updateEnabled(@Param("id") Long id,
                      @Param("enabled") boolean enabled,
                      @Param("updatedAt") LocalDateTime updatedAt);

    /** 重置已用量；返回受影响行数（0 = 该 id 不存在） */
    @Update("""
            UPDATE api_key
            SET used_tokens = 0, updated_at = #{updatedAt}
            WHERE id = #{id}
            """)
    int resetUsedTokens(@Param("id") Long id,
                        @Param("updatedAt") LocalDateTime updatedAt);

    /** 记账：累加已用 token（chat 模块用） */
    @Update("""
            UPDATE api_key
            SET used_tokens = used_tokens + #{tokens}, updated_at = #{updatedAt}
            WHERE id = #{id}
            """)
    int addUsedTokens(@Param("id") Long id,
                      @Param("tokens") long tokens,
                      @Param("updatedAt") LocalDateTime updatedAt);

    /** 按 key_value 查密钥（鉴权用） */
    @Select("""
            SELECT id, key_value, display_name, enabled, quota_tokens, used_tokens, created_at, updated_at
            FROM api_key
            WHERE key_value = #{keyValue}
            """)
    ApiKey selectByKeyValue(@Param("keyValue") String keyValue);
}
