// Test contract only; production implementations are supplied by part B.
package com.insulator.common;
public record Result<T>(int code,String msg,T data) {
    public static <T> Result<T> ok(T value) { return new Result<>(0,"ok",value); }
}

