package org.example.aiintergrationplatform.controller;

import org.example.aiintergrationplatform.common.ApiResponse;
import org.example.aiintergrationplatform.dto.ApiKeyView;
import org.example.aiintergrationplatform.service.ApiKeyService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 密钥管理接口（管理员）。对应契约 01-keys.md 的 4 个接口：
 *
 *   GET  /api/v1/admin/keys                    列表
 *   POST /api/v1/admin/keys?name=&quota=       新建
 *   POST /api/v1/admin/keys/{id}/enabled?enabled=  启用/禁用
 *   POST /api/v1/admin/keys/{id}/reset         重置用量
 */
@RestController
@RequestMapping("/api/v1/admin/keys")
public class AdminKeyController {

    private final ApiKeyService apiKeyService;

    public AdminKeyController(ApiKeyService apiKeyService) {
        this.apiKeyService = apiKeyService;
    }

    /** 2.1 获取密钥列表 */
    @GetMapping
    public ApiResponse<List<ApiKeyView>> listKeys() {
        return ApiResponse.ok(apiKeyService.listAll());
    }

    /** 2.2 新建密钥（name 必填；quota 可省，默认 1000000） */
    @PostMapping
    public ApiResponse<ApiKeyView> createKey(@RequestParam String name,
                                             @RequestParam(defaultValue = "1000000") long quota) {
        return ApiResponse.ok(apiKeyService.create(name, quota));
    }

    /** 2.3 启用 / 禁用 */
    @PostMapping("/{id}/enabled")
    public ApiResponse<ApiKeyView> setEnabled(@PathVariable Long id,
                                              @RequestParam boolean enabled) {
        return ApiResponse.ok(apiKeyService.setEnabled(id, enabled));
    }

    /** 2.4 重置用量 */
    @PostMapping("/{id}/reset")
    public ApiResponse<ApiKeyView> resetUsage(@PathVariable Long id) {
        return ApiResponse.ok(apiKeyService.resetUsage(id));
    }
}
