// Test contract only; production implementations are supplied by part B.
package com.insulator.security;
import java.lang.annotation.*;
@Retention(RetentionPolicy.RUNTIME) @Target(ElementType.METHOD)
public @interface RequireRole { String[] value(); }

