package com.siberalt.singularity.strategy.signal;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class ResettingSignalSourceTest {
    @Test
    void resetsOnlyOnTheMatchingSignalAndPassesItThrough() {
        Signal tracking = new Signal(-0.7, 1).withType(SignalType.UPSIDE);
        var readings = List.of(tracking, Signal.SHORT_ENTRY, Signal.NEUTRAL).iterator();
        var resets = new AtomicInteger();
        var source = new ResettingSignalSource(candles -> readings.next(), resets::incrementAndGet,
            Signal.SHORT_ENTRY::equals);

        assertSame(tracking, source.calculate(List.of()));
        assertEquals(0, resets.get());
        assertSame(Signal.SHORT_ENTRY, source.calculate(List.of()));
        assertEquals(1, resets.get());
        assertSame(Signal.NEUTRAL, source.calculate(List.of()));
        assertEquals(1, resets.get());
    }
}
