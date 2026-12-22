package org.example.aiintergrationplatform.messaging;

import com.rabbitmq.client.Channel;
import org.example.aiintergrationplatform.config.RabbitConfig;
import org.example.aiintergrationplatform.service.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 任务消息消费者（高可靠投递的消费端）：
 *   - 手动 ack（acknowledge-mode: manual）：执行成功才 ack
 *   - 执行异常 → basicNack(requeue=false) → 路由到死信队列（DLX → task.dlq）
 *   - 幂等：taskId 已终态时 executeTask 直接返回；状态迁移 CAS 防并发双跑
 */
@Component
public class TaskMessageConsumer {

    private static final Logger log = LoggerFactory.getLogger(TaskMessageConsumer.class);

    private final TaskService taskService;

    public TaskMessageConsumer(TaskService taskService) {
        this.taskService = taskService;
    }

    @RabbitListener(queues = RabbitConfig.TASK_DISPATCH_QUEUE)
    public void onMessage(Message message, Channel channel) throws IOException {
        long deliveryTag = message.getMessageProperties().getDeliveryTag();
        String taskId = new String(message.getBody(), StandardCharsets.UTF_8);
        try {
            taskService.executeTask(taskId);
            channel.basicAck(deliveryTag, false);
        } catch (Exception e) {
            log.error("任务消息处理失败，拒绝并进入死信队列 taskId={}", taskId, e);
            channel.basicNack(deliveryTag, false, false);
        }
    }
}
