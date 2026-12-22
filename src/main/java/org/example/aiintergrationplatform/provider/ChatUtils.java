package org.example.aiintergrationplatform.provider;

import org.example.aiintergrationplatform.dto.ChatMessage;
import org.example.aiintergrationplatform.dto.ChatRequest;

/**
 * Provider 共用的小工具。
 */
public final class ChatUtils {

    private ChatUtils() {
    }

    /** 取 messages 里最后一条 user 消息的内容 */
    public static String lastUserContent(ChatRequest request) {
        String last = "";
        if (request == null || request.messages() == null) {
            return last;
        }
        for (ChatMessage m : request.messages()) {
            if (m != null && "user".equals(m.role()) && m.content() != null) {
                last = m.content();
            }
        }
        return last;
    }

    /** 粗估 token：中文约 2 字符 / token */
    public static int estimateTokens(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return (text.length() + 1) / 2;
    }

    /** Mock 模型的模拟回复文本 */
    public static String mockReply(String model, String content) {
        return "【模拟回答 · " + model + "】针对「" + content
                + "」：这是一段由 mock 模型生成的演示回复，用于跑通对话接口与记账流程。";
    }
}
