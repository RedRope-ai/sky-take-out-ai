package com.sky.pay.impl;

import com.alibaba.fastjson.JSONObject;
import com.sky.exception.OrderBusinessException;
import com.sky.pay.PayService;
import com.sky.utils.WeChatPayUtil;
import com.sky.vo.OrderPaymentVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * 真实微信支付。mock-enabled 未配置或为 false 时生效。
 */
@Service
@ConditionalOnProperty(prefix = "sky.wechat", name = "mock-enabled", havingValue = "false", matchIfMissing = true)
public class WeChatPayServiceImpl implements PayService {

    @Autowired
    private WeChatPayUtil weChatPayUtil;

    /**
     * 调用微信 JSAPI 下单。金额仍使用原有的 0.01，不改变既有支付行为。
     */
    @Override
    public OrderPaymentVO pay(String orderNumber, BigDecimal amount, String description, String openid) throws Exception {
        JSONObject jsonObject = weChatPayUtil.pay(
                orderNumber,
                new BigDecimal(0.01),
                description,
                openid
        );

        if (jsonObject.getString("code") != null && jsonObject.getString("code").equals("ORDERPAID")) {
            throw new OrderBusinessException("该订单已支付");
        }

        OrderPaymentVO vo = jsonObject.toJavaObject(OrderPaymentVO.class);
        vo.setPackageStr(jsonObject.getString("package"));
        return vo;
    }

    /**
     * 调用微信退款。金额仍由调用方传入，当前业务保持 0.01。
     */
    @Override
    public String refund(String outTradeNo, String outRefundNo, BigDecimal refundAmount, BigDecimal totalAmount) throws Exception {
        return weChatPayUtil.refund(outTradeNo, outRefundNo, refundAmount, totalAmount);
    }
}
