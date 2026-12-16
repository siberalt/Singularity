package com.siberalt.singularity.strategy.signal;

import com.siberalt.singularity.broker.contract.service.market.request.CandleInterval;
import com.siberalt.singularity.broker.contract.value.quotation.Quotation;
import com.siberalt.singularity.entity.candle.Candle;
import com.siberalt.singularity.entity.candle.TimePoint;
import com.siberalt.singularity.strategy.market.ClosedBars;
import com.siberalt.singularity.strategy.market.LegSlope;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnchoredLegSlopeSignalSourceTest {
    @Test
    void emitsShortSignalsOnTheTransitionsOnly() {
        var source = source(2, 4, 4).setShortMode(true);

        assertEquals(Signal.NEUTRAL, source.calculate(bar(0, 100)));
        assertEquals(Signal.NEUTRAL, source.calculate(bar(1, 97)));
        assertEquals(Signal.SHORT_ENTRY, source.calculate(bar(2, 94)));
        assertEquals(SignalType.UPSIDE, source.calculate(bar(3, 94)).type());
        assertEquals(SignalType.UPSIDE, source.calculate(bar(4, 94)).type());
        assertEquals(Signal.SHORT_EXIT, source.calculate(bar(5, 96)));
        assertEquals(Signal.NEUTRAL, source.calculate(bar(6, 96)));
    }

    @Test
    void tracksFromTheEntryExtremumUntilRecovery() {
        var source = source(4, 100, 4);

        assertEquals(Signal.NEUTRAL, source.calculate(bar(0, 100)));
        assertEquals(Signal.NEUTRAL, source.calculate(bar(1, 97)));
        Signal activation = source.calculate(bar(2, 94));
        assertEquals(SignalType.POSITION_EXIT, activation.type());
        assertEquals(-1, activation.confidence());
        assertEquals(activation, source.calculate(bar(2, 94)));
        assertTrue(Double.isNaN(source.trackingSlope()));

        source.calculate(bar(3, 91));
        assertEquals(SignalType.UPSIDE, source.calculate(bar(4, 90)).type());
        assertEquals(-3, source.trackingSlope(), 1e-12);
        assertEquals(Math.tanh(-3 / 0.5), source.calculate(bar(4, 90)).confidence(), 1e-12);
        assertEquals(SignalType.UPSIDE, source.calculate(bar(5, 92)).type());
        assertEquals(-2.6, source.trackingSlope(), 1e-12);

        assertEquals(Signal.NEUTRAL, source.calculate(bar(6, 95)));
        assertTrue(Double.isNaN(source.trackingSlope()));
    }

    @Test
    void combinesElapsedBarsAndBounceAtTheTriangleBoundary() {
        var source = source(2, 4, 4);

        source.calculate(bar(0, 100));
        source.calculate(bar(1, 97));
        Signal activation = source.calculate(bar(2, 94));
        assertEquals(SignalType.POSITION_EXIT, activation.type());
        assertEquals(-1, activation.confidence());
        assertEquals(activation, source.calculate(bar(2, 94)));
        assertEquals(SignalType.UPSIDE, source.calculate(bar(3, 94)).type());
        assertEquals(SignalType.UPSIDE, source.calculate(bar(4, 94)).type());
        assertEquals(Signal.NEUTRAL, source.calculate(bar(5, 96)));
        assertTrue(source.quiet(bar(5, 96)));
    }

    private static AnchoredLegSlopeSignalSource source(int trackingMinBars, int recoveryDays, double bounce) {
        return new AnchoredLegSlopeSignalSource(new ClosedBars(CandleInterval.HOUR, 100), candles -> 1,
            new LegSlope(2).setVolatilityCalculator(candles -> 1), trackingMinBars,
            bars -> LegSlope.slopeOf(bars, 0), 0.5, new Recovery(recoveryDays, bounce, 0, 1));
    }

    @Test
    void releasesOnAFlatEvenWhenLocalVolatilityIsZero() {
        var source = new AnchoredLegSlopeSignalSource(new ClosedBars(CandleInterval.HOUR, 100),
            bars -> bars.size() >= 2
                && bars.get(bars.size() - 2).getCloseAsDouble() != bars.getLast().getCloseAsDouble() ? 1 : 0,
            new LegSlope(2).setVolatilityCalculator(candles -> 1), 2,
            bars -> 7, 0.5, new Recovery(2, 4, 0, 2));

        source.calculate(bar(0, 100));
        source.calculate(bar(1, 97));
        assertEquals(-1, source.calculate(bar(2, 97)).confidence());
        assertEquals(7, source.trackingSlope());
        assertEquals(SignalType.UPSIDE, source.calculate(bar(3, 97)).type());
        assertTrue(Double.isNaN(source.trackingSlope()));
        assertEquals(Signal.NEUTRAL, source.calculate(bar(4, 97)));
    }

    @Test
    void releasesAtTheActivationCeilingUsingCurrentAtr() {
        var source = new AnchoredLegSlopeSignalSource(new ClosedBars(CandleInterval.HOUR, 100),
            bars -> bars.size() == 2 ? 2 : 4,
            new LegSlope(2).setVolatilityCalculator(candles -> 1), 2,
            bars -> LegSlope.slopeOf(bars, 0), 0.5, new Recovery(100, 100, 0, 1))
            .setCeiling(0.5);

        source.calculate(bar(0, 100));
        source.calculate(bar(1, 97));
        Signal activation = source.calculate(bar(2, 94));
        assertEquals(SignalType.POSITION_EXIT, activation.type());
        assertEquals(-1, activation.confidence());
        assertEquals(activation, source.calculate(bar(2, 94)));
        assertEquals(SignalType.UPSIDE, source.calculate(bar(3, 95.5)).type());
        assertEquals(Signal.NEUTRAL, source.calculate(bar(4, 96)));
    }

    @Test
    void waitsForPriceToReturnNearTheLowDespiteASteepEntrySlope() {
        var source = new AnchoredLegSlopeSignalSource(new ClosedBars(CandleInterval.HOUR, 100), candles -> 1,
            new LegSlope(3).setVolatilityCalculator(candles -> 1), 2,
            bars -> LegSlope.slopeOf(bars, 0), 0.5, new Recovery(100, 100, 0, 1))
            .setMaxEntryBounce(0.5);

        source.calculate(bar(0, 103));
        source.calculate(bar(1, 100));
        source.calculate(bar(2, 97));
        assertEquals(Signal.NEUTRAL, source.calculate(bar(3, 98)));
        assertEquals(-1, source.calculate(bar(4, 97.5)).confidence());
    }

    private static List<Candle> bar(int index, double close) {
        Instant time = Instant.parse("2024-01-01T00:00:00Z").plusSeconds(3600L * index);
        Quotation price = Quotation.of(close);
        return List.of(new Candle(1L, new TimePoint(index, time), price, price, price, price, 100));
    }

    @Test
    void zeroConfidenceUpsideKeepsPriority() {
        Signal upside = new Signal(0, 1).withType(SignalType.UPSIDE);
        SignalSource any = new AnyOfSignalSource(candles -> upside, candles -> {
            throw new AssertionError("UPSIDE should consume the bar");
        });

        assertEquals(upside, any.calculate(List.of()));
    }
}
