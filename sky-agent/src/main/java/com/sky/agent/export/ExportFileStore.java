package com.sky.agent.export;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.RemovalCause;
import com.sky.agent.auth.AuthException;
import com.sky.agent.chat.ChatAction;
import com.sky.agent.client.SkyCallException;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

@Component
public class ExportFileStore {

    private static final int MAX_BYTES = 20 * 1024 * 1024;

    public record Ticket(String id, String url, String fileName, String expiresAt) {
    }

    public record Stored(Path path, String fileName, long empId) {
        public byte[] bytes() {
            try {
                return Files.readAllBytes(path);
            } catch (IOException ex) {
                throw new SkyCallException("导出文件读取失败");
            }
        }
    }

    private final Path dir;
    private final Duration ttl;
    private final Cache<String, Stored> files;

    public ExportFileStore() {
        this(Path.of("data", "exports"), Duration.ofMinutes(10), 100);
    }

    ExportFileStore(Path dir, Duration ttl, int maxSize) {
        this.dir = dir;
        this.ttl = ttl;
        try {
            Files.createDirectories(dir);
        } catch (IOException ex) {
            throw new IllegalStateException("无法创建导出目录");
        }
        this.files = Caffeine.newBuilder()
                .expireAfterWrite(ttl)
                .maximumSize(maxSize)
                .executor(Runnable::run)
                .removalListener((String id, Stored stored, RemovalCause cause) -> deleteQuietly(stored))
                .build();
        cleanStaleFiles(Duration.ofHours(1));
    }

    public Ticket save(long empId, LocalDate begin, LocalDate end, byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw new SkyCallException("导出文件为空");
        }
        if (bytes.length > MAX_BYTES) {
            throw new SkyCallException("导出文件超过 20MB，无法保存");
        }
        String id = UUID.randomUUID().toString().replace("-", "");
        String fileName = "运营数据_" + begin + "_" + end + ".xlsx";
        Path path = dir.resolve(id + ".xlsx");
        try {
            Files.write(path, bytes);
        } catch (IOException ex) {
            throw new SkyCallException("导出文件保存失败");
        }
        files.put(id, new Stored(path, fileName, empId));
        Instant expiresAt = Instant.now().plus(ttl);
        return new Ticket(id, "/agent/admin/exports/" + id, fileName, expiresAt.toString());
    }

    public Optional<Stored> find(String id, long empId) {
        Stored stored = files.getIfPresent(id);
        if (stored == null) {
            return Optional.empty();
        }
        if (stored.empId != empId) {
            throw new AuthException(403, "无权限");
        }
        if (!Files.isRegularFile(stored.path())) {
            files.invalidate(id);
            return Optional.empty();
        }
        return Optional.of(stored);
    }

    public ChatAction action(Ticket ticket) {
        return new ChatAction("download", "下载 " + ticket.fileName, ticket.url, ticket.fileName, ticket.expiresAt);
    }

    void cleanUp() {
        files.cleanUp();
    }

    private void cleanStaleFiles(Duration maxAge) {
        Instant cutoff = Instant.now().minus(maxAge);
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.xlsx")) {
            for (Path path : stream) {
                try {
                    Instant modified = Files.getLastModifiedTime(path).toInstant();
                    if (modified.isBefore(cutoff)) {
                        Files.deleteIfExists(path);
                    }
                } catch (IOException ignored) {
                    // 启动清理失败不影响主流程
                }
            }
        } catch (IOException ignored) {
            // 目录不可读时跳过
        }
    }

    private static void deleteQuietly(Stored stored) {
        if (stored == null || stored.path() == null) {
            return;
        }
        try {
            Files.deleteIfExists(stored.path());
        } catch (IOException ignored) {
            // 过期删除失败不影响主流程
        }
    }
}
