package com.aeroradar.AeroRadar.simulation;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SimulationSchedulerTest {
    @Test
    void schedulesOneFixedDelayTaskAndContinuesAfterFailure() throws InterruptedException {
        ScheduledExecutorService executor = mock(ScheduledExecutorService.class);
        when(executor.awaitTermination(2, TimeUnit.SECONDS)).thenReturn(true);
        AtomicInteger attempts = new AtomicInteger();
        AtomicInteger successful = new AtomicInteger();
        SimulationScheduler scheduler = new SimulationScheduler(Duration.ofMillis(37), true, () -> {
            if (attempts.incrementAndGet() == 1) {
                throw new IllegalStateException("Injected scheduler test failure");
            }
            successful.incrementAndGet();
        }, () -> executor);

        scheduler.start();
        scheduler.start();
        assertTrue(scheduler.isRunning());
        ArgumentCaptor<Runnable> task = ArgumentCaptor.forClass(Runnable.class);
        verify(executor).scheduleWithFixedDelay(task.capture(), eq(37L), eq(37L), eq(TimeUnit.MILLISECONDS));
        task.getValue().run();
        task.getValue().run();
        assertEquals(2, attempts.get());
        assertEquals(1, successful.get());

        scheduler.stop();
        verify(executor).shutdownNow();
        verify(executor).awaitTermination(2, TimeUnit.SECONDS);
        assertFalse(scheduler.isRunning());
    }

    @Test
    void disabledSchedulerCreatesNoExecutor() {
        SimulationScheduler scheduler = new SimulationScheduler(Duration.ofMillis(250), false,
                () -> { throw new AssertionError("Disabled scheduler ran a tick"); },
                () -> { throw new AssertionError("Disabled scheduler created an executor"); });
        scheduler.start();
        assertFalse(scheduler.isRunning());
        scheduler.stop();
    }
}
