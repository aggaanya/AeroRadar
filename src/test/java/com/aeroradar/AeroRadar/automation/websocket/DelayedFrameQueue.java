package com.aeroradar.AeroRadar.automation.websocket;

import java.util.ArrayDeque;
import java.util.Deque;

final class DelayedFrameQueue<T> {
    private final int capacity;
    private final Deque<Entry<T>> entries = new ArrayDeque<>();

    DelayedFrameQueue(int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("Queue capacity must be positive");
        this.capacity = capacity;
    }

    boolean offer(long arrival, long delay, T payload) {
        if (entries.size() == capacity) return false;
        entries.addLast(new Entry<>(arrival + delay, payload));
        return true;
    }

    T pollDue(long now) {
        var first = entries.peekFirst();
        return first == null || now - first.deadline() < 0 ? null : removeFirst();
    }

    T removeFirst() {
        return entries.removeFirst().payload();
    }

    int size() {
        return entries.size();
    }

    private record Entry<T>(long deadline, T payload) {}
}
