package com.sky.agent.common;

public final class TextMask {

    private TextMask() {
    }

    public static String mask(String text) {
        if (text == null) {
            return "";
        }
        return text.replaceAll("(1\\d{2})\\d{4}(\\d{4})", "$1****$2");
    }

    public static String cut(String text, int max) {
        String masked = mask(text);
        if (masked.length() <= max) {
            return masked;
        }
        return masked.substring(0, max);
    }
}
