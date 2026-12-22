package org.example.aiintergrationplatform.provider;

/**
 * 模型提供方调用异常。
 * retryable = true  ：换一家提供方可能就好（超时 / 网络 / 429 / 5xx）→ 降级链继续试下一家
 * retryable = false ：换一家也没用（400 参数错 / 401 认证错）→ 直接失败
 */
public class ProviderException extends RuntimeException {

    private final boolean retryable;

    public ProviderException(String message, boolean retryable) {
        super(message);
        this.retryable = retryable;
    }

    public boolean isRetryable() {
        return retryable;
    }
}
