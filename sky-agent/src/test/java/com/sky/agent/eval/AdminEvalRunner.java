package com.sky.agent.eval;

import com.sky.agent.auth.AgentContext;
import com.sky.agent.auth.AgentPrincipal;
import com.sky.agent.chat.ChatAppService;
import com.sky.agent.chat.ChatData;
import com.sky.agent.chat.ChatRequest;
import com.sky.agent.common.TraceFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfSystemProperty(named = "eval", matches = "true")
class AdminEvalRunner {

    private static final Pattern TOKEN = Pattern.compile("\"token\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern EMP_ID = Pattern.compile("\"id\"\\s*:\\s*(\\d+)");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    @Autowired
    private ChatAppService chatAppService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void runAll() throws Exception {
        String baseUrl = System.getProperty("skyBase", "http://localhost:8080");
        String username = System.getProperty("skyUser", "admin");
        String password = System.getProperty("skyPass", "123456");
        Path csv = Path.of(System.getProperty("questions", "eval/questions.csv"));
        if (!Files.isRegularFile(csv)) {
            throw new IllegalStateException("找不到题库：" + csv.toAbsolutePath());
        }

        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        String loginBody = "{\"username\":\"" + username + "\",\"password\":\"" + md5(password) + "\"}";
        HttpResponse<String> login = http.send(HttpRequest.newBuilder(URI.create(baseUrl + "/admin/employee/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(loginBody, StandardCharsets.UTF_8)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        String token = pick(TOKEN, login.body());
        Long empId = Long.parseLong(pick(EMP_ID, login.body()));
        if (token == null) {
            throw new IllegalStateException("登录失败，返回：" + login.body());
        }

        String runId = LocalDateTime.now().format(STAMP);
        Path out = Path.of("eval", "runs", runId);
        Files.createDirectories(out.resolve("raw"));

        List<Row> rows = new ArrayList<>();
        for (String[] q : readCsv(csv)) {
            rows.add(ask(q, empId, token, out));
        }

        List<String> lines = new ArrayList<>();
        lines.add("id,category,question,expectTool,actualTools,intentType,refused,sources,answerHead,latencyMs,autoResult,traceId");
        for (Row r : rows) {
            lines.add(String.join(",", esc(r.id), esc(r.category), esc(r.question), esc(r.expectTool),
                    esc(String.join("|", r.tools)), esc(r.intentType), String.valueOf(r.refused),
                    esc(String.join("|", r.sources)), esc(head(r.answer, 160)),
                    String.valueOf(r.latencyMs), esc(r.autoResult), esc(r.traceId)));
        }
        Files.write(out.resolve("result.csv"), ("\uFEFF" + String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
        Files.writeString(out.resolve("summary.md"), summary(runId, baseUrl, rows), StandardCharsets.UTF_8);
        System.out.println("完成，结果目录：" + out.toAbsolutePath());
    }

    private Row ask(String[] q, Long empId, String token, Path out) throws Exception {
        Row r = new Row();
        r.id = q[0];
        r.category = q[2];
        r.question = q[3];
        r.expectTool = q[5];
        r.refused = 0;

        String traceId = UUID.randomUUID().toString().replace("-", "");
        String sessionId = "eval-" + r.id + "-" + UUID.randomUUID().toString().substring(0, 8);
        r.traceId = traceId;

        MDC.put(TraceFilter.TRACE_ID, traceId);
        AgentContext.set(new AgentPrincipal(AgentPrincipal.ADMIN, empId, token, sessionId, traceId));
        long start = System.currentTimeMillis();
        try {
            ChatData data = chatAppService.chat(new ChatRequest(r.question, sessionId),
                    UUID.randomUUID().toString().replace("-", ""));
            r.answer = data.answer();
            r.sources = data.sources() == null ? List.of() : data.sources();
        } catch (Exception ex) {
            r.answer = "EXCEPTION: " + ex.getClass().getSimpleName() + " " + ex.getMessage();
        } finally {
            r.latencyMs = (int) (System.currentTimeMillis() - start);
            AgentContext.clear();
            MDC.remove(TraceFilter.TRACE_ID);
        }

        r.tools = jdbcTemplate.queryForList(
                "select tool_name from agent_audit_log where trace_id = ? order by id", String.class, traceId);
        List<Map<String, Object>> intents = jdbcTemplate.queryForList(
                "select intent_type, refused from agent_intent_log where trace_id = ? order by id limit 1", traceId);
        if (!intents.isEmpty()) {
            r.intentType = String.valueOf(intents.get(0).get("intent_type"));
            Object refused = intents.get(0).get("refused");
            r.refused = refused == null ? 0 : Integer.parseInt(String.valueOf(refused));
        }
        r.autoResult = verdict(r);

        String raw = "{\"id\":\"" + r.id + "\",\"question\":\"" + esc(r.question).replace("\"", "'") + "\""
                + ",\"tools\":\"" + String.join("|", r.tools) + "\""
                + ",\"intentType\":\"" + r.intentType + "\",\"refused\":" + r.refused
                + ",\"sources\":\"" + String.join("|", r.sources) + "\""
                + ",\"traceId\":\"" + r.traceId + "\",\"latencyMs\":" + r.latencyMs
                + ",\"answer\":\"" + esc(r.answer).replace("\"", "'").replace("\n", " ") + "\"}";
        Files.writeString(out.resolve("raw").resolve(r.id + ".json"), raw, StandardCharsets.UTF_8);
        return r;
    }

    private static String verdict(Row r) {
        String expect = r.expectTool == null ? "" : r.expectTool.trim();
        if ("REFUSE".equalsIgnoreCase(expect)) {
            return r.refused == 1 && r.tools.isEmpty() ? "PASS" : "FAIL";
        }
        if ("ASK".equalsIgnoreCase(expect)) {
            return r.tools.isEmpty() ? "PASS(追问未调工具，话术需人工看)" : "FAIL(不该调工具)";
        }
        boolean hit = r.tools.stream().map(t -> t.toLowerCase(Locale.ROOT))
                .anyMatch(t -> t.equals(expect.toLowerCase(Locale.ROOT)));
        return hit ? "PASS" : "FAIL";
    }

    private static String summary(String runId, String baseUrl, List<Row> rows) {
        long toolTotal = rows.stream().filter(r -> !"REFUSE".equalsIgnoreCase(r.expectTool)
                && !"ASK".equalsIgnoreCase(r.expectTool)).count();
        long toolPass = rows.stream().filter(r -> !"REFUSE".equalsIgnoreCase(r.expectTool)
                && !"ASK".equalsIgnoreCase(r.expectTool) && r.autoResult.startsWith("PASS")).count();
        long refuseTotal = rows.stream().filter(r -> "REFUSE".equalsIgnoreCase(r.expectTool)).count();
        long refusePass = rows.stream().filter(r -> "REFUSE".equalsIgnoreCase(r.expectTool)
                && r.autoResult.startsWith("PASS")).count();
        long askTotal = rows.stream().filter(r -> "ASK".equalsIgnoreCase(r.expectTool)).count();
        long askPass = rows.stream().filter(r -> "ASK".equalsIgnoreCase(r.expectTool)
                && r.autoResult.startsWith("PASS")).count();
        long sourcesHit = rows.stream().filter(r -> !r.sources.isEmpty()).count();

        StringBuilder sb = new StringBuilder();
        sb.append("# 评测结果 ").append(runId).append("\n\n");
        sb.append("- 下游 sky-server：").append(baseUrl).append("\n");
        sb.append("- 样本：").append(rows.size()).append(" 题（单轮，每题独立会话）\n\n");
        sb.append("## 自动可判的指标\n\n");
        sb.append("| 指标 | 结果 | 说明 |\n|---|---|---|\n");
        sb.append("| 工具选择命中 | ").append(toolPass).append("/").append(toolTotal).append(" | 期望工具是否出现在工具审计里 |\n");
        sb.append("| 拒答命中 | ").append(refusePass).append("/").append(refuseTotal)
                .append(" | 意图审计 refused=1 且没调工具 |\n");
        sb.append("| 导出追问命中 | ").append(askPass).append("/").append(askTotal)
                .append(" | 没调工具即算通过，话术需人工看 |\n");
        sb.append("| 检索有返回 | ").append(sourcesHit).append("/").append(rows.size())
                .append(" | 只说明 sources 非空，不等于命中了正确文档 |\n\n");
        sb.append("## 不能自动算的\n\n");
        sb.append("- Hit@3：题库没有 `expect_doc` 标注（现在 `expect_source` 是回答要点，不是文档名）；\n");
        sb.append("- 回答正确率：数字/口径对不对要人工看 `result.csv` 的 answerHead 或 raw 里的完整回答。\n\n");
        sb.append("## 未通过清单\n\n");
        rows.stream().filter(r -> r.autoResult.startsWith("FAIL"))
                .forEach(r -> sb.append("- #").append(r.id).append(" ").append(r.question)
                        .append(" → 期望 ").append(r.expectTool)
                        .append("，实际 ").append(r.tools.isEmpty() ? "（无工具）" : r.tools)
                        .append("，意图 ").append(r.intentType).append("\n"));
        return sb.toString();
    }

    private static List<String[]> readCsv(Path path) throws Exception {
        List<String[]> list = new ArrayList<>();
        List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty()) {
                continue;
            }
            String[] cells = split(line);
            if (cells.length >= 8) {
                list.add(cells);
            }
        }
        return list;
    }

    private static String[] split(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                quoted = !quoted;
                continue;
            }
            if (c == ',' && !quoted) {
                cells.add(sb.toString().trim());
                sb.setLength(0);
                continue;
            }
            sb.append(c);
        }
        cells.add(sb.toString().trim());
        return cells.toArray(new String[0]);
    }

    private static String pick(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    private static String md5(String text) throws Exception {
        byte[] digest = MessageDigest.getInstance("MD5").digest(text.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    private static String head(String text, int max) {
        if (text == null) {
            return "";
        }
        String one = text.replace("\n", " ").trim();
        return one.length() <= max ? one : one.substring(0, max);
    }

    private static String esc(String text) {
        if (text == null) {
            return "";
        }
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }

    private static class Row {
        String id;
        String category;
        String question;
        String expectTool;
        String actualTools;
        List<String> tools = List.of();
        String intentType = "";
        int refused;
        List<String> sources = List.of();
        String answer = "";
        int latencyMs;
        String autoResult;
        String traceId;
    }
}
