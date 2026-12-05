package com.sky.service;

import com.sky.entity.OrderRefundTask;
import com.sky.entity.Orders;
import com.sky.mapper.OrderMapper;
import com.sky.mapper.OrderRefundTaskMapper;
import com.sky.pay.PayService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 事务外执行退款。退款单号固定为订单号 + "_R"，重复调用由支付侧幂等。
 */
@Service
@Slf4j
public class RefundTaskService {

    private static final int BATCH = 20;
    private static final int MAX_RETRY = 5;

    @Autowired
    private OrderRefundTaskMapper orderRefundTaskMapper;
    @Autowired
    private OrderMapper orderMapper;
    @Autowired
    private PayService payService;
    @Autowired
    @Lazy
    private RefundTaskService self;

    public void processDue() {
        List<OrderRefundTask> tasks = orderRefundTaskMapper.listDue(LocalDateTime.now(), BATCH);
        if (tasks == null || tasks.isEmpty()) {
            return;
        }
        for (int i = 0; i < tasks.size(); i++) {
            OrderRefundTask task = tasks.get(i);
            try {
                handle(task);
            } catch (Exception ex) {
                log.error("退款任务处理失败，任务id={}", task.getId(), ex);
            }
        }
    }

    private void handle(OrderRefundTask task) throws Exception {
        try {
            payService.refund(task.getOrderNumber(), task.getOrderNumber() + "_R", task.getAmount(), task.getAmount());
        } catch (Exception ex) {
            self.markRetry(task, ex);
            return;
        }
        self.markSuccess(task);
    }

    @Transactional
    public void markSuccess(OrderRefundTask task) {
        task.setStatus(OrderRefundTask.SUCCESS);
        orderRefundTaskMapper.update(task);
        Orders orders = new Orders();
        orders.setId(task.getOrderId());
        orders.setPayStatus(Orders.REFUND);
        orderMapper.update(orders);
    }

    @Transactional
    public void markRetry(OrderRefundTask task, Exception ex) {
        int count = task.getRetryCount() == null ? 0 : task.getRetryCount();
        count = count + 1;
        task.setRetryCount(count);
        task.setLastError(cut(ex));
        if (count >= MAX_RETRY) {
            task.setStatus(OrderRefundTask.FAILED);
            orderRefundTaskMapper.update(task);
            log.error("退款任务已失败，订单号={}，重试次数={}", task.getOrderNumber(), count);
            return;
        }
        task.setNextRetryTime(LocalDateTime.now().plusSeconds(delaySeconds(count)));
        orderRefundTaskMapper.update(task);
    }

    static long delaySeconds(int retryCount) {
        if (retryCount <= 1) {
            return 30L;
        }
        if (retryCount == 2) {
            return 60L;
        }
        if (retryCount == 3) {
            return 120L;
        }
        if (retryCount == 4) {
            return 300L;
        }
        return 600L;
    }

    private static String cut(Exception ex) {
        String msg = ex.getMessage();
        if (msg == null || msg.length() == 0) {
            msg = ex.getClass().getSimpleName();
        }
        if (msg.length() > 500) {
            return msg.substring(0, 500);
        }
        return msg;
    }
}
