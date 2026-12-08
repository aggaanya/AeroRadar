package com.aeroradar.AeroRadar.automation.recovery;

import org.junit.jupiter.api.Test;

import static com.aeroradar.AeroRadar.automation.recovery.TrackingCircuitBreaker.State.*;
import static org.junit.jupiter.api.Assertions.*;

class TrackingCircuitBreakerTest {
    @Test
    void appliesAThresholdAllowsOneProbeAndResetsOnSuccess() {
        var breaker = new TrackingCircuitBreaker(2, 2);
        breaker.failed("STALE_DETECTION", true);
        assertTrue(breaker.permitsNormalAttempt());
        breaker.failed("GEOMETRY_CHANGED", true);
        assertFalse(breaker.permitsNormalAttempt());
        assertEquals(OPEN, breaker.state());
        assertTrue(breaker.beginProbe());
        assertEquals(HALF_OPEN, breaker.state());
        assertFalse(breaker.beginProbe());
        breaker.succeeded();
        assertEquals(CLOSED, breaker.state());
        assertEquals(3, breaker.transitions().size());
        breaker.failed("HOVER_FAILED", true);
        assertEquals(CLOSED, breaker.state());
    }

    @Test
    void reopensOnFailedProbeAndTerminatesWhenItsBudgetIsExhausted() {
        var breaker = new TrackingCircuitBreaker(1, 2);
        breaker.failed("QUEUE_OVERFLOW", true);
        assertTrue(breaker.beginProbe());
        breaker.failed("ACTIVE_CLUSTER_MISSING", true);
        assertEquals(OPEN, breaker.state());
        assertTrue(breaker.beginProbe());
        breaker.failed("TIMING_VIOLATION", true);
        assertEquals(OPEN, breaker.state());
        assertEquals("RECOVERY_EXHAUSTED", breaker.terminalReason());
        assertFalse(breaker.beginProbe());
    }

    @Test
    void treatsLostBrowserAndUnavailableFreshPaintAsTerminal() {
        var closedPage = new TrackingCircuitBreaker(3, 2);
        closedPage.failed("PAGE_CLOSED", false);
        assertEquals("PAGE_CLOSED", closedPage.terminalReason());
        assertFalse(closedPage.beginProbe());

        var noPaint = new TrackingCircuitBreaker(1, 2);
        noPaint.failed("FRESH_PAINT_REQUIRED", true);
        noPaint.recoveryTimedOut("FRESH_PAINT_REQUIRED");
        assertEquals("RECOVERY_SAMPLE_UNAVAILABLE:FRESH_PAINT_REQUIRED", noPaint.terminalReason());
        assertFalse(noPaint.permitsNormalAttempt());
    }
}
