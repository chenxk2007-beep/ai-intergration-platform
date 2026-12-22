package org.example.aiintergrationplatform.dto;

/**
 * 一条对话消息（契约 04-chat.md 1.1）：role = system / user / assistant
 */
public record ChatMessage(String role, String content) {
}
