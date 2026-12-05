package com.sky.agent.eval;

import com.sky.agent.rag.KnowledgeBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfSystemProperty(named = "retrieval", matches = "true")
class RetrievalEvalTest {

    private static final int TOP_K = 3;
    private static final double THRESHOLD = 0.45;

    @Autowired
    private KnowledgeBase knowledgeBase;

    @Test
    void hitAt3() throws Exception {
        int chunks = Integer.getInteger("refreshKb", 0) == 1 ? knowledgeBase.refresh() : -1;

        Path csv = Path.of(System.getProperty("questions", "eval/questions.csv"));
        List<String[]> rows = readCsv(csv);

        List<String> out = new ArrayList<>();
        out.add("id,question,expectDoc,rank,hit1,hit3,top1,top2,top3,latencyMs,docRank");

        int total = 0;
        int hit1 = 0;
        int hit3 = 0;
        double mrr = 0;
        int docHit1 = 0;
        int docHit3 = 0;
        double docMrr = 0;
        long cost = 0;

        for (String[] q : rows) {
            if (q.length < 10 || !"true".equalsIgnoreCase(q[8].trim())) {
                continue;
            }
            String expect = q[9].trim();
            long started = System.currentTimeMillis();
            List<Document> docs = knowledgeBase.similaritySearch(SearchRequest.builder()
                    .query(q[3])
                    .topK(TOP_K)
                    .similarityThreshold(THRESHOLD)
                    .filterExpression("kb == 'admin'")
                    .build());
            long ms = System.currentTimeMillis() - started;
            cost += ms;

            List<String> keys = new ArrayList<>();
            List<String> docKeys = new ArrayList<>();
            for (Document doc : docs) {
                String src = String.valueOf(doc.getMetadata().getOrDefault("source", "?"));
                keys.add(src + "#" + doc.getMetadata().getOrDefault("section", "?"));
                docKeys.add(src);
            }
            int rank = keys.indexOf(expect) + 1;
            int docRank = docKeys.indexOf(expect.split("#")[0]) + 1;

            total++;
            if (rank == 1) {
                hit1++;
            }
            if (rank > 0) {
                hit3++;
                mrr += 1.0 / rank;
            }
            if (docRank == 1) {
                docHit1++;
            }
            if (docRank > 0) {
                docHit3++;
                docMrr += 1.0 / docRank;
            }

            List<String> line = new ArrayList<>();
            line.add(q[0]);
            line.add(q[3]);
            line.add(expect);
            line.add(String.valueOf(rank));
            line.add(rank == 1 ? "1" : "0");
            line.add(rank > 0 ? "1" : "0");
            for (int i = 0; i < TOP_K; i++) {
                line.add(i < keys.size() ? keys.get(i) : "");
            }
            line.add(String.valueOf(ms));
            line.add(String.valueOf(docRank));
            out.add(String.join(",", line.stream().map(RetrievalEvalTest::esc).toList()));
        }

        String ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path dir = Path.of("eval", "runs", ts + "-retrieval");
        Files.createDirectories(dir);
        Files.write(dir.resolve("retrieval.csv"),
                ("\uFEFF" + String.join("\n", out) + "\n").getBytes(StandardCharsets.UTF_8));

        double h1 = total == 0 ? 0 : (double) hit1 / total;
        double h3 = total == 0 ? 0 : (double) hit3 / total;
        double m = total == 0 ? 0 : mrr / total;
        double dh1 = total == 0 ? 0 : (double) docHit1 / total;
        double dh3 = total == 0 ? 0 : (double) docHit3 / total;
        double dm = total == 0 ? 0 : docMrr / total;

        StringBuilder sb = new StringBuilder();
        sb.append("# 检索评测（Hit@").append(TOP_K).append("）\n\n");
        sb.append("- 题库：").append(csv.toAbsolutePath()).append('\n');
        sb.append("- 参数：topK=").append(TOP_K).append("，similarityThreshold=").append(THRESHOLD).append("，filter kb == 'admin'\n");
        sb.append("- 向量库块数：").append(chunks < 0 ? "沿用现有向量库（本次未重建）" : chunks + "（本次已重建）").append('\n');
        sb.append("- 计入统计的题数：").append(total).append("（need_rag=true 的题）\n\n");
        sb.append("## 小节级（回答要点所在小节要出现在前 3）\n\n");
        sb.append("- Hit@1：").append(String.format("%.3f", h1)).append('\n');
        sb.append("- Hit@").append(TOP_K).append("：").append(String.format("%.3f", h3)).append('\n');
        sb.append("- MRR：").append(String.format("%.3f", m)).append('\n');
        sb.append("- 命中数：Hit@1 ").append(hit1).append(" 题，Hit@").append(TOP_K).append(" ").append(hit3).append(" 题\n\n");
        sb.append("## 文档级（对的知识文档出现在前 3 就算命中）\n\n");
        sb.append("- Hit@1：").append(String.format("%.3f", dh1)).append('\n');
        sb.append("- Hit@").append(TOP_K).append("：").append(String.format("%.3f", dh3)).append('\n');
        sb.append("- MRR：").append(String.format("%.3f", dm)).append('\n');
        sb.append("- 命中数：Hit@1 ").append(docHit1).append(" 题，Hit@").append(TOP_K).append(" ").append(docHit3).append(" 题\n\n");
        sb.append("- 单题平均检索耗时：").append(total == 0 ? 0 : cost / total).append(" ms\n");
        Files.write(dir.resolve("summary.md"), sb.toString().getBytes(StandardCharsets.UTF_8));

        System.out.println(sb);
        System.out.println("TOP_K_RESULT " + hit1 + "/" + hit3 + "/" + docHit1 + "/" + docHit3 + "/" + total);
    }

    private static List<String[]> readCsv(Path path) throws Exception {
        List<String[]> list = new ArrayList<>();
        List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i).strip();
            if (line.isEmpty()) {
                continue;
            }
            String[] cells = line.split(",", -1);
            if (cells.length >= 10) {
                list.add(cells);
            }
        }
        return list;
    }

    private static String esc(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(",") || value.contains("\"")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
