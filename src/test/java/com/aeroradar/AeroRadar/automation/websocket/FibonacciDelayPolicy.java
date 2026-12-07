package com.aeroradar.AeroRadar.automation.websocket;

public final class FibonacciDelayPolicy {
    public long delayMillis(long connectionIndex) {
        if (connectionIndex < 1) throw new IllegalArgumentException("Frame index must be positive");
        return switch ((int) Math.min(connectionIndex, 6)) {
            case 1, 2 -> 1_000;
            case 3 -> 2_000;
            case 4 -> 3_000;
            case 5 -> 5_000;
            default -> 8_000;
        };
    }
}
