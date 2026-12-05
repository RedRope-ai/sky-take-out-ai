package com.sky.pay;

import com.sky.vo.OrderPaymentVO;

import java.math.BigDecimal;

/**
 * 支付能力。由配置决定注入真实微信支付或模拟支付。
 */
public interface PayService {

    /**
     * 发起支付，返回小程序调起支付所需参数
     *
     * @param orderNumber 商户订单号
     * @param amount      支付金额，单位元
     * @param description 商品描述
     * @param openid      微信用户openid
     * @return
     */
    OrderPaymentVO pay(String orderNumber, BigDecimal amount, String description, String openid) throws Exception;

    /**
     * 退款
     *
     * @param outTradeNo   商户订单号
     * @param outRefundNo  商户退款单号
     * @param refundAmount 退款金额，单位元
     * @param totalAmount  原订单金额，单位元
     * @return
     */
    String refund(String outTradeNo, String outRefundNo, BigDecimal refundAmount, BigDecimal totalAmount) throws Exception;
}
