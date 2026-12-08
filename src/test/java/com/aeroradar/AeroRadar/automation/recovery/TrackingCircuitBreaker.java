package com.aeroradar.AeroRadar.automation.recovery;

import java.util.ArrayList;
import java.util.List;

public final class TrackingCircuitBreaker {
    public enum State { CLOSED, OPEN, HALF_OPEN }
    public record Transition(State from, State to, String reason, int failures, int probes, long atNanos) {}
    private static final int HISTORY_LIMIT = 64;

    private final int threshold;
    private final int probeLimit;
    private final List<Transition> transitions = new ArrayList<>();
    private State state = State.CLOSED;
    private int failures;
    private int probes;
    private String terminalReason;

    public TrackingCircuitBreaker(int threshold, int probeLimit) {
        if (threshold < 1 || probeLimit < 1) throw new IllegalArgumentException("Thresholds must be positive");
        this.threshold = threshold;
        this.probeLimit = probeLimit;
    }

    public boolean permitsNormalAttempt() {
        return state == State.CLOSED && terminalReason == null;
    }

    public void failed(String reason, boolean recoverable) {
        if (terminalReason != null) return;
        failures++;
        if (!recoverable) terminalReason = reason;
        if (state == State.HALF_OPEN && probes == probeLimit && terminalReason == null) {
            terminalReason = "RECOVERY_EXHAUSTED";
        }
        if (!recoverable || failures >= threshold || state == State.HALF_OPEN) change(State.OPEN, reason);
    }

    /** Called by the driver only after its bounded wait for a fresh pixels-and-geometry sample. */
    public boolean beginProbe() {
        if (state != State.OPEN || terminalReason != null || probes >= probeLimit) return false;
        probes++;
        change(State.HALF_OPEN, "FRESH_SAMPLE_READY");
        return true;
    }

    public void succeeded() {
        if (terminalReason != null || state == State.OPEN) throw new IllegalStateException("No attempt is active");
        change(State.CLOSED, "TRACKING_CONFIRMED");
        failures = 0;
        probes = 0;
    }

    public void recoveryTimedOut(String reason) {
        if (state != State.OPEN) throw new IllegalStateException("Recovery requires an open breaker");
        terminalReason = "RECOVERY_SAMPLE_UNAVAILABLE:" + reason;
    }

    private void change(State next, String reason) {
        if (next == state) return;
        if (transitions.size() == HISTORY_LIMIT) transitions.removeFirst();
        transitions.add(new Transition(state, next, reason, failures, probes, System.nanoTime()));
        state = next;
    }

    public State state() { return state; }
    public String terminalReason() { return terminalReason; }
    public List<Transition> transitions() { return List.copyOf(transitions); }
}
