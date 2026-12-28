package com.insulator.security;

import java.io.Serializable;

public record SessionUser(long userId, String username, String displayName, String roleCode)
        implements Serializable {}
