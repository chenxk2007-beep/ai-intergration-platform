package org.example.aiintergrationplatform.dto;

/**
 * 模型下拉选项（契约 04-chat.md 2.3 GET /api/v1/models）。
 */
public record ModelOption(String name, String provider) {
}
