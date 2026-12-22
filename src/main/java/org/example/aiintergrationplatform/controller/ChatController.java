package org.example.aiintergrationplatform.controller;

import org.example.aiintergrationplatform.common.ApiResponse;
import org.example.aiintergrationplatform.dto.ChatRequest;
import org.example.aiintergrationplatform.dto.ChatResponse;
import org.example.aiintergrationplatform.dto.ModelOption;
import org.example.aiintergrationplatform.service.ChatService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

/**
 * 调试台接口（契约 04-chat.md）：
 *   GET  /api/v1/models        模型下拉选项
 *   POST /api/v1/chat          普通对话
 *   POST /api/v1/chat/stream   流式对话（SSE）
 * 全部需要 X-Api-Key。
 */
@RestController
@RequestMapping("/api/v1")
public class ChatController {

    private static final String API_KEY_HEADER = "X-Api-Key";

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    /** GET /api/v1/models */
    @GetMapping("/models")
    public ApiResponse<List<ModelOption>> models(
            @RequestHeader(value = API_KEY_HEADER, required = false) String apiKey) {
        return ApiResponse.ok(chatService.listModels(apiKey));
    }

    /** POST /api/v1/chat */
    @PostMapping("/chat")
    public ApiResponse<ChatResponse> chat(
            @RequestHeader(value = API_KEY_HEADER, required = false) String apiKey,
            @RequestBody ChatRequest request) {
        return ApiResponse.ok(chatService.chat(apiKey, request));
    }

    /** POST /api/v1/chat/stream（SSE：delta / done / error） */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(
            @RequestHeader(value = API_KEY_HEADER, required = false) String apiKey,
            @RequestBody ChatRequest request) {
        return chatService.stream(apiKey, request);
    }
}
