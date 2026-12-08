package com.aeroradar.AeroRadar.automation.pointer;

import org.junit.jupiter.api.Test;

import static com.aeroradar.AeroRadar.automation.pointer.PrecisionMouseController.inTimingWindow;
import static org.junit.jupiter.api.Assertions.*;

class InteractionTimingTest {
    @Test
    void checksBothInclusiveBoundsAndRejectsViolations() {
        assertFalse(inTimingWindow(Math.nextDown(30.0)));
        assertTrue(inTimingWindow(30));
        assertTrue(inTimingWindow(64));
        assertTrue(inTimingWindow(100));
        assertFalse(inTimingWindow(Math.nextUp(100.0)));
        assertFalse(inTimingWindow(Double.NaN));
    }
}
