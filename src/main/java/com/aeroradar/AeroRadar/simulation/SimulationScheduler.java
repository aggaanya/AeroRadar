package com.aeroradar.AeroRadar.simulation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

public final class SimulationScheduler implements SmartLifecycle {
    private static final Logger log = LoggerFactory.getLogger(SimulationScheduler.class);

    private final long tickMillis;
    private final boolean enabled;
    private final Runnable tick;
    private final Supplier<ScheduledExecutorService> executorFactory;
    private ScheduledExecutorService executor;

    public SimulationScheduler(Duration tickDuration, boolean enabled, Runnable tick) {
        this(tickDuration, enabled, tick, () -> Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name("radar-simulation").daemon().factory()));
    }

    SimulationScheduler(Duration tickDuration, boolean enabled, Runnable tick,
                        Supplier<ScheduledExecutorService> executorFactory) {
        tickMillis = tickDuration.toMillis();
        this.enabled = enabled;
        this.tick = tick;
        this.executorFactory = executorFactory;
    }

    @Override
    public synchronized void start() {
        if (enabled && executor == null) {
            ScheduledExecutorService started = executorFactory.get();
            try {
                started.scheduleWithFixedDelay(this::advanceSafely, tickMillis, tickMillis, TimeUnit.MILLISECONDS);
                executor = started;
            } catch (RuntimeException failure) {
                started.shutdownNow();
                throw failure;
            }
        }
    }

    @Override
    public synchronized void stop() {
        if (executor != null) {
            executor.shutdownNow();
            try {
                if (executor.awaitTermination(2, TimeUnit.SECONDS)) {
                    executor = null;
                } else {
                    log.warn("radar_scheduler_stop_timeout");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public synchronized boolean isRunning() {
        return executor != null && !executor.isShutdown();
    }

    private void advanceSafely() {
        try {
            tick.run();
        } catch (RuntimeException failure) {
            log.error("radar_tick_failed failureType={}", failure.getClass().getSimpleName());
        }
    }
}
