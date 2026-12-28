package com.insulator.common;

public record Result<T>(int code, String msg, T data) {
    public static <T> Result<T> ok(T value) { return new Result<>(0, "ok", value); }
    public static Result<Void> ok() { return new Result<>(0, "ok", null); }
    public static <T> Result<T> fail(int code, String message) { return new Result<>(code, message, null); }
}
