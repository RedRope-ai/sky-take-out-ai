package com.sky.report;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * 运营数据导出的日期约束。模板按天展开，跨度限制在 31 天。
 */
public final class ExportRange {

    public static final int MAX_DAYS = 31;

    private ExportRange() {
    }

    public static String validate(LocalDate begin, LocalDate end) {
        if (begin == null || end == null) {
            return "请同时提供开始日期和结束日期";
        }
        if (end.isBefore(begin)) {
            return "开始日期不能晚于结束日期";
        }
        long days = ChronoUnit.DAYS.between(begin, end) + 1;
        if (days > MAX_DAYS) {
            return "导出区间不能超过31天";
        }
        return null;
    }
}
