package org.example.aiintergrationplatform.config;

import org.example.aiintergrationplatform.service.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 卡住任务回收定时器：每 30 秒扫一次“长时间没更新”的非终态任务，判为 FAILED。
 * 阈值见 application.yaml 的 task.stuck-timeout-seconds（默认 300 秒 = 5 分钟）。
 */
@Component
public class TaskRecoveryScheduler {

    private static final Logger log = LoggerFactory.getLogger(TaskRecoveryScheduler.class);

    private final TaskService taskService;

    public TaskRecoveryScheduler(TaskService taskService) {
        this.taskService = taskService;
    }

    @Scheduled(fixedDelayString = "${task.recovery-scan-interval-ms:30000}")
    public void scan() {
        int recovered = taskService.recoverStuckTasks();
        if (recovered > 0) {
            log.warn("租约过期任务重新调度（断点续跑）：{} 个", recovered);
        }
    }
}
