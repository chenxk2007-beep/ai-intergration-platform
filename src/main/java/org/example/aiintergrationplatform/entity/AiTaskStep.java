package org.example.aiintergrationplatform.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 数据库表 ai_task_step 对应的实体（步骤级状态机的一行）。
 */
@Data
@TableName("ai_task_step")
public class AiTaskStep {

    private Long id;

    private String taskId;

    /** 步骤顺序 */
    private Integer seq;

    /** 步骤名：generate / review / finalize */
    private String stepName;

    /** PENDING / RUNNING / SUCCEEDED / FAILED */
    private String status;

    /** 本步骤已执行次数 */
    private Integer attempt;

    /** 步骤产物（落库，断点续跑时直接读） */
    private String output;

    /** 失败原因摘要 */
    private String error;

    private LocalDateTime startedAt;

    private LocalDateTime finishedAt;

    private LocalDateTime updatedAt;
}
