package com.sky.agent.export;

/**
 * 同一次请求里，工具生成的报表交给聊天响应，而不是写进模型回答。
 */
public final class ExportCapture {

    private static final ThreadLocal<ExportFileStore.Ticket> CURRENT = new ThreadLocal<>();

    private ExportCapture() {
    }

    public static void remember(ExportFileStore.Ticket ticket) {
        CURRENT.set(ticket);
    }

    public static ExportFileStore.Ticket take() {
        ExportFileStore.Ticket ticket = CURRENT.get();
        CURRENT.remove();
        return ticket;
    }

    public static void clear() {
        CURRENT.remove();
    }
}
