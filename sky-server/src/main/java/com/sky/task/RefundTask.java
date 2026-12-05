package com.sky.task;

import com.sky.service.RefundTaskService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每 30 秒扫描待退款任务。类名按收尾说明使用 RefundTask，避免和业务服务重名。
 */
@Component
@Slf4j
public class RefundTask {

    @Autowired
    private RefundTaskService refundTaskService;

    @Scheduled(cron = "0/30 * * * * ?")
    public void processRefund() {
        log.debug("扫描待退款任务");
        refundTaskService.processDue();
    }
}
