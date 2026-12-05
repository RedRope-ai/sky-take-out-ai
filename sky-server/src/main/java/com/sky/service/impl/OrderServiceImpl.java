package com.sky.service.impl;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.github.xiaoymin.knife4j.core.util.CollectionUtils;
import com.sky.constant.MessageConstant;
import com.sky.context.BaseContext;
import com.sky.dto.*;
import com.sky.entity.*;
import com.sky.exception.AddressBookBusinessException;
import com.sky.exception.OrderBusinessException;
import com.sky.mapper.OrderDetailMapper;
import com.sky.mapper.OrderMapper;
import com.sky.mapper.OrderRefundTaskMapper;
import com.sky.mapper.ShoppingCartMapper;
import com.sky.mapper.UserMapper;
import com.sky.pay.PayService;
import com.sky.properties.WeChatProperties;
import com.sky.result.PageResult;
import com.sky.service.OrderService;
import com.sky.utils.HttpClientUtil;
import com.sky.vo.OrderPaymentVO;
import com.sky.vo.OrderStatisticsVO;
import com.sky.vo.OrderSubmitVO;
import com.sky.vo.OrderVO;
import com.sky.websocket.WebSocketServer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.PostConstruct;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@Slf4j
public class OrderServiceImpl implements OrderService {
    @Autowired
    private OrderDetailMapper orderDetailMapper;
    @Autowired
    private AddressBookServiceImpl addressBookServiceImpl;
    @Autowired
    private ShoppingCartMapper shoppingCartMapper;
    @Autowired
    private OrderMapper orderMapper;
    @Autowired
    private OrderRefundTaskMapper orderRefundTaskMapper;
    @Autowired
    private UserMapper userMapper;
    @Autowired
    private PayService payService;
    @Autowired
    private WeChatProperties weChatProperties;
    @Autowired
    private WebSocketServer webSocketServer;

    private static final String GEOCODING_URL = "https://api.map.baidu.com/geocoding/v3";
    private static final String DRIVING_URL = "https://api.map.baidu.com/directionlite/v1/driving";

    @Value("${sky.shop.address}")
    private String shopAddress;

    /** 店铺坐标，配了就不用再解析地址 */
    @Value("${sky.shop.latitude:}")
    private String shopLatitude;

    @Value("${sky.shop.longitude:}")
    private String shopLongitude;

    /** 配送半径（米） */
    @Value("${sky.shop.delivery-radius:5000}")
    private int deliveryRadius;

    @Value("${sky.baidu.ak}")
    private String ak;

    /** 店铺坐标缓存（"lat,lng"） */
    private volatile String shopLngLat;

    /** 启动时解析一次，坐标配错了能早点在日志里看到 */
    @PostConstruct
    public void initShopCoordinate() {
        log.info("店铺地址：{}，坐标：{}，配送半径：{}米", shopAddress, getShopCoordinate(), deliveryRadius);
    }
    /**
     * 提交订单
     *
     * @param ordersSubmitDTO
     * @return
     */
    @Transactional
    @Override
    public OrderSubmitVO submitOrder(OrdersSubmitDTO ordersSubmitDTO) {
        // 获取地址信息
        AddressBook addressBook = addressBookServiceImpl.getById(ordersSubmitDTO.getAddressBookId());
        if (addressBook == null){
            throw new AddressBookBusinessException(MessageConstant.ADDRESS_BOOK_IS_NULL);
        }

        Long userId = BaseContext.getCurrentId();

        ShoppingCart shoppingCart = new ShoppingCart();
        shoppingCart.setUserId(userId);
        List<ShoppingCart> shoppingCartList = shoppingCartMapper.list(shoppingCart);

        if (shoppingCartList == null || shoppingCartList.size() == 0){
            throw new AddressBookBusinessException(MessageConstant.SHOPPING_CART_IS_NULL);
        }
        // 创建订单
        Orders orders = new Orders();
        BeanUtils.copyProperties(ordersSubmitDTO, orders);
        orders.setOrderTime(LocalDateTime.now());
        orders.setPayStatus(Orders.UN_PAID);
        orders.setNumber(String.valueOf(System.currentTimeMillis()));
        orders.setPhone(addressBook.getPhone());
        orders.setConsignee(addressBook.getConsignee());
        // 订单详情页面展示的配送地址，来源为地址簿（省 + 市 + 区 + 详细地址）
        String address = (addressBook.getProvinceName() == null ? "" : addressBook.getProvinceName())
                + (addressBook.getCityName() == null ? "" : addressBook.getCityName())
                + (addressBook.getDistrictName() == null ? "" : addressBook.getDistrictName())
                + (addressBook.getDetail() == null ? "" : addressBook.getDetail());
        orders.setAddress(address);

        // 送不到的单不该进系统：下单前校验配送范围
        checkOutOfRange(address);

        orders.setStatus(Orders.PENDING_PAYMENT);
        orders.setUserId(userId);


        orderMapper.insert(orders);

        List<OrderDetail> orderDetailList = new ArrayList<>();
        //向订单明细表插入n条数据
        for (ShoppingCart cart : shoppingCartList) {
            OrderDetail orderDetail = new OrderDetail();
            BeanUtils.copyProperties(cart, orderDetail);
            orderDetail.setOrderId(orders.getId());
            orderDetailList.add(orderDetail);
        }

        orderDetailMapper.insertBatch(orderDetailList);

        shoppingCartMapper.deleteByUserId(userId);

        OrderSubmitVO orderSubmitVO = OrderSubmitVO.builder()
                .id(orders.getId())
                .orderNumber(orders.getNumber())
                .orderAmount(orders.getAmount())
                .orderTime(orders.getOrderTime())
                .build();
        return orderSubmitVO;
    }

