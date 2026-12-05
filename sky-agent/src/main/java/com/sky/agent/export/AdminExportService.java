package com.sky.agent.export;

import com.sky.agent.audit.AuditService;
import com.sky.agent.auth.AgentContext;
import com.sky.agent.auth.AgentPrincipal;
import com.sky.agent.client.SkyCallException;
import com.sky.agent.client.SkyClient;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Map;

@Service
public class AdminExportService {

    private final SkyClient skyClient;
    private final ExportFileStore fileStore;
    private final AuditService auditService;

    public AdminExportService(SkyClient skyClient, ExportFileStore fileStore, AuditService auditService) {
        this.skyClient = skyClient;
        this.fileStore = fileStore;
        this.auditService = auditService;
    }

    public ExportFileStore.Ticket export(LocalDate begin, LocalDate end) {
        AgentPrincipal principal = AgentContext.require();
        long started = System.currentTimeMillis();
        String params = begin + "," + end;
        try {
            byte[] bytes = skyClient.download("/admin/report/export", Map.of("begin", begin.toString(), "end", end.toString()));
            if (bytes == null || bytes.length == 0) {
                throw new SkyCallException("导出文件为空");
            }
            ExportFileStore.Ticket ticket = fileStore.save(principal.userId(), begin, end, bytes);
            auditService.save(principal.traceId(), principal.sessionId(), principal.role(), principal.userId(),
                    "exportBusinessData", params, ticket.fileName(), true, (int) (System.currentTimeMillis() - started));
            return ticket;
        } catch (RuntimeException ex) {
            auditService.save(principal.traceId(), principal.sessionId(), principal.role(), principal.userId(),
                    "exportBusinessData", params, ex.getMessage(), false, (int) (System.currentTimeMillis() - started));
            throw ex;
        }
    }
}
