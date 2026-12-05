package com.sky.pay.impl;

import com.alibaba.fastjson.JSONObject;
import com.sky.pay.PayService;
import com.sky.properties.WeChatProperties;
import com.sky.service.OrderService;
import com.sky.vo.OrderPaymentVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Date;
import java.util.UUID;

/**
 * 模拟支付。不访问微信，不读取商户证书。仅 mock-enabled=true 时生效。
 */
@Service
@Slf4j
@ConditionalOnProperty(prefix = "sky.wechat", name = "mock-enabled", havingValue = "true")
public class MockPayServiceImpl implements PayService {

    @Autowired
    private WeChatProperties weChatProperties;

    @Autowired
    private TaskScheduler taskScheduler;

    @Autowired
    @Lazy
    private OrderService orderService;

    /**
     * 返回结构完整的模拟支付参数，并按配置延迟触发支付成功。
     */
    @Override
    public OrderPaymentVO pay(String orderNumber, BigDecimal amount, String description, String openid) {
        String nonceStr = UUID.randomUUID().toString().replace("-", "");
        OrderPaymentVO vo = OrderPaymentVO.builder()
                .timeStamp(String.valueOf(System.currentTimeMillis() / 1000))
                .nonceStr(nonceStr)
                .packageStr("prepay_id=mock_" + orderNumber)
                .signType("MOCK")
                .paySign("MOCK_SIGN")
                .build();

        log.info("[MOCK] 发起支付，订单号={}，金额={}", orderNumber, amount);

        long delay = weChatProperties.getMockPayDelayMs() == null ? 1000L : weChatProperties.getMockPayDelayMs();
        if (delay > 0) {
            log.info("[MOCK] {}ms 后模拟支付回调，订单号={}，金额={}", delay, orderNumber, amount);
            taskScheduler.schedule(new Runnable() {
                @Override
                public void run() {
                    try {
                        log.info("[MOCK] 模拟支付回调，订单号={}，金额={}", orderNumber, amount);
                        orderService.paySuccess(orderNumber);
                    } catch (Exception e) {
                        log.error("[MOCK] 模拟支付回调失败，订单号={}，金额={}", orderNumber, amount, e);
                    }
                }
            }, new Date(System.currentTimeMillis() + delay));
        }
        return vo;
    }

    /**
     * 不发起外部请求，直接返回退款成功报文。
     */
    @Override
    public String refund(String outTradeNo, String outRefundNo, BigDecimal refundAmount, BigDecimal totalAmount) {
        log.info("[MOCK] 退款成功，订单号={}，退款金额={}", outTradeNo, refundAmount);
        JSONObject jsonObject = new JSONObject();
        jsonObject.put("code", "SUCCESS");
        jsonObject.put("message", "MOCK REFUND SUCCESS");
        jsonObject.put("out_refund_no", outRefundNo);
        return jsonObject.toJSONString();
    }
}
