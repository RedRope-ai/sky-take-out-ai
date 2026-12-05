package com.sky.agent.tool.admin;

import com.sky.agent.client.SkyCallException;
import com.sky.agent.export.AdminExportService;
import com.sky.agent.export.ExportCapture;
import com.sky.agent.export.ExportIntent;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;

@Component
public class AdminExportTools {

    private final AdminExportService exportService;

    public AdminExportTools(AdminExportService exportService) {
        this.exportService = exportService;
    }

    @Tool(name = "exportBusinessData", description = "导出指定日期区间的运营数据 Excel。begin 和 end 必须是已经明确的 yyyy-MM-dd，开始不能晚于结束，跨度不超过 31 天。不要编造下载地址，系统会单独给出下载按钮。")
    public Object exportBusinessData(
            @ToolParam(description = "开始日期 yyyy-MM-dd") String begin,
            @ToolParam(description = "结束日期 yyyy-MM-dd") String end) {
        LocalDate from;
        LocalDate to;
        try {
            from = LocalDate.parse(begin);
            to = LocalDate.parse(end);
        } catch (DateTimeParseException | NullPointerException ex) {
            return Map.of("error", "日期格式必须是 yyyy-MM-dd");
        }
        String error = ExportIntent.validate(from, to);
        if (error != null) {
            return Map.of("error", error);
        }
        try {
            var ticket = exportService.export(from, to);
            ExportCapture.remember(ticket);
            return Map.of(
                    "status", "ready",
                    "fileName", ticket.fileName(),
                    "begin", from.toString(),
                    "end", to.toString(),
                    "message", "报表已生成，下载按钮由系统提供");
        } catch (SkyCallException ex) {
            return Map.of("error", ex.getMessage());
        }
    }
}
