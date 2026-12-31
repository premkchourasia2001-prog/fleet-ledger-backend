package com.fleetledger.util;

import java.security.SecureRandom;

public final class PublicIdGenerator {

    private static final SecureRandom RANDOM = new SecureRandom();

    private PublicIdGenerator() {}

    public static String generate(String prefix) {
        long digits = 1_000_000_000_000L + (Math.abs(RANDOM.nextLong()) % 9_000_000_000_000L);
        return prefix + "-" + digits;
    }
}