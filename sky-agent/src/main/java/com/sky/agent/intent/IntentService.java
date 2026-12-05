package com.sky.agent.intent;

import org.springframework.stereotype.Service;

/**
 * 本地意图识别：只判断能不能做，不生成回答。措辞由大模型根据意图完成。
 */
@Service
public class IntentService {

    public enum Kind {
        SUPPORTED,
        UNSUPPORTED,
        OFF_TOPIC
    }

    public record Decision(Kind kind, String name) {
        public boolean refused() {
            return kind != Kind.SUPPORTED;
        }
    }

    public Decision recognize(String message) {
        if (message == null || message.isBlank()) {
            return new Decision(Kind.OFF_TOPIC, "off_topic");
        }
        String compact = compact(message);
        if (isOrderCountQuery(message) || isOrderCountQuery(compact)) {
            if (message.contains("待派送") || compact.contains("待派送")) {
                return new Decision(Kind.SUPPORTED, "查询待派送数量");
            }
            return new Decision(Kind.SUPPORTED, "查询待接单数量");
        }
        if (!isInquiry(message) && isUnsupported(compact)) {
            return new Decision(Kind.UNSUPPORTED, "unsupported");
        }
        if (isConfirmFollowUp(message)) {
            return new Decision(Kind.SUPPORTED, "确认上一问并直接查询");
        }
        if (!isBusiness(message)) {
            return new Decision(Kind.OFF_TOPIC, "off_topic");
        }
        return new Decision(Kind.SUPPORTED, supportedName(message));
    }

    private static boolean isOrderCountQuery(String message) {
        if (containsAny(message, "待接单", "待接", "未接单", "未接的单", "没接的单", "还没接", "接单数量", "接单数")) {
            return true;
        }
        if (message.contains("未接") && message.contains("单")) {
            return true;
        }
        if (message.contains("接了") && containsAny(message, "多少", "几", "数量")) {
            return true;
        }
        return containsAny(message, "多少", "几单", "数量", "有没有")
                && containsAny(message, "接单", "未接", "待接", "待派送");
    }

    private static boolean isConfirmFollowUp(String message) {
        String text = message.trim();
        if (text.isEmpty() || text.length() > 16) {
            return false;
        }
        if (containsAny(text, "多少", "几单", "数量", "订单", "营业", "接单", "未接", "导出", "报表")) {
            return false;
        }
        if (containsAny(text, "看今天", "今天的", "查一下", "查吧", "要看")) {
            return true;
        }
        return text.matches("^(对|好|好的|嗯|是|是的|要|行|可以)[的呀啊吧！!。\\s]*$");
    }

    private static boolean isUnsupported(String compact) {
        if (isOrderCountQuery(compact)) {
            return false;
        }
        if (containsAny(compact, "接单", "拒单", "派送", "退款", "上架", "下架", "启售", "停售", "改价", "打烊", "开店", "关店")) {
            return true;
        }
        if (compact.contains("完成") && compact.contains("订单")) {
            return true;
        }
        if (compact.contains("取消") && compact.contains("单")) {
            return true;
        }
        if (compact.matches(".*接.{0,2}单.*") && !compact.contains("待接") && !compact.contains("未接")) {
            return true;
        }
        if (compact.matches(".*拒.{0,2}单.*")) {
            return true;
        }
        if ((compact.contains("删除") || compact.contains("新增")) && !compact.contains("用户")) {
            return true;
        }
        return false;
    }

    private static boolean isInquiry(String message) {
        return containsAny(message, "多少", "几个", "几单", "查询", "统计", "哪些", "列表", "详情", "趋势", "情况", "排行", "是什么", "有什么", "怎么", "如何");
    }

    private static boolean isBusiness(String message) {
        return containsAny(message, "营业", "订单", "接单", "拒单", "派送", "菜", "套餐", "用户", "销量", "导出", "报表",
                "客单", "店铺", "分类", "配送", "数据", "统计", "工作台", "完成率", "排行", "热门", "概览");
    }

    private static String supportedName(String message) {
        if (message.contains("导出") || message.contains("报表")) {
            return "导出报表";
        }
        if (message.contains("营业")) {
            return "查询营业额";
        }
        if (message.contains("销量") || message.contains("排行") || message.contains("热门")) {
            return "查询销量";
        }
        if (message.contains("用户") && !message.contains("订单")) {
            return "查询用户";
        }
        if (message.contains("详情")) {
            return "查询订单详情";
        }
        if (containsAny(message, "有效订单", "完成率", "订单总数", "客单")
                || (message.contains("订单") && containsAny(message, "多少", "几单", "总数"))) {
            return "查询有效订单";
        }
        if (message.contains("订单") || message.contains("派送")) {
            return "查询订单";
        }
        return "查询经营数据";
    }

    private static String compact(String message) {
        return message
                .replace("一下子", "")
                .replace("一下下", "")
                .replace("一下", "")
                .replace("帮我", "")
                .replace("帮忙", "")
                .replace("请你", "")
                .replace("给我", "")
                .replaceAll("[\\s，,。！？!?、.]", "");
    }

    private static boolean containsAny(String text, String... words) {
        for (String word : words) {
            if (text.contains(word)) {
                return true;
            }
        }
        return false;
    }
}
