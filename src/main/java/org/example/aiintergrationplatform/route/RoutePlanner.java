package org.example.aiintergrationplatform.route;

import org.example.aiintergrationplatform.common.BizException;
import org.example.aiintergrationplatform.provider.ChatProvider;
import org.example.aiintergrationplatform.provider.ChatProviderRegistry;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 路由规划：把“请求的模型”排成一条降级链（候选列表，顺序 = 尝试顺序）。
 *
 *   1. 没指定 model        → 所有提供方按 priority 升序，各用第一个模型
 *   2. model 属于某家       → 该家(指定模型) 排第一，其余提供方按 priority 兜底（用各自第一个模型=轻量备用）
 *   3. 测试用特殊模型：
 *        mock-fail      → 第一家先用 mock-fail 模拟失败，其余提供方兜底（演示降级）
 *        mock-fail-all  → 所有提供方都用 mock-fail（演示全挂 → 503）
 */
@Component
public class RoutePlanner {

    private final ChatProviderRegistry registry;

    public RoutePlanner(ChatProviderRegistry registry) {
        this.registry = registry;
    }

    public List<RouteTarget> plan(String requestedModel) {
        List<ChatProvider> providers = registry.all();   // 已按 priority 升序
        List<RouteTarget> candidates = new ArrayList<>();

        if (requestedModel == null || requestedModel.isBlank()) {
            for (ChatProvider p : providers) {
                candidates.add(new RouteTarget(p, p.models().get(0)));
            }
            return candidates;
        }

        if ("mock-fail-all".equals(requestedModel)) {
            for (ChatProvider p : providers) {
                candidates.add(new RouteTarget(p, "mock-fail"));
            }
            return candidates;
        }

        if ("mock-fail".equals(requestedModel)) {
            boolean first = true;
            for (ChatProvider p : providers) {
                candidates.add(new RouteTarget(p, first ? "mock-fail" : p.models().get(0)));
                first = false;
            }
            return candidates;
        }

        ChatProvider primary = null;
        for (ChatProvider p : providers) {
            if (p.models().contains(requestedModel)) {
                primary = p;
                break;
            }
        }
        if (primary == null) {
            throw BizException.badRequest("未知模型：" + requestedModel);
        }
        candidates.add(new RouteTarget(primary, requestedModel));
        for (ChatProvider p : providers) {
            if (p != primary) {
                candidates.add(new RouteTarget(p, p.models().get(0)));
            }
        }
        return candidates;
    }
}
