package com.sky.agent.chat;

import com.sky.agent.audit.AuditService;
import com.sky.agent.auth.AgentContext;
import com.sky.agent.auth.AgentPrincipal;
import com.sky.agent.export.ExportFileStore;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/agent/admin/exports")
public class AdminExportController {

    private final ExportFileStore fileStore;
    private final AuditService auditService;

    public AdminExportController(ExportFileStore fileStore, AuditService auditService) {
        this.fileStore = fileStore;
        this.auditService = auditService;
    }

    @GetMapping("/{id}")
    public ResponseEntity<byte[]> download(@PathVariable String id) {
        AgentPrincipal principal = AgentContext.require();
        return fileStore.find(id, principal.userId())
                .map(file -> {
                    auditService.save(principal.traceId(), principal.sessionId(), principal.role(), principal.userId(),
                            "exportDownload", id, file.fileName(), true, 0);
                    String encoded = URLEncoder.encode(file.fileName(), StandardCharsets.UTF_8).replace("+", "%20");
                    return ResponseEntity.ok()
                            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                            .body(file.bytes());
                })
                .orElseGet(() -> ResponseEntity.status(404)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":0,\"msg\":\"文件不存在或已过期\"}".getBytes(StandardCharsets.UTF_8)));
    }
}
