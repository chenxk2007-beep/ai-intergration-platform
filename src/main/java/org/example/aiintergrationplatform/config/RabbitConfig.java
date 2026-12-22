package org.example.aiintergrationplatform.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ 任务派发拓扑（高可靠投递）：
 *   持久化交换机/队列 + 消息持久化 + 发布确认（publisher-confirm）+ 手动 ack + 失败入死信队列（DLX/DLQ）
 */
@Configuration
public class RabbitConfig {

    public static final String TASK_EXCHANGE = "task.exchange";
    public static final String TASK_DISPATCH_QUEUE = "task.dispatch.queue";
    public static final String TASK_DISPATCH_ROUTING_KEY = "task.dispatch";

    public static final String TASK_DLX_EXCHANGE = "task.dlx.exchange";
    public static final String TASK_DLQ = "task.dlq";
    public static final String TASK_DLQ_ROUTING_KEY = "task.dlq";

    @Bean
    public DirectExchange taskExchange() {
        return new DirectExchange(TASK_EXCHANGE, true, false);
    }

    /** 派发队列：消费失败（nack 不重新入队）→ 自动路由到死信交换机 */
    @Bean
    public Queue taskDispatchQueue() {
        return QueueBuilder.durable(TASK_DISPATCH_QUEUE)
                .deadLetterExchange(TASK_DLX_EXCHANGE)
                .deadLetterRoutingKey(TASK_DLQ_ROUTING_KEY)
                .build();
    }

    @Bean
    public Binding taskDispatchBinding() {
        return BindingBuilder.bind(taskDispatchQueue()).to(taskExchange()).with(TASK_DISPATCH_ROUTING_KEY);
    }

    @Bean
    public DirectExchange taskDlxExchange() {
        return new DirectExchange(TASK_DLX_EXCHANGE, true, false);
    }

    @Bean
    public Queue taskDlq() {
        return QueueBuilder.durable(TASK_DLQ).build();
    }

    @Bean
    public Binding taskDlqBinding() {
        return BindingBuilder.bind(taskDlq()).to(taskDlxExchange()).with(TASK_DLQ_ROUTING_KEY);
    }
}
