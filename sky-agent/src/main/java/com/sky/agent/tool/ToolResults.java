package com.sky.agent.tool;

import java.util.Map;

public final class ToolResults {

    private ToolResults() {
    }

    public static boolean isFailure(Object result) {
        if (result == null) {
            return false;
        }
        if (!(result instanceof Map<?, ?> map)) {
            return false;
        }
        if (map.containsKey("error")) {
            return true;
        }
        Object success = map.get("success");
        return Boolean.FALSE.equals(success);
    }
}
