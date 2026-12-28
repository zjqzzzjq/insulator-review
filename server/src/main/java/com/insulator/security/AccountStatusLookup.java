package com.insulator.security;

public interface AccountStatusLookup {
    boolean isActive(long userId);
}
