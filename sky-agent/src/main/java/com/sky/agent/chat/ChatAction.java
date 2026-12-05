package com.sky.agent.chat;

public record ChatAction(String type, String label, String url, String fileName, String expiresAt) {
}
