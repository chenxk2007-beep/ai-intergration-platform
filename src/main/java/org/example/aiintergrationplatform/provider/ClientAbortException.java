package org.example.aiintergrationplatform.provider;

/**
 * 客户端已断开（用户点“停止”/关闭页面）时，从 SSE 发送回调里抛出的非受检异常，
 * 用来打断提供方的流式循环（已产生的 token 由 ChatService 记 CLIENT_ABORTED）。
 */
public class ClientAbortException extends RuntimeException {

    public ClientAbortException(Throwable cause) {
        super("客户端已断开", cause);
    }
}
