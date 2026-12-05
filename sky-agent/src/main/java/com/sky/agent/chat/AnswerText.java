package com.sky.agent.chat;

/**
 * 发给用户之前去掉知识库文件名，避免回答里出现“来源：报表口径.md”。
 */
public final class AnswerText {

    private AnswerText() {
    }

    public static String clean(String answer) {
        if (answer == null || answer.isBlank()) {
            return answer;
        }
        String cleaned = answer
                .replaceAll("(?i)来源\\s*[:：][^\\n。；]*", "")
                .replaceAll("(?i)[\\w\\u4e00-\\u9fa5_-]+\\.md", "");
        return cleaned.replaceAll("[ \\t]+\\n", "\n").replaceAll("\\n{3,}", "\n\n").trim();
    }
}
