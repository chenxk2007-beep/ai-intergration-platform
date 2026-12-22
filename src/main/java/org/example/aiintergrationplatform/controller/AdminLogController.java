package org.example.aiintergrationplatform.controller;

import org.example.aiintergrationplatform.common.ApiResponse;
import org.example.aiintergrationplatform.common.PageResult;
import org.example.aiintergrationplatform.dto.UsageLogView;
import org.example.aiintergrationplatform.service.UsageLogService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 调用日志接口（管理员）。对应契约 02-logs.md：
 *
 *   GET /api/v1/admin/logs?page=&size=&provider=&success=&apiKeyId=&startTime=&endTime=
 */
@RestController
@RequestMapping("/api/v1/admin/logs")
public class AdminLogController {

    private final UsageLogService usageLogService;

    public AdminLogController(UsageLogService usageLogService) {
        this.usageLogService = usageLogService;
    }

    /** 分页 + 多条件查询调用日志 */
    @GetMapping
    public ApiResponse<PageResult<UsageLogView>> listLogs(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String provider,
            @RequestParam(required = false) Boolean success,
            @RequestParam(required = false) Long apiKeyId,
            @RequestParam(required = false) String startTime,
            @RequestParam(required = false) String endTime) {
        return ApiResponse.ok(usageLogService.query(page, size, provider, success, apiKeyId, startTime, endTime));
    }
}
