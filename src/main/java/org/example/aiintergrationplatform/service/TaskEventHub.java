package org.example.aiintergrationplatform.service;

import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * SSE 连接登记处：taskId -> 多个 SseEmitter。
 *
 * 状态变化时由 TaskService 调 publish 推事件：
 *   state / done / error + 每 10 秒一次 heartbeat
 */
@Component
public class TaskEventHub {

    private final Map<String, CopyOnWriteArrayList<SseEmitter>> emitters = new ConcurrentHashMap<>();

    /** 登记一个 SSE 连接 */
    public void subscribe(String taskId, SseEmitter emitter) {
        emitters.computeIfAbsent(taskId, k -> new CopyOnWriteArrayList<>()).add(emitter);
        emitter.onCompletion(() -> remove(taskId, emitter));
        emitter.onTimeout(() -> {
            remove(taskId, emitter);
            try {
                emitter.complete();
            } catch (Exception ignored) {
            }
        });
        emitter.onError(e -> remove(taskId, emitter));
    }

    /** 给单个连接发一个事件（用于建立连接时先推当前状态） */
    public void sendTo(SseEmitter emitter, String event, Object data) {
        try {
            emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            // 连接已断开，忽略
        }
    }

    /** 给某任务的所有连接广播事件 */
    public void publish(String taskId, String event, Object data) {
        CopyOnWriteArrayList<SseEmitter> list = emitters.get(taskId);
        if (list == null) {
            return;
        }
        for (SseEmitter emitter : list) {
            try {
                emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
            } catch (IOException | IllegalStateException e) {
                remove(taskId, emitter);
            }
        }
    }

    /** 结束某任务的所有 SSE 连接 */
    public void close(String taskId) {
        CopyOnWriteArrayList<SseEmitter> list = emitters.remove(taskId);
        if (list == null) {
            return;
        }
        for (SseEmitter emitter : list) {
            try {
                emitter.complete();
            } catch (Exception ignored) {
            }
        }
    }

    private void remove(String taskId, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> list = emitters.get(taskId);
        if (list != null) {
            list.remove(emitter);
            if (list.isEmpty()) {
                emitters.remove(taskId, list);
            }
        }
    }

    /** 心跳：每 10 秒给所有还在连接的客户端发一次 heartbeat（已确认 10s） */
    @Scheduled(fixedDelay = 10_000)
    public void heartbeat() {
        for (Map.Entry<String, CopyOnWriteArrayList<SseEmitter>> entry : emitters.entrySet()) {
            for (SseEmitter emitter : entry.getValue()) {
                try {
                    emitter.send(SseEmitter.event().name("heartbeat").data(Map.of(), MediaType.APPLICATION_JSON));
                } catch (IOException | IllegalStateException e) {
                    remove(entry.getKey(), emitter);
                }
            }
        }
    }
}