    /**
     * 订单支付
     *
     * @param ordersPaymentDTO
     * @return
     */
    @Override
    public OrderPaymentVO payment(OrdersPaymentDTO ordersPaymentDTO) throws Exception {
        Long userId = BaseContext.getCurrentId();
        User user = userMapper.getById(userId);

        // 真实支付仍使用 0.01；模拟支付使用订单真实金额并校验订单
        BigDecimal amount = new BigDecimal(0.01);
        if (Boolean.TRUE.equals(weChatProperties.getMockEnabled())) {
            Orders orders = checkPayableOrder(ordersPaymentDTO.getOrderNumber(), userId);
            amount = orders.getAmount();
        }

        return payService.pay(
                ordersPaymentDTO.getOrderNumber(),
                amount,
                "苍穹外卖订单",
                user.getOpenid()
        );
    }

    /**
     * 模拟支付手动确认。已支付时直接返回，避免重复推送。
     *
     * @param orderNumber
     */
    @Override
    public void mockPay(String orderNumber) {
        Long userId = BaseContext.getCurrentId();
        Orders orders = orderMapper.getByNumber(orderNumber);
        if (orders == null || orders.getUserId() == null || !orders.getUserId().equals(userId)) {
            throw new OrderBusinessException(MessageConstant.ORDER_NOT_FOUND);
        }
        if (Orders.PAID.equals(orders.getPayStatus())) {
            log.info("[MOCK] 重复回调，忽略，订单号={}", orderNumber);
            return;
        }
        if (!Orders.PENDING_PAYMENT.equals(orders.getStatus())) {
            throw new OrderBusinessException(MessageConstant.ORDER_STATUS_ERROR);
        }
        paySuccess(orderNumber);
    }

    /**
     * 校验待支付订单：存在、属于当前用户、未支付且状态为待付款
     */
    private Orders checkPayableOrder(String orderNumber, Long userId) {
        Orders orders = orderMapper.getByNumber(orderNumber);
        if (orders == null || orders.getUserId() == null || !orders.getUserId().equals(userId)) {
            throw new OrderBusinessException(MessageConstant.ORDER_NOT_FOUND);
        }
        if (Orders.PAID.equals(orders.getPayStatus())) {
            throw new OrderBusinessException("该订单已支付");
        }
        if (!Orders.PENDING_PAYMENT.equals(orders.getStatus())) {
            throw new OrderBusinessException(MessageConstant.ORDER_STATUS_ERROR);
        }
        return orders;
    }

