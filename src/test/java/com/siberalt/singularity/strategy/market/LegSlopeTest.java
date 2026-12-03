package com.siberalt.singularity.strategy.market;

import com.siberalt.singularity.broker.contract.value.quotation.Quotation;
import com.siberalt.singularity.entity.candle.Candle;
import com.siberalt.singularity.entity.candle.TimePoint;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Наклон правой ноги; волатильность - единица, так что наклон - в цене за бар. */
class LegSlopeTest {
    private static final Instant START = Instant.parse("2024-03-04T00:00:00Z");

    private static LegSlope legOf(int minLegBars) {
        return new LegSlope(minLegBars).setVolatilityCalculator(candles -> 1);
    }

    /** Экстремумов внутри нет - нога от начала окна: подъём по единице за бар. */
    @Test
    void measuresARiseFromTheStartOfTheWindow() {
        assertEquals(1, legOf(5).of(bars(100, 101, 102, 103, 104, 105, 106)), 1e-9);
    }

    /** Спуск до дна и подъём от него: в наклон идёт только подъём, спуск до разворота не тянет его вниз. */
    @Test
    void readsOnlyTheLegAfterTheTurn() {
        List<Candle> bars = bars(110, 108, 106, 104, 102, 100, 101, 102, 103, 104, 105);

        assertEquals(5, legOf(5).anchorOf(bars));
        assertEquals(1, legOf(5).of(bars), 1e-9);
    }

    /**
     * На ровном спуске минимум окна - последний бар, ноги у него нет: якорь - максимум в начале, и наклон -
     * весь спуск.
     */
    @Test
    void skipsAnExtremeTooFreshToHaveALeg() {
        List<Candle> bars = bars(110, 109, 108, 107, 106, 105, 104);

        assertEquals(0, legOf(5).anchorOf(bars));
        assertEquals(-1, legOf(5).of(bars), 1e-9);
    }

    /** Отскок от дна короче ноги - дно ещё не якорь, нога идёт от вершины. */
    @Test
    void keepsTheOlderExtremeWhileTheNewLegIsShort() {
        List<Candle> bars = bars(104, 106, 110, 108, 106, 104, 100, 101);

        assertEquals(2, legOf(5).anchorOf(bars));
        assertTrue(legOf(5).of(bars) < 0);
        assertEquals(6, legOf(2).anchorOf(bars), "нога в два бара от дна уже есть");
    }

    @Test
    void takesAnyLocator() {
        List<Candle> bars = bars(100, 104, 110, 108, 106, 104, 102, 103);
        LegSlope fromThird = new LegSlope(candles -> List.of(candles.get(3)), 2).setVolatilityCalculator(candles -> 1);

        assertEquals(3, fromThird.anchorOf(bars));
    }

    @Test
    void halvesTheSlopeOverATwiceWiderVolatility() {
        LegSlope wide = new LegSlope(5).setVolatilityCalculator(candles -> 2);

        assertEquals(0.5, wide.of(bars(100, 101, 102, 103, 104, 105)), 1e-9);
    }

    @Test
    void saysNothingWithoutALegOrAScale() {
        assertTrue(Double.isNaN(legOf(5).of(bars(100, 101, 102))));
        assertTrue(Double.isNaN(new LegSlope(2).setVolatilityCalculator(candles -> 0).of(bars(100, 101, 102))));
        assertTrue(Double.isNaN(legOf(2).of(List.of())));
    }

    @Test
    void refusesWhatCannotWork() {
        assertThrows(IllegalArgumentException.class, () -> new LegSlope(null, 5));
        assertThrows(IllegalArgumentException.class, () -> new LegSlope(1));
        assertThrows(IllegalArgumentException.class, () -> new LegSlope(5).setVolatilityCalculator(null));

        List<Candle> unindexed = List.of(Candle.of(START, 100), Candle.of(START.plusSeconds(3600), 101),
            Candle.of(START.plusSeconds(7200), 102));

        assertThrows(IllegalArgumentException.class, () -> legOf(2).of(unindexed));
    }

    private static List<Candle> bars(double... closes) {
        List<Candle> bars = new ArrayList<>();

        for (int at = 0; at < closes.length; at++) {
            Quotation close = Quotation.of(closes[at]);

            bars.add(new Candle(1L, new TimePoint(at, START.plusSeconds(86400L * at)), close, close, close, close, 100));
        }

        return bars;
    }
}
