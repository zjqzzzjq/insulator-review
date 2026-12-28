package com.insulator.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

public final class PasswordUtil {
    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder(12);
    private PasswordUtil() {}
    public static String hash(String raw) { return "$prehash$"+ENCODER.encode(prehash(raw)); }
    public static boolean matches(String raw, String encoded) {
        if(raw==null||encoded==null)return false;
        if(encoded.startsWith("$prehash$"))return ENCODER.matches(prehash(raw),encoded.substring("$prehash$".length()));
        return ENCODER.matches(raw,encoded);
    }
    private static String prehash(String raw) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException impossible){throw new IllegalStateException("SHA-256 is unavailable",impossible);}
    }
}