    /**
     * 支付成功，修改订单状态
     *
     * @param outTradeNo
     */
    @Override
    public void paySuccess(String outTradeNo) {

        // 根据订单号查询订单
        Orders ordersDB = orderMapper.getByNumber(outTradeNo);
        if (ordersDB == null) {
            log.warn("支付回调订单不存在，订单号={}", outTradeNo);
            return;
        }
        if (Orders.PAID.equals(ordersDB.getPayStatus())) {
            String prefix = Boolean.TRUE.equals(weChatProperties.getMockEnabled()) ? "[MOCK]" : "[PAY]";
            log.info("{} 重复回调，忽略，订单号={}", prefix, outTradeNo);
            return;
        }

        Orders orders = Orders.builder()
                .id(ordersDB.getId())
                .status(Orders.TO_BE_CONFIRMED)
                .payStatus(Orders.PAID)
                .payMethod(ordersDB.getPayMethod())
                .checkoutTime(LocalDateTime.now())
                .build();

        int updated = orderMapper.updatePaid(orders);
        if (updated != 1) {
            String prefix = Boolean.TRUE.equals(weChatProperties.getMockEnabled()) ? "[MOCK]" : "[PAY]";
            log.info("{} 重复回调，忽略，订单号={}", prefix, outTradeNo);
            return;
        }

        Map map = new HashMap();
        map.put("type",1);
        map.put("orderId",ordersDB.getId());
        map.put("content","订单号：" + outTradeNo);

        String json = JSON.toJSONString(map);
        webSocketServer.sendToAllClient(json);
    }
    /**
     * 用户端订单分页查询
     *
     * @param pageNum
     * @param pageSize
     * @param status
     * @return
     */
    @Override
    public PageResult pageQuery4User(int pageNum, int pageSize, Integer status) {
        // 设置分页
        PageHelper.startPage(pageNum, pageSize);

        OrdersPageQueryDTO ordersPageQueryDTO = new OrdersPageQueryDTO();
        ordersPageQueryDTO.setUserId(BaseContext.getCurrentId());
        ordersPageQueryDTO.setStatus(status);

        // 分页条件查询
        Page<Orders> page = orderMapper.pageQuery(ordersPageQueryDTO);

        List<OrderVO> list = new ArrayList();

        // 查询出订单明细，并封装入OrderVO进行响应
        if (page != null && page.getTotal() > 0) {
            for (Orders orders : page) {
                Long orderId = orders.getId();// 订单id

                // 查询订单明细
                List<OrderDetail> orderDetails = orderDetailMapper.getByOrderId(orderId);

                OrderVO orderVO = new OrderVO();
                BeanUtils.copyProperties(orders, orderVO);
                orderVO.setOrderDetailList(orderDetails);

                list.add(orderVO);
            }
        }
        return new PageResult(page.getTotal(), list);
    }
    /**
     * 查询订单详情
     *
     * @param id
     * @return
     */
    @Override
    public OrderVO details(Long id) {
        // 根据id查询订单
        Orders orders = orderMapper.getById(id);

        // 查询该订单对应的菜品/套餐明细
        List<OrderDetail> orderDetailList = orderDetailMapper.getByOrderId(orders.getId());

        // 将该订单及其详情封装到OrderVO并返回
        OrderVO orderVO = new OrderVO();
        BeanUtils.copyProperties(orders, orderVO);
        orderVO.setOrderDetailList(orderDetailList);

        return orderVO;
    }

    /**
     * 用户取消订单
     *
     * @param id
     */
    @Override
    public void userCancelById(Long id) throws Exception {
        // 根据id查询订单
        Orders ordersDB = orderMapper.getById(id);

        // 校验订单是否存在
        if (ordersDB == null) {
            throw new OrderBusinessException(MessageConstant.ORDER_NOT_FOUND);
        }

        //订单状态 1待付款 2待接单 3已接单 4派送中 5已完成 6已取消
        if (ordersDB.getStatus() > 2) {
            throw new OrderBusinessException(MessageConstant.ORDER_STATUS_ERROR);
        }

        Orders orders = new Orders();
        orders.setId(ordersDB.getId());

        // 订单处于待接单状态下取消，需要进行退款
        if (ordersDB.getStatus().equals(Orders.TO_BE_CONFIRMED)) {
            //调用微信支付退款接口
            payService.refund(
                    ordersDB.getNumber(), //商户订单号
                    ordersDB.getNumber(), //商户退款单号
                    new BigDecimal(0.01),//退款金额，单位 元
                    new BigDecimal(0.01));//原订单金额

            //支付状态修改为 退款
            orders.setPayStatus(Orders.REFUND);
        }

        // 更新订单状态、取消原因、取消时间
        orders.setStatus(Orders.CANCELLED);
        orders.setCancelReason("用户取消");
        orders.setCancelTime(LocalDateTime.now());
        orderMapper.update(orders);
    }

