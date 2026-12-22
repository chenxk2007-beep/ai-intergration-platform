package org.example.aiintergrationplatform.messaging;

import org.example.aiintergrationplatform.config.RabbitConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * 任务消息发布者（高可靠投递的生产端）：
 *   - 消息持久化（MessageDeliveryMode.PERSISTENT）
 *   - 发布确认（publisher-confirm-type: correlated）：Broker ack 没到 / nack → 记 error 日志
 *   - 无法路由 returns 回调
 */
@Component
public class TaskMessagePublisher {

    private static final Logger log = LoggerFactory.getLogger(TaskMessagePublisher.class);

    private final RabbitTemplate rabbitTemplate;

    public TaskMessagePublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
        this.rabbitTemplate.setConfirmCallback((correlationData, ack, cause) -> {
            if (!ack) {
                log.error("任务消息未被 Broker 确认：id={}, cause={}",
                        correlationData == null ? null : correlationData.getId(), cause);
            }
        });
        this.rabbitTemplate.setReturnsCallback(returned ->
                log.error("任务消息无法路由被退回：{}", returned));
    }

    /** 发布 taskId 到任务派发队列（send + CorrelationData 做发布确认） */
    public void publish(String taskId) {
        Message message = MessageBuilder
                .withBody(taskId.getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_TEXT_PLAIN)
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(taskId)
                .build();
        CorrelationData correlationData = new CorrelationData(taskId);
        rabbitTemplate.send(RabbitConfig.TASK_EXCHANGE, RabbitConfig.TASK_DISPATCH_ROUTING_KEY,
                message, correlationData);
    }
}
