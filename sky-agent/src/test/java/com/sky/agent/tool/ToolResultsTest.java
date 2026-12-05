package com.sky.agent.tool;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ToolResultsTest {

    @Test
    void mapWithErrorIsFailure() {
        assertTrue(ToolResults.isFailure(Map.of("error", "查询失败")));
    }

    @Test
    void mapWithSuccessFalseIsFailure() {
        assertTrue(ToolResults.isFailure(Map.of("success", false)));
    }

    @Test
    void ordinaryMapIsNotFailure() {
        assertFalse(ToolResults.isFailure(Map.of("turnover", 751)));
    }

    @Test
    void nullIsNotFailure() {
        assertFalse(ToolResults.isFailure(null));
    }
}
