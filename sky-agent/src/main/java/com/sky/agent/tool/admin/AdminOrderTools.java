package com.sky.agent.tool.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.sky.agent.client.SkyClient;
import com.sky.agent.tool.ToolJson;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class AdminOrderTools {

    private final SkyClient skyClient;

    public AdminOrderTools(SkyClient skyClient) {
        this.skyClient = skyClient;
    }

    @Tool(name = "searchOrders", description = "按条件分页查询订单。可按订单号、手机号、状态、下单时间筛选。时间格式 yyyy-MM-dd HH:mm:ss。这是只读查询，不能接单或派送。")
    public Object searchOrders(
            @ToolParam(description = "页码，从 1 开始", required = false) Integer page,
            @ToolParam(description = "每页条数，最大 20", required = false) Integer pageSize,
            @ToolParam(description = "订单号", required = false) String number,
            @ToolParam(description = "手机号", required = false) String phone,
            @ToolParam(description = "订单状态 1到6", required = false) Integer status,
            @ToolParam(description = "开始时间 yyyy-MM-dd HH:mm:ss", required = false) String beginTime,
            @ToolParam(description = "结束时间 yyyy-MM-dd HH:mm:ss", required = false) String endTime) {
        int p = page == null || page < 1 ? 1 : page;
        int size = pageSize == null || pageSize < 1 ? 10 : Math.min(pageSize, 20);
        try {
            Map<String, Object> query = new LinkedHashMap<>();
            query.put("page", p);
            query.put("pageSize", size);
            query.put("number", number);
            query.put("phone", phone);
            query.put("status", status);
            query.put("beginTime", beginTime);
            query.put("endTime", endTime);
            JsonNode data = skyClient.get("/admin/order/conditionSearch", query);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("total", data == null ? 0 : data.path("total").asLong(0));
            result.put("records", ToolJson.list(data, 20, "id", "number", "status", "amount", "orderTime", "phone", "consignee"));
            return result;
        } catch (Exception ex) {
            return ToolJson.error(ex);
        }
    }

    @Tool(name = "getOrderDetail", description = "按订单 id 查询管理端订单详情。只读，不改变订单状态。")
    public Object getOrderDetail(@ToolParam(description = "订单 id") Long orderId) {
        if (orderId == null) {
            return Map.of("error", "请提供订单 id");
        }
        try {
            JsonNode data = skyClient.get("/admin/order/details/" + orderId, Map.of());
            return ToolJson.pick(data, "id", "number", "status", "amount", "orderTime", "phone", "consignee", "address", "remark");
        } catch (Exception ex) {
            return ToolJson.error(ex);
        }
    }
}
