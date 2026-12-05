package com.sky.agent.rag;

import com.sky.agent.config.AgentProperties;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

@Component
public class KnowledgeBase implements VectorStore {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeBase.class);
    private static final int CHUNK = 700;
    private static final int OVERLAP = 100;

    private final AgentProperties properties;
    private final EmbeddingModel embeddingModel;
    private SimpleVectorStore store;

    public KnowledgeBase(AgentProperties properties, EmbeddingModel embeddingModel) {
        this.properties = properties;
        this.embeddingModel = embeddingModel;
    }

    @PostConstruct
    public void init() {
        this.store = SimpleVectorStore.builder(embeddingModel).build();
        Path file = Path.of(properties.getVectorStorePath());
        if (Files.exists(file)) {
            store.load(file.toFile());
            log.info("已加载本地向量库 {}", file.toAbsolutePath());
            return;
        }
        if (properties.zhipuReady()) {
            refresh();
        } else {
            log.warn("未配置 ZHIPU_API_KEY，跳过向量库构建。这不是关键词检索。");
        }
    }

    public synchronized int refresh() {
        if (!properties.zhipuReady()) {
            throw new IllegalArgumentException("未配置 ZHIPU_API_KEY，无法做向量检索");
        }
        List<Document> documents = loadDocuments();
        SimpleVectorStore rebuilt = SimpleVectorStore.builder(embeddingModel).build();
        if (!documents.isEmpty()) {
            rebuilt.add(documents);
        }
        Path file = Path.of(properties.getVectorStorePath());
        try {
            Files.createDirectories(file.getParent() == null ? Path.of(".") : file.getParent());
        } catch (IOException ex) {
            throw new IllegalStateException("无法创建向量库目录");
        }
        rebuilt.save(file.toFile());
        this.store = rebuilt;
        log.info("向量库已刷新，文档块 {} 个", documents.size());
        return documents.size();
    }

    public List<String> sources(String role, String question) {
        String kb = "admin";
        if (!properties.zhipuReady()) {
            return List.of();
        }
        List<Document> docs = similaritySearch(SearchRequest.builder()
                .query(question)
                .topK(3)
                .similarityThreshold(0.45)
                .filterExpression("kb == '" + kb + "'")
                .build());
        return docs.stream()
                .map(doc -> String.valueOf(doc.getMetadata().getOrDefault("source", "未知来源")))
                .distinct()
                .toList();
    }

    @Override
    public void add(List<Document> documents) {
        store.add(documents);
    }

    @Override
    public void delete(List<String> idList) {
        store.delete(idList);
    }

    @Override
    public void delete(Filter.Expression filterExpression) {
        store.delete(filterExpression);
    }

    @Override
    public List<Document> similaritySearch(SearchRequest request) {
        if (!properties.zhipuReady() || store == null) {
            return List.of();
        }
        try {
            return store.similaritySearch(request);
        } catch (Exception ex) {
            log.warn("向量检索失败：{}", ex.getMessage());
            return List.of();
        }
    }

    private List<Document> loadDocuments() {
        Path root = Path.of(properties.getKbDir());
        if (!Files.isDirectory(root)) {
            log.warn("知识库目录不存在：{}", root.toAbsolutePath());
            return List.of();
        }
        List<Document> documents = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(root)) {
            paths.filter(path -> path.toString().endsWith(".md")).forEach(path -> documents.addAll(readFile(root, path)));
        } catch (IOException ex) {
            throw new IllegalStateException("读取知识库失败");
        }
        return documents;
    }

    private List<Document> readFile(Path root, Path file) {
        String kb = root.relativize(file).getName(0).toString();
        String source = file.getFileName().toString();
        String text;
        try {
            text = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return List.of();
        }
        String updatedAt = text.lines().filter(line -> line.startsWith("更新时间")).findFirst().orElse("更新时间：未知");
        List<Document> documents = new ArrayList<>();
        String[] sections = text.split("(?m)^## ");
        int index = 0;
        for (String section : sections) {
            String body = section.strip();
            if (body.isBlank()) {
                continue;
            }
            String title = body.lines().findFirst().orElse(source);
            if (index == 0 && body.length() < 80) {
                index++;
                continue;
            }
            String header = source.replace(".md", "") + " / " + title.replace("#", "").trim() + "\n";
            for (String chunk : chunks(body)) {
                Map<String, Object> metadata = new LinkedHashMap<>();
                metadata.put("kb", kb);
                metadata.put("source", source);
                metadata.put("section", title);
                metadata.put("updatedAt", updatedAt.replace("更新时间：", "").trim());
                documents.add(Document.builder().text(header + chunk).metadata(metadata).build());
                index++;
            }
        }
        log.info("载入知识 {} / {}，块 {}", kb, source, index);
        return documents;
    }

    public static List<String> chunks(String text) {
        String normalized = text.replace("\r\n", "\n").strip();
        if (normalized.length() <= 800) {
            return List.of(normalized);
        }
        List<String> parts = new ArrayList<>();
        int start = 0;
        while (start < normalized.length()) {
            int end = Math.min(start + CHUNK, normalized.length());
            parts.add(normalized.substring(start, end));
            if (end >= normalized.length()) {
                break;
            }
            start = end - OVERLAP;
        }
        return parts;
    }
}
