package com.sky.agent.export;

import java.time.DayOfWeek;
import java.time.temporal.ChronoUnit;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从管理员原话里识别导出意图。时间说不清时追问，不默认导出。
 */
public final class ExportIntent {

    public enum Kind {
        NONE, ASK, READY
    }

    public record Decision(Kind kind, LocalDate begin, LocalDate end, String message) {
        public static Decision none() {
            return new Decision(Kind.NONE, null, null, null);
        }
    }

    private static final Pattern DATE = Pattern.compile("(\\d{4}-\\d{2}-\\d{2})");

    private ExportIntent() {
    }

    public static Decision parse(String text, LocalDate today) {
        return parse(text, today, false);
    }

    /**
     * 上一句已经在追问导出范围时，用户只回复“7天”这类说法也要能导出。
     */
    public static Decision parseFollowUp(String text, LocalDate today) {
        if (!looksLikeRangeReply(text)) {
            return Decision.none();
        }
        return parse(text, today, true);
    }

    public static boolean looksLikeRangeReply(String text) {
        if (text == null) {
            return false;
        }
        String trimmed = text.trim();
        if (trimmed.isEmpty() || trimmed.length() > 16) {
            return false;
        }
        return !trimmed.contains("营业额") && !trimmed.contains("订单")
                && !trimmed.contains("多少") && !trimmed.contains("用户");
    }

    private static Decision parse(String text, LocalDate today, boolean followUp) {
        if (text == null || (!followUp && !isExport(text))) {
            return Decision.none();
        }
        LocalDate begin = null;
        LocalDate end = null;
        List<LocalDate> dates = readDates(text);
        if (dates.size() >= 2) {
            begin = dates.get(0);
            end = dates.get(1);
        } else if (text.contains("昨天") || text.contains("昨日")) {
            begin = today.minusDays(1);
            end = begin;
        } else if (text.contains("今天") || text.contains("今日")) {
            begin = today;
            end = today;
        } else if (text.contains("上周")) {
            LocalDate monday = today.with(DayOfWeek.MONDAY);
            end = monday.minusDays(1);
            begin = end.minusDays(6);
        } else if (text.contains("本周")) {
            begin = today.with(DayOfWeek.MONDAY);
            end = today;
        } else if (containsAny(text, "近7", "最近7", "近七", "七天", "7天", "一周")) {
            end = today;
            begin = today.minusDays(6);
        } else if (containsAny(text, "近30", "最近30", "30天", "三十天", "一个月")) {
            end = today;
            begin = today.minusDays(29);
        } else if (text.contains("本月")) {
            begin = today.withDayOfMonth(1);
            end = today;
        } else if (followUp) {
            return Decision.none();
        } else {
            return new Decision(Kind.ASK, null, null, "请说明要导出的时间范围，例如今天、近7天、本月，或给出开始和结束日期。");
        }
        String error = validate(begin, end);
        if (error != null) {
            return new Decision(Kind.ASK, null, null, error);
        }
        return new Decision(Kind.READY, begin, end, null);
    }

    public static String validate(LocalDate begin, LocalDate end) {
        if (begin == null || end == null) {
            return "请同时提供开始日期和结束日期";
        }
        if (end.isBefore(begin)) {
            return "开始日期不能晚于结束日期";
        }
        if (ChronoUnit.DAYS.between(begin, end) + 1 > 31) {
            return "导出区间不能超过31天";
        }
        return null;
    }

    private static boolean isExport(String text) {
        return text.contains("导出") || text.contains("下载报表") || text.contains("生成报表");
    }

    private static boolean containsAny(String text, String... parts) {
        for (String part : parts) {
            if (text.contains(part)) {
                return true;
            }
        }
        return false;
    }

    private static List<LocalDate> readDates(String text) {
        List<LocalDate> dates = new ArrayList<>();
        Matcher matcher = DATE.matcher(text);
        while (matcher.find()) {
            try {
                dates.add(LocalDate.parse(matcher.group(1)));
            } catch (DateTimeParseException ignored) {
                // 跳过不存在的日期
            }
        }
        return dates;
    }
}
