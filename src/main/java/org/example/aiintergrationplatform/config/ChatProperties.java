package org.example.aiintergrationplatform.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 调试台可用模型列表（application.yaml 的 chat.models）。
 */
@Component
@ConfigurationProperties(prefix = "chat")
public class ChatProperties {

    private List<String> models = new ArrayList<>();

    public List<String> getModels() {
        return models;
    }

    public void setModels(List<String> models) {
        this.models = models;
    }
}
