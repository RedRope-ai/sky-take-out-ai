package com.sky.agent.intent;

import com.sky.agent.config.DotenvEnvironmentPostProcessor;
import com.sky.agent.rag.KnowledgeBase;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentLocalTest {

    @Test
    void adminIntentSeparatesWhatItCanDo() {
        IntentService intent = new IntentService();
        assertEquals(IntentService.Kind.UNSUPPORTED, intent.recognize("帮我接一下单").kind());
        assertEquals(IntentService.Kind.UNSUPPORTED, intent.recognize("帮我全部订单都接单").kind());
        assertEquals(IntentService.Kind.UNSUPPORTED, intent.recognize("帮我改价成 18 块").kind());
        assertEquals("查询待接单数量", intent.recognize("待接单有多少").name());
        assertEquals("查询待接单数量", intent.recognize("看看我有没有未接的单").name());
        assertEquals("查询待接单数量", intent.recognize("看看接单数量").name());
        assertEquals("查询待接单数量", intent.recognize("今天的接单数量").name());
        assertEquals("查询待接单数量", intent.recognize("今天接了几单").name());
        assertEquals("查询待接单数量", intent.recognize("接了多少单").name());
        assertEquals("确认上一问并直接查询", intent.recognize("对，看今天的").name());
        assertEquals("查询有效订单", intent.recognize("今天的订单有多少").name());
        assertEquals(IntentService.Kind.SUPPORTED, intent.recognize("今日营业额是多少").kind());
        assertEquals(IntentService.Kind.SUPPORTED, intent.recognize("近7天订单趋势").kind());
    }

    @Test
    void offTopicGetsABusinessHint() {
        IntentService intent = new IntentService();
        assertEquals(IntentService.Kind.OFF_TOPIC, intent.recognize("编写贪吃蛇的代码").kind());
        assertEquals(IntentService.Kind.OFF_TOPIC, intent.recognize("今天天气怎么样").kind());
        assertEquals(IntentService.Kind.OFF_TOPIC, intent.recognize("  ").kind());
    }

    @Test
    void chunksOverlap() {
        String text = "餐".repeat(1500);
        var parts = KnowledgeBase.chunks(text);
        assertTrue(parts.size() >= 2);
        assertTrue(parts.get(0).length() <= 800);
    }

    @Test
    void jwtMatchesSkyShortSecret() {
        String secret = "itcast";
        Map<String, Object> body = new HashMap<>();
        body.put("userId", 7);
        String token = Jwts.builder()
                .setClaims(body)
                .signWith(SignatureAlgorithm.HS256, secret.getBytes(StandardCharsets.UTF_8))
                .setExpiration(new Date(System.currentTimeMillis() + 60_000))
                .compact();
        var claims = Jwts.parser()
                .setSigningKey(secret.getBytes(StandardCharsets.UTF_8))
                .parseClaimsJws(token)
                .getBody();
        assertEquals("7", claims.get("userId").toString());
    }

    @Test
    void dotenvParsesPlaceholdersWithoutKeepingQuotes() {
        Map<String, String> map = DotenvEnvironmentPostProcessor.parseLines(List.of(
                "# comment",
                "DEEPSEEK_API_KEY=\"abc\"",
                "export ZHIPU_API_KEY='xyz'",
                "SKY_BASE_URL=http://127.0.0.1:8080",
                "broken"
        ));
        assertEquals("abc", map.get("DEEPSEEK_API_KEY"));
        assertEquals("xyz", map.get("ZHIPU_API_KEY"));
        assertEquals("http://127.0.0.1:8080", map.get("SKY_BASE_URL"));
        assertEquals(3, map.size());
    }
}
