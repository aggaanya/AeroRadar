package com.aeroradar.AeroRadar.automation.websocket;

public record DelayedFrame(InterceptedFrame frame, long connectionIndex, long configuredDelayMillis,
                           long deadlineNanos, int queueDepth) {
    public Long elapsedNanos() {
        return frame.forwardingNanos() == null ? null : frame.forwardingNanos() - frame.interceptedNanos();
    }

    public Long overshootNanos() {
        return frame.forwardingNanos() == null ? null : frame.forwardingNanos() - deadlineNanos;
    }
}
