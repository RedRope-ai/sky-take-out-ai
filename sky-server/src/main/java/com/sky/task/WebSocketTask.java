package com.sky.task;

import com.sky.websocket.WebSocketServer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Component
public class WebSocketTask {
    @Autowired
    private WebSocketServer webSocketServer;

    /**
     * 原课程示例：每隔5秒群发一条测试文本。
     * 管理端会把每条 WebSocket 消息当成 JSON 解析，这条非 JSON 心跳会导致前端报错；
     * 现网只需要「来单提醒/催单」两类真实消息，故停用该定时任务。
     */
    // @Scheduled(cron = "0/5 * * * * ?")
    public void sendMessageToClient() {
        // webSocketServer.sendToAllClient("这是来自服务端的消息：" + DateTimeFormatter.ofPattern("HH:mm:ss").format(LocalDateTime.now()));
    }
}
