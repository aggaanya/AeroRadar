package com.aeroradar.AeroRadar.automation.recovery;

import com.aeroradar.AeroRadar.automation.pixel.CanvasPixelDetector;
import com.aeroradar.AeroRadar.automation.pointer.PrecisionMouseController;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class TrackingRecovery {
    private static final Set<String> TERMINAL = Set.of("PAGE_CLOSED", "BROWSER_CLOSED", "STALE_STREAM", "INPUT_CLEANUP_FAILED");
    private final TrackingCircuitBreaker breaker;
    private final CanvasPixelDetector detector;
    private final PrecisionMouseController pointer;

    public record RecoveryResult(List<PrecisionMouseController.Attempt> attempts, String terminalReason,
                                 Duration elapsed) {}

    public TrackingRecovery(TrackingCircuitBreaker breaker, CanvasPixelDetector detector,
                            PrecisionMouseController pointer) {
        this.breaker = breaker;
        this.detector = detector;
        this.pointer = pointer;
    }

    public RecoveryResult confirm(Map<String, Object> detection, Duration paintTimeout) {
        long started = System.nanoTime();
        var attempts = new ArrayList<PrecisionMouseController.Attempt>();
        Map<String, Object> hint = detection;
        if (breaker.permitsNormalAttempt()) {
            var initial = pointer.confirm(detection);
            attempts.add(initial);
            report(initial);
        }
        while (breaker.state() == TrackingCircuitBreaker.State.OPEN && breaker.terminalReason() == null) {
            var fresh = detector.awaitRecovery(hint, paintTimeout);
            if (fresh.containsKey("failure")) {
                String reason = fresh.get("failure").toString();
                if (TERMINAL.contains(reason)) breaker.failed(reason, false);
                else breaker.recoveryTimedOut(reason);
                break;
            }
            if (!breaker.beginProbe()) throw new IllegalStateException("A fresh probe was denied");
            var probe = pointer.confirm(fresh);
            attempts.add(probe);
            hint = fresh;
            report(probe);
        }
        return new RecoveryResult(List.copyOf(attempts), breaker.terminalReason(),
                Duration.ofNanos(System.nanoTime() - started));
    }

    private void report(PrecisionMouseController.Attempt attempt) {
        if (attempt.successful()) breaker.succeeded();
        else breaker.failed(attempt.outcome(), !TERMINAL.contains(attempt.outcome()));
    }
}
