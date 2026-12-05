package com.sky.agent.tool.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.sky.agent.client.SkyClient;
import com.sky.agent.tool.ToolJson;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class AdminReportTools {

    private static final String TURNOVER_NOTE = "营业额只统计状态为已完成(status=5)的订单，单位元。当天没有完成单时营业额为 0 是正常情况。";

    private final SkyClient skyClient;

    public AdminReportTools(SkyClient skyClient) {
        this.skyClient = skyClient;
    }

    @Tool(name = "getBusinessData", description = "查询今日经营数据。用户问营业额、订单总数、有效订单、完成率、客单价时使用。字段：turnover 营业额，validOrderCount 有效订单，orderCompletionRate 完成率，unitPrice 客单价。不要用于待接单、未接单、接单数量。无参数。")
    public Object getBusinessData() {
        try {
            JsonNode data = skyClient.get("/admin/workspace/businessData", Map.of());
            Map<String, Object> row = ToolJson.pick(data, "turnover", "validOrderCount", "orderCompletionRate",
                    "unitPrice", "newUsers");
            row.put("note", TURNOVER_NOTE + " 区间：今天。");
            return row;
        } catch (Exception ex) {
            return ToolJson.error(ex);
        }
    }

    @Tool(name = "getOrderOverview", description = "查询当前订单状态数量。用户问待接单多少、未接的单、接单数量、今天接了几单、有没有未接的单时必须使用，回答只用 waitingOrders。待派送用 deliveredOrders。不要用有效订单或完成率代替。无参数。")
    public Object getOrderOverview() {
        try {
            JsonNode data = skyClient.get("/admin/workspace/overviewOrders", Map.of());
            return ToolJson.pick(data, "waitingOrders", "deliveredOrders", "completedOrders", "cancelledOrders", "allOrders");
        } catch (Exception ex) {
            return ToolJson.error(ex);
        }
    }

    @Tool(name = "getTurnoverStatistics", description = "按日期区间查询营业额统计。日期格式 yyyy-MM-dd。未传日期时默认今天。回答必须带已完成订单口径。")
    public Object getTurnoverStatistics(
            @ToolParam(description = "开始日期 yyyy-MM-dd，可空表示今天", required = false) String begin,
            @ToolParam(description = "结束日期 yyyy-MM-dd，可空表示今天", required = false) String end) {
        return report("/admin/report/turnoverStatistics", begin, end);
    }

    @Tool(name = "getUserStatistics", description = "按日期区间查询新增用户统计。日期格式 yyyy-MM-dd。未传日期时默认今天。")
    public Object getUserStatistics(
            @ToolParam(description = "开始日期 yyyy-MM-dd", required = false) String begin,
            @ToolParam(description = "结束日期 yyyy-MM-dd", required = false) String end) {
        return report("/admin/report/userStatistics", begin, end);
    }

    @Tool(name = "getOrderStatistics", description = "按日期区间查询订单数量统计。日期格式 yyyy-MM-dd。未传日期时默认今天。")
    public Object getOrderStatistics(
            @ToolParam(description = "开始日期 yyyy-MM-dd", required = false) String begin,
            @ToolParam(description = "结束日期 yyyy-MM-dd", required = false) String end) {
        return report("/admin/report/orderStatistics", begin, end);
    }

    @Tool(name = "getTop10", description = "查询区间内销量前十的商品。日期格式 yyyy-MM-dd。未传日期时默认今天。")
    public Object getTop10(
            @ToolParam(description = "开始日期 yyyy-MM-dd", required = false) String begin,
            @ToolParam(description = "结束日期 yyyy-MM-dd", required = false) String end) {
        return report("/admin/report/top10", begin, end);
    }

    private Object report(String path, String begin, String end) {
        String from = blank(begin) ? LocalDate.now().toString() : begin;
        String to = blank(end) ? from : end;
        try {
            JsonNode data = skyClient.get(path, Map.of("begin", from, "end", to));
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("begin", from);
            row.put("end", to);
            row.put("note", TURNOVER_NOTE);
            row.put("data", data);
            return row;
        } catch (Exception ex) {
            return ToolJson.error(ex);
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