    /**
     * 再来一单
     *
     * @param id
     */
    public void repetition(Long id) {
        // 查询当前用户id
        Long userId = BaseContext.getCurrentId();

        // 根据订单id查询当前订单详情
        List<OrderDetail> orderDetailList = orderDetailMapper.getByOrderId(id);

        // 将订单详情对象转换为购物车对象
        List<ShoppingCart> shoppingCartList = orderDetailList.stream().map(x -> {
            ShoppingCart shoppingCart = new ShoppingCart();

            // 将原订单详情里面的菜品信息重新复制到购物车对象中
            BeanUtils.copyProperties(x, shoppingCart, "id");
            shoppingCart.setUserId(userId);
            shoppingCart.setCreateTime(LocalDateTime.now());

            return shoppingCart;
        }).collect(Collectors.toList());

        // 将购物车对象批量添加到数据库
        shoppingCartMapper.insertBatch(shoppingCartList);
    }
    /**
     * 订单搜索
     *
     * @param ordersPageQueryDTO
     * @return
     */
    @Override
    public PageResult conditionSearch(OrdersPageQueryDTO ordersPageQueryDTO) {
        PageHelper.startPage(ordersPageQueryDTO.getPage(), ordersPageQueryDTO.getPageSize());

        Page<Orders> page = orderMapper.pageQuery(ordersPageQueryDTO);

        // 部分订单状态，需要额外返回订单菜品信息，将Orders转化为OrderVO
        List<OrderVO> orderVOList = getOrderVOList(page);

        return new PageResult(page.getTotal(), orderVOList);
    }

    private List<OrderVO> getOrderVOList(Page<Orders> page) {
        // 需要返回订单菜品信息，自定义OrderVO响应结果
        List<OrderVO> orderVOList = new ArrayList<>();

        List<Orders> ordersList = page.getResult();
        if (!CollectionUtils.isEmpty(ordersList)) {
            for (Orders orders : ordersList) {
                // 将共同字段复制到OrderVO
                OrderVO orderVO = new OrderVO();
                BeanUtils.copyProperties(orders, orderVO);
                String orderDishes = getOrderDishesStr(orders);

                // 将订单菜品信息封装到orderVO中，并添加到orderVOList
                orderVO.setOrderDishes(orderDishes);
                orderVOList.add(orderVO);
            }
        }
        return orderVOList;
    }

