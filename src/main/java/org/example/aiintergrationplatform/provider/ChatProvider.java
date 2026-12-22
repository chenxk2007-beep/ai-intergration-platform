package org.example.aiintergrationplatform.provider;

import org.example.aiintergrationplatform.dto.ChatRequest;

import java.util.List;
import java.util.function.Consumer;

/**
 * 统一的模型提供方接口（协议转换层的抽象）。
 *
 * 业务层（ChatService）只依赖这个接口，不关心背后是 Mock 还是 OpenAI 兼容厂商；
 * 换厂商 = 加一个 Provider 实现 / 改配置，调用方零改动。
 */
public interface ChatProvider {

    /** 提供方名称（如 mock / deepseek） */
    String name();

    /** 该提供方支持的模型名列表 */
    List<String> models();

    /** 非流式调用；失败抛 ProviderException */
    ChatCompletion complete(String model, ChatRequest request);

    /** 流式调用：每生成一小块回调 onDelta；返回完整文本与用量；失败抛 ProviderException */
    ChatCompletion stream(String model, ChatRequest request, Consumer<String> onDelta);
}
