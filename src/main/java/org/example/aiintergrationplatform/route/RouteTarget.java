package org.example.aiintergrationplatform.route;

import org.example.aiintergrationplatform.provider.ChatProvider;

/**
 * 降级链上的一个候选目标：某家提供方 + 它要用的模型名。
 */
public record RouteTarget(ChatProvider provider, String model) {
}