    /**
     * 根据订单id获取菜品信息字符串
     *
     * @param orders
     * @return
     */
    private String getOrderDishesStr(Orders orders) {
        // 查询订单菜品详情信息（订单中的菜品和数量）
        List<OrderDetail> orderDetailList = orderDetailMapper.getByOrderId(orders.getId());

        // 将每一条订单菜品信息拼接为字符串（格式：宫保鸡丁*3；）
        List<String> orderDishList = orderDetailList.stream().map(x -> {
            String orderDish = x.getName() + "*" + x.getNumber() + ";";
            return orderDish;
        }).collect(Collectors.toList());

        // 将该订单对应的所有菜品信息拼接在一起
        return String.join("", orderDishList);
    }
    /**
     * 各个状态的订单数量统计
     *
     * @return
     */
    public OrderStatisticsVO statistics() {
        // 根据状态，分别查询出待接单、待派送、派送中的订单数量
        Integer toBeConfirmed = orderMapper.countStatus(Orders.TO_BE_CONFIRMED);
        Integer confirmed = orderMapper.countStatus(Orders.CONFIRMED);
        Integer deliveryInProgress = orderMapper.countStatus(Orders.DELIVERY_IN_PROGRESS);

        // 将查询出的数据封装到orderStatisticsVO中响应
        OrderStatisticsVO orderStatisticsVO = new OrderStatisticsVO();
        orderStatisticsVO.setToBeConfirmed(toBeConfirmed);
        orderStatisticsVO.setConfirmed(confirmed);
        orderStatisticsVO.setDeliveryInProgress(deliveryInProgress);
        return orderStatisticsVO;
    }
    /**
     * 接单
     *
     * @param ordersConfirmDTO
     */
    @Transactional
    public void confirm(OrdersConfirmDTO ordersConfirmDTO) {
        Orders ordersDB = orderMapper.getByIdForUpdate(ordersConfirmDTO.getId());
        if (ordersDB == null) {
            throw new OrderBusinessException("订单不存在");
        }
        if (!Orders.TO_BE_CONFIRMED.equals(ordersDB.getStatus())) {
            throw new OrderBusinessException("订单状态已变更，请刷新后重试");
        }
        Orders orders = Orders.builder()
                .id(ordersConfirmDTO.getId())
                .status(Orders.CONFIRMED)
                .build();

        orderMapper.update(orders);
    }
    /**
     * 拒单
     *
     * @param ordersRejectionDTO
     */
    @Transactional
    public void rejection(OrdersRejectionDTO ordersRejectionDTO) throws Exception {
        Orders ordersDB = orderMapper.getByIdForUpdate(ordersRejectionDTO.getId());

        // 订单只有存在且状态为2（待接单）才可以拒单
        if (ordersDB == null || !ordersDB.getStatus().equals(Orders.TO_BE_CONFIRMED)) {
            throw new OrderBusinessException(MessageConstant.ORDER_STATUS_ERROR);
        }

        // 拒单需要退款，根据订单id更新订单状态、拒单原因、取消时间
        Orders orders = new Orders();
        orders.setId(ordersDB.getId());
        orders.setStatus(Orders.CANCELLED);
        orders.setRejectionReason(ordersRejectionDTO.getRejectionReason());
        orders.setCancelTime(LocalDateTime.now());

        orderMapper.update(orders);
        if (Orders.PAID.equals(ordersDB.getPayStatus())) {
            enqueueRefund(ordersDB);
        }
    }
    /**
     * 取消订单
     *
     * @param ordersCancelDTO
     */
    @Transactional
    public void cancel(OrdersCancelDTO ordersCancelDTO) throws Exception {
        Orders ordersDB = orderMapper.getByIdForUpdate(ordersCancelDTO.getId());
        if (ordersDB == null) {
            throw new OrderBusinessException("订单不存在");
        }
        if (Orders.COMPLETED.equals(ordersDB.getStatus()) || Orders.CANCELLED.equals(ordersDB.getStatus())) {
            throw new OrderBusinessException("订单已完成或已取消，不能取消");
        }

        // 管理端取消订单需要退款，根据订单id更新订单状态、取消原因、取消时间
        Orders orders = new Orders();
        orders.setId(ordersCancelDTO.getId());
        orders.setStatus(Orders.CANCELLED);
        orders.setCancelReason(ordersCancelDTO.getCancelReason());
        orders.setCancelTime(LocalDateTime.now());
        orderMapper.update(orders);
        if (ordersDB.getPayStatus() != null && ordersDB.getPayStatus() == 1) {
            enqueueRefund(ordersDB);
        }
    }
    /**
     * 派送订单
     *
     * @param id
     */
    @Transactional
    public void delivery(Long id) {
        Orders ordersDB = orderMapper.getByIdForUpdate(id);

        // 校验订单是否存在，并且状态为3
        if (ordersDB == null || !ordersDB.getStatus().equals(Orders.CONFIRMED)) {
            throw new OrderBusinessException(MessageConstant.ORDER_STATUS_ERROR);
        }

        Orders orders = new Orders();
        orders.setId(ordersDB.getId());
        // 更新订单状态,状态转为派送中
        orders.setStatus(Orders.DELIVERY_IN_PROGRESS);
        orders.setDeliveryTime(LocalDateTime.now());

        orderMapper.update(orders);
    }
    /**
     * 完成订单
     *
     * @param id
     */
    @Transactional
    public void complete(Long id) {
        Orders ordersDB = orderMapper.getByIdForUpdate(id);

        // 校验订单是否存在，并且状态为4
        if (ordersDB == null || !ordersDB.getStatus().equals(Orders.DELIVERY_IN_PROGRESS)) {
            throw new OrderBusinessException(MessageConstant.ORDER_STATUS_ERROR);
        }

        Orders orders = new Orders();
        orders.setId(ordersDB.getId());
        // 完成不改派送时间：delivery_time 只表示开始派送
        orders.setStatus(Orders.COMPLETED);

        orderMapper.update(orders);
    }

