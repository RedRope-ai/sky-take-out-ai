package com.sky.task;

import com.sky.entity.Orders;
import com.sky.mapper.OrderMapper;
import com.sky.utils.RedisLockUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Component
@Slf4j
public class OrderTask {

    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("yyyyMMddHHmm");

    private final OrderMapper orderMapper;
    private final RedisLockUtil redisLockUtil;

    public OrderTask(OrderMapper orderMapper, RedisLockUtil redisLockUtil) {
        this.orderMapper = orderMapper;
        this.redisLockUtil = redisLockUtil;
    }

    @Scheduled(cron = "0 * * * * ?")//每分钟执行一次
    public void processTimeoutOrders() {
        String key = "lock:task:order:timeout:" + LocalDateTime.now().format(MINUTE);
        String token = redisLockUtil.tryLock(key, 10);
        if (token == null) {
            log.debug("未拿到超时订单锁 {}", key);
            return;
        }
        try {
            log.info("定时处理超时订单：{}", LocalDateTime.now());
            LocalDateTime time = LocalDateTime.now().plusMinutes(-15);
            List<Orders> ordersList = orderMapper.getByStatusAndOrderTimeLT(Orders.PENDING_PAYMENT, time);
            if (ordersList != null && ordersList.size() > 0) {
                for (Orders orders : ordersList) {
                    orders.setStatus(Orders.CANCELLED);
                    orders.setCancelReason("订单超时，自动取消");
                    orders.setCancelTime(LocalDateTime.now());
                    orderMapper.update(orders);
                }
            }
        } finally {
            redisLockUtil.unlock(key, token);
        }
    }

    @Scheduled(cron = "0 */10 * * * ?") // 每 10 分钟扫描一次派送超时
    public void processDeliveryOrder() {
        String key = "lock:task:order:delivery:" + LocalDateTime.now().format(MINUTE);
        String token = redisLockUtil.tryLock(key, 15);
        if (token == null) {
            log.debug("未拿到派送超时锁 {}", key);
            return;
        }
        try {
            log.info("定时处理派送中的订单：{}", LocalDateTime.now());
            LocalDateTime now = LocalDateTime.now();
            LocalDateTime time = now.plusMinutes(-60);
            List<Orders> ordersList = orderMapper.getByStatusAndDeliveryTimeLT(Orders.DELIVERY_IN_PROGRESS, time);
            if (ordersList != null && ordersList.size() > 0) {
                for (Orders orders : ordersList) {
                    orders.setStatus(Orders.COMPLETED);
                    orderMapper.update(orders);
                }
            }

            // 兼容旧数据：派送中但从未写入 delivery_time，按下单超过 120 分钟兜底完成
            LocalDateTime legacyTime = now.plusMinutes(-120);
            List<Orders> legacyList = orderMapper.getByStatusAndOrderTimeLT(Orders.DELIVERY_IN_PROGRESS, legacyTime);
            if (legacyList != null && legacyList.size() > 0) {
                for (Orders orders : legacyList) {
                    if (orders.getDeliveryTime() == null) {
                        orders.setStatus(Orders.COMPLETED);
                        orderMapper.update(orders);
                    }
                }
            }
        } finally {
            redisLockUtil.unlock(key, token);
        }
    }
}
