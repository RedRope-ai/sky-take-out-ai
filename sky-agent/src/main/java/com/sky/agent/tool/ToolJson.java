package com.sky.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.sky.agent.client.SkyCallException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ToolJson {

    private ToolJson() {
    }

    public static Map<String, Object> error(Exception ex) {
        String msg = ex instanceof SkyCallException ? ex.getMessage() : "查询失败，请稍后重试";
        return Map.of("error", msg == null ? "查询失败，请稍后重试" : msg, "success", false);
    }

    public static List<Map<String, Object>> list(JsonNode data, int max, String... fields) {
        JsonNode array = data;
        if (data != null && data.isObject()) {
            if (data.has("records")) {
                array = data.get("records");
            } else if (data.has("list")) {
                array = data.get("list");
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        if (array == null || !array.isArray()) {
            return rows;
        }
        int limit = Math.min(max, array.size());
        for (int i = 0; i < limit; i++) {
            rows.add(pick(array.get(i), fields));
        }
        return rows;
    }

    public static Map<String, Object> pick(JsonNode node, String... fields) {
        Map<String, Object> row = new LinkedHashMap<>();
        if (node == null || node.isNull()) {
            return row;
        }
        for (String field : fields) {
            JsonNode value = node.get(field);
            if (value == null || value.isNull()) {
                continue;
            }
            if ("phone".equals(field) && value.isTextual()) {
                row.put(field, maskPhone(value.asText()));
            } else if (value.isNumber()) {
                row.put(field, value.numberValue());
            } else if (value.isBoolean()) {
                row.put(field, value.asBoolean());
            } else {
                row.put(field, value.asText());
            }
        }
        if (row.containsKey("status")) {
            row.put("statusText", orderStatus(String.valueOf(row.get("status"))));
        }
        return row;
    }

    private static String maskPhone(String phone) {
        if (phone != null && phone.matches("1\\d{10}")) {
            return phone.substring(0, 3) + "****" + phone.substring(7);
        }
        return phone;
    }

    private static String orderStatus(String status) {
        return switch (status) {
            case "1" -> "待付款";
            case "2" -> "待接单";
            case "3" -> "已接单";
            case "4" -> "派送中";
            case "5" -> "已完成";
            case "6" -> "已取消";
            default -> status;
        };
    }
}
