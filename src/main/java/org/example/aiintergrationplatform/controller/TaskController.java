package org.example.aiintergrationplatform.controller;

import org.example.aiintergrationplatform.common.ApiResponse;
import org.example.aiintergrationplatform.common.PageResult;
import org.example.aiintergrationplatform.domain.TaskState;
import org.example.aiintergrationplatform.dto.StateHistoryView;
import org.example.aiintergrationplatform.dto.SubmitTaskRequest;
import org.example.aiintergrationplatform.dto.TaskView;
import org.example.aiintergrationplatform.entity.AiTask;
import org.example.aiintergrationplatform.service.TaskEventHub;
import org.example.aiintergrationplatform.service.TaskService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

/**
 * 任务接口（业务方，全部需要 X-Api-Key，只能看/操作本密钥的任务）。
 * 对应契约 03-tasks.md 3.1 ~ 3.6。
 */
@RestController
@RequestMapping("/api/v1/tasks")
public class TaskController {

    private static final String API_KEY_HEADER = "X-Api-Key";
    /** SSE 连接最长 30 分钟 */
    private static final long SSE_TIMEOUT_MS = 30 * 60 * 1000L;

    private final TaskService taskService;
    private final TaskEventHub taskEventHub;

    public TaskController(TaskService taskService, TaskEventHub taskEventHub) {
        this.taskService = taskService;
        this.taskEventHub = taskEventHub;
    }

    /** 3.1 提交任务 */
    @PostMapping
    public ApiResponse<TaskView> submit(
            @RequestHeader(value = API_KEY_HEADER, required = false) String apiKey,
            @RequestBody SubmitTaskRequest request) {
        return ApiResponse.ok(taskService.submit(apiKey, request == null ? null : request.goal()));
    }

    /** 3.2 任务列表（分页 + 可选 state 筛选） */
    @GetMapping
    public ApiResponse<PageResult<TaskView>> list(
            @RequestHeader(value = API_KEY_HEADER, required = false) String apiKey,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String state) {
        return ApiResponse.ok(taskService.listOwned(apiKey, page, size, state));
    }

    /** 3.3 单个任务详情 */
    @GetMapping("/{taskId}")
    public ApiResponse<TaskView> detail(
            @RequestHeader(value = API_KEY_HEADER, required = false) String apiKey,
            @PathVariable String taskId) {
        return ApiResponse.ok(taskService.detailOwned(apiKey, taskId));
    }

    /** 3.4 状态流转历史 */
    @GetMapping("/{taskId}/history")
    public ApiResponse<List<StateHistoryView>> history(
            @RequestHeader(value = API_KEY_HEADER, required = false) String apiKey,
            @PathVariable String taskId) {
        return ApiResponse.ok(taskService.historyOwned(apiKey, taskId));
    }

    /** 3.6 取消任务 */
    @PostMapping("/{taskId}/cancel")
    public ApiResponse<TaskView> cancel(
            @RequestHeader(value = API_KEY_HEADER, required = false) String apiKey,
            @PathVariable String taskId) {
        return ApiResponse.ok(taskService.cancel(apiKey, taskId));
    }

    /** 3.5 订阅任务状态变化（SSE）：state / heartbeat(10s) / done；终态推 done 后关闭 */
    @GetMapping("/{taskId}/events")
    public SseEmitter events(
            @RequestHeader(value = API_KEY_HEADER, required = false) String apiKey,
            @PathVariable String taskId) {
        AiTask task = taskService.requireOwnedTask(apiKey, taskId);

        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        taskEventHub.subscribe(taskId, emitter);

        TaskView view = TaskView.from(task);
        TaskState st = TaskState.parse(task.getState());
        if (st != null && st.isTerminal()) {
            // 已经是终态：直接推 done 并关闭
            taskEventHub.sendTo(emitter, "done", view);
            taskEventHub.close(taskId);
        } else {
            // 建立连接时先推一次当前状态
            taskEventHub.sendTo(emitter, "state", view);
        }
        return emitter;
    }
}
