package org.example.aiintergrationplatform.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 数据库表 api_key 对应的实体（一个字段对应一列）。
 *
 * 注意：这是"数据库里的样子"；对外返回用 dto.ApiKeyView（视图对象）。
 * 列名是下划线风格（display_name），MyBatis 开了 map-underscore-to-camel-case 后自动映射到驼峰属性（displayName）。
 */
@Data
@TableName("api_key")
public class ApiKey {

    /** 主键 */
    private Long id;

    /** 虚拟密钥：sk- + 24 位十六进制 */
    private String keyValue;

    /** 名称 */
    private String displayName;

    /** 是否启用 */
    private Boolean enabled;

    /** 总额度（token） */
    private Long quotaTokens;

    /** 已用 token */
    private Long usedTokens;

    /** 创建时间（库里存的是 UTC 时间） */
    private LocalDateTime createdAt;

    /** 更新时间（库里存的是 UTC 时间） */
    private LocalDateTime updatedAt;
}
