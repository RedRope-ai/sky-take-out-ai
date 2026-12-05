package com.sky.agent.audit;

import com.sky.agent.common.TextMask;
import com.sky.agent.intent.IntentService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IntentAuditTest {

    @Test
    void refusedFollowsIntentKind() {
        IntentService intent = new IntentService();
        assertFalse(intent.recognize("今日营业额是多少").refused());
        assertFalse(intent.recognize("待接单有多少").refused());
        assertTrue(intent.recognize("帮我接一下单").refused());
        assertTrue(intent.recognize("今天天气怎么样").refused());
    }

    @Test
    void messageMaskedIsCutTo200() {
        String raw = "联系电话13812345678然后" + "问".repeat(200);
        String cut = TextMask.cut(raw, 200);
        assertEquals(200, cut.length());
        assertTrue(cut.contains("138****5678"));
        assertFalse(cut.contains("13812345678"));
    }
}
