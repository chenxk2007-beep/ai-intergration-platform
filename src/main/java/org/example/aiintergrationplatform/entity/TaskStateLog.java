package org.example.aiintergrationplatform.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 数据库表 task_state_log 对应的实体（一条 = 一次状态变化）。
 */
@Data
@TableName("task_state_log")
public class TaskStateLog {

    private Long id;

    private String taskId;

    /** 从哪个状态来（首条为 null） */
    private String fromState;

    /** 到哪个状态去 */
    private String toState;

    /** 触发事件（CREATE / START / GENERATED / ...） */
    private String event;

    /** 说明（如审查意见） */
    private String detail;

    /** 时间（UTC） */
    private LocalDateTime createdAt;
}
