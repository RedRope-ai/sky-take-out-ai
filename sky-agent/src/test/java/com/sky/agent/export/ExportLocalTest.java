package com.sky.agent.export;

import com.sky.agent.auth.AuthException;
import com.sky.agent.client.SkyCallException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExportLocalTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);

    @Test
    void recentSevenDaysIsInclusive() {
        ExportIntent.Decision decision = ExportIntent.parse("导出近7天运营数据", TODAY);
        assertEquals(ExportIntent.Kind.READY, decision.kind());
        assertEquals(LocalDate.of(2026, 11, 25), decision.begin());
        assertEquals(TODAY, decision.end());
    }

    @Test
    void sevenDaysWithoutNearPrefixStillExports() {
        ExportIntent.Decision decision = ExportIntent.parse("导出7天的营业额数据", TODAY);
        assertEquals(ExportIntent.Kind.READY, decision.kind());
        assertEquals(LocalDate.of(2026, 11, 25), decision.begin());
        assertEquals(TODAY, decision.end());
    }

    @Test
    void followUpSevenDaysCompletesThePendingExport() {
        assertEquals(ExportIntent.Kind.NONE, ExportIntent.parse("7天", TODAY).kind());
        ExportIntent.Decision decision = ExportIntent.parseFollowUp("7天", TODAY);
        assertEquals(ExportIntent.Kind.READY, decision.kind());
        assertEquals(LocalDate.of(2026, 11, 25), decision.begin());
        assertEquals(TODAY, decision.end());
    }

    @Test
    void answerDropsKnowledgeFileNames() {
        String raw = "今天营业额为 0 元。\n来源：报表口径.md";
        String cleaned = com.sky.agent.chat.AnswerText.clean(raw);
        org.junit.jupiter.api.Assertions.assertFalse(cleaned.contains("来源"));
        org.junit.jupiter.api.Assertions.assertFalse(cleaned.contains(".md"));
        org.junit.jupiter.api.Assertions.assertTrue(cleaned.contains("0 元"));
    }

    @Test
    void missingRangeAsksInsteadOfExporting() {
        ExportIntent.Decision decision = ExportIntent.parse("导出运营数据", TODAY);
        assertEquals(ExportIntent.Kind.ASK, decision.kind());
        assertTrue(decision.message().contains("时间范围"));
    }

    @Test
    void rejectsReversedAndTooLongRanges() {
        assertEquals(ExportIntent.Kind.ASK, ExportIntent.parse("导出 2026-12-05 到 2026-12-01", TODAY).kind());
        assertTrue(ExportIntent.parse("导出 2026-01-01 到 2026-03-01", TODAY).message().contains("31天"));
        assertEquals(ExportIntent.Kind.NONE, ExportIntent.parse("今天营业额多少", TODAY).kind());
    }

    @Test
    void downloadIsLimitedToTheOwner(@TempDir Path dir) {
        ExportFileStore store = new ExportFileStore(dir, Duration.ofMinutes(10), 100);
        ExportFileStore.Ticket ticket = store.save(8L, TODAY, TODAY, new byte[]{1, 2, 3});
        assertArrayEquals(new byte[]{1, 2, 3}, store.find(ticket.id(), 8L).orElseThrow().bytes());
        AuthException denied = assertThrows(AuthException.class, () -> store.find(ticket.id(), 9L));
        assertEquals(403, denied.getStatus());
        assertTrue(store.find("missing", 8L).isEmpty());
    }

    @Test
    void expiredFileIsDeletedFromDisk(@TempDir Path dir) throws Exception {
        ExportFileStore store = new ExportFileStore(dir, Duration.ofMillis(30), 100);
        ExportFileStore.Ticket ticket = store.save(8L, TODAY, TODAY, new byte[]{1, 2, 3});
        Path file = dir.resolve(ticket.id() + ".xlsx");
        assertTrue(Files.exists(file));
        Thread.sleep(80);
        store.cleanUp();
        assertTrue(Files.notExists(file));
        assertTrue(store.find(ticket.id(), 8L).isEmpty());
    }

    @Test
    void oversizedFileIsRejected(@TempDir Path dir) throws Exception {
        ExportFileStore store = new ExportFileStore(dir, Duration.ofMinutes(10), 100);
        byte[] tooBig = new byte[20 * 1024 * 1024 + 1];
        SkyCallException ex = assertThrows(SkyCallException.class, () -> store.save(8L, TODAY, TODAY, tooBig));
        assertTrue(ex.getMessage().contains("20MB"));
        try (var stream = Files.list(dir)) {
            assertEquals(0, stream.count());
        }
    }
}
