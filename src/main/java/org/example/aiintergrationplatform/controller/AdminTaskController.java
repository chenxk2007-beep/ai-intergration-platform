package org.example.aiintergrationplatform.controller;

import org.example.aiintergrationplatform.common.ApiResponse;
import org.example.aiintergrationplatform.common.PageResult;
import org.example.aiintergrationplatform.dto.StateHistoryView;
import org.example.aiintergrationplatform.dto.TaskView;
import org.example.aiintergrationplatform.service.TaskService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理员任务接口：看所有密钥的任务（对应契约 03-tasks.md 3.7）。
 * 注：管理接口还未加管理员鉴权（全局缺口）。
 */
@RestController
@RequestMapping("/api/v1/admin/tasks")
public class AdminTaskController {

    private final TaskService taskService;

    public AdminTaskController(TaskService taskService) {
        this.taskService = taskService;
    }

    /** 3.7.1 管理员分页查询全部任务（可选 state / apiKeyId 筛选） */
    @GetMapping
    public ApiResponse<PageResult<TaskView>> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) Long apiKeyId) {
        return ApiResponse.ok(taskService.listAll(page, size, state, apiKeyId));
    }

    /** 3.7.2 管理员查看任意任务详情 */
    @GetMapping("/{taskId}")
    public ApiResponse<TaskView> detail(@PathVariable String taskId) {
        return ApiResponse.ok(taskService.detailAdmin(taskId));
    }

    /** 3.7.3 管理员查看任意任务历史 */
    @GetMapping("/{taskId}/history")
    public ApiResponse<List<StateHistoryView>> history(@PathVariable String taskId) {
        return ApiResponse.ok(taskService.historyAdmin(taskId));
    }
}