    /**
     * 事务内只登记退款，金额仍用原来的 0.01 占位。真正退款由定时任务执行。
     */
    private void enqueueRefund(Orders ordersDB) {
        OrderRefundTask task = OrderRefundTask.builder()
                .orderId(ordersDB.getId())
                .orderNumber(ordersDB.getNumber())
                .amount(new BigDecimal(0.01))
                .status(OrderRefundTask.PENDING)
                .retryCount(0)
                .nextRetryTime(LocalDateTime.now())
                .build();
        try {
            orderRefundTaskMapper.insert(task);
        } catch (DuplicateKeyException ex) {
            log.info("退款任务已存在，订单id={}", ordersDB.getId());
        }
    }

    @Override
    public void reminder(Long id) {
        // 根据id查询订单
        Orders ordersDB = orderMapper.getById(id);

        // 校验订单是否存在
        if (ordersDB == null) {
            throw new OrderBusinessException(MessageConstant.ORDER_STATUS_ERROR);
        }

        Map map = new HashMap();
        map.put("type", 2);
        map.put("order", id);
        map.put("content", "订单号" + ordersDB.getNumber());

        webSocketServer.sendToAllClient(JSON.toJSONString(map));
    }

    /**
     * 校验收货地址是否超出配送范围
     *
     * @param address 收货地址（省市区 + 详细地址）
     */
    private void checkOutOfRange(String address) {
        if (ak == null || ak.trim().isEmpty() || address == null || address.trim().isEmpty()) {
            log.warn("未配置 sky.baidu.ak 或收货地址为空，跳过配送范围校验，address={}", address);
            return;
        }

        try {
            String shopCoordinate = getShopCoordinate();
            String userCoordinate = geocode(address);
            if (shopCoordinate == null || userCoordinate == null) {
                log.warn("地址解析失败，跳过配送范围校验，address={}", address);
                return;
            }

            Map<String, String> params = new HashMap<>();
            params.put("origin", shopCoordinate);
            params.put("destination", userCoordinate);
            params.put("steps_info", "0");
            params.put("ak", ak);

            JSONObject jsonObject = JSON.parseObject(HttpClientUtil.doGet(DRIVING_URL, params));
            if (jsonObject == null || !"0".equals(jsonObject.getString("status"))) {
                log.warn("配送路线规划失败，跳过配送范围校验，address={}，response={}", address, jsonObject);
                return;
            }

            JSONArray routes = jsonObject.getJSONObject("result").getJSONArray("routes");
            if (routes == null || routes.isEmpty()) {
                log.warn("未规划出配送路线，跳过配送范围校验，address={}", address);
                return;
            }

            Integer distance = ((JSONObject) routes.get(0)).getInteger("distance");
            if (distance != null && distance > deliveryRadius) {
                log.info("收货地址超出配送范围，address={}，distance={}米", address, distance);
                throw new OrderBusinessException(MessageConstant.OUT_OF_DELIVERY_RANGE);
            }
        } catch (OrderBusinessException e) {
            throw e;
        } catch (Exception e) {
            // 第三方接口异常不影响下单
            log.warn("配送范围校验异常，已放行，address={}", address, e);
        }
    }

    /**
     * 店铺坐标，优先用配置值，没配才按地址解析
     */
    private String getShopCoordinate() {
        if (shopLngLat == null) {
            synchronized (this) {
                if (shopLngLat == null) {
                    boolean configured = shopLatitude != null && !shopLatitude.trim().isEmpty()
                            && shopLongitude != null && !shopLongitude.trim().isEmpty();
                    shopLngLat = configured
                            ? shopLatitude.trim() + "," + shopLongitude.trim()
                            : geocode(shopAddress);
                }
            }
        }
        return shopLngLat;
    }

    /**
     * 地址转经纬度，失败返回 null
     */
    private String geocode(String address) {
        Map<String, String> params = new HashMap<>();
        params.put("address", address);
        params.put("output", "json");
        params.put("ak", ak);

        JSONObject jsonObject = JSON.parseObject(HttpClientUtil.doGet(GEOCODING_URL, params));
        if (jsonObject == null || !"0".equals(jsonObject.getString("status"))) {
            log.warn("百度地理编码失败，address={}，response={}", address, jsonObject);
            return null;
        }

        JSONObject location = jsonObject.getJSONObject("result").getJSONObject("location");
        return location.getString("lat") + "," + location.getString("lng");
    }
}
