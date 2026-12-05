package com.sky.agent.common;

import java.util.UUID;

public record ApiResult<T>(int code, String msg, T data) {

    public static <T> ApiResult<T> ok(T data) {
        return new ApiResult<>(1, "success", data);
    }

    public static ApiResult<Void> fail(String msg) {
        return new ApiResult<>(0, msg, null);
    }

    public static String newTraceId() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
