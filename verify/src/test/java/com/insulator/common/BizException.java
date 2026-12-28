// Test contract only; production implementations are supplied by part B.
package com.insulator.common;
public class BizException extends RuntimeException {
    public final int code;
    public BizException(int code,String message) { super(message); this.code=code; }
}

