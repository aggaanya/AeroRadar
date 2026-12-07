package com.aeroradar.AeroRadar.automation.websocket;

import org.junit.jupiter.api.Test;

import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;

class DelaySchedulingTest {
    @Test
    void computesOneBasedCappedFibonacciWithoutOverflow() {
        var policy = new FibonacciDelayPolicy();
        assertArrayEquals(new long[] {1000, 1000, 2000, 3000, 5000, 8000, 8000},
                LongStream.rangeClosed(1, 7).map(policy::delayMillis).toArray());
        assertEquals(8000, policy.delayMillis(Long.MAX_VALUE));
        assertThrows(IllegalArgumentException.class, () -> policy.delayMillis(0));
        assertThrows(IllegalArgumentException.class, () -> policy.delayMillis(-1));
    }

    @Test
    void respectsIndependentDeadlinesAndFifoWithTiedDeadlines() {
        var queue = new DelayedFrameQueue<String>(3);
        assertTrue(queue.offer(10, 100, "first"));
        assertTrue(queue.offer(20, 90, "second"));
        assertTrue(queue.offer(30, 200, "third"));
        assertFalse(queue.offer(31, 200, "overflow"));
        assertNull(queue.pollDue(109));
        assertEquals("first", queue.pollDue(110));
        assertEquals("second", queue.pollDue(110));
        assertNull(queue.pollDue(229));
        assertEquals("third", queue.pollDue(230));
        assertNull(queue.pollDue(1000));
    }

    @Test
    void comparesMonotonicDeadlinesAcrossCounterWrap() {
        var queue = new DelayedFrameQueue<String>(1);
        assertTrue(queue.offer(Long.MAX_VALUE, 2, "wrap"));
        assertNull(queue.pollDue(Long.MIN_VALUE));
        assertEquals("wrap", queue.pollDue(Long.MIN_VALUE + 1));
    }
}
