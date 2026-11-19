package com.siberalt.singularity.strategy.market;

import com.siberalt.singularity.broker.contract.value.quotation.Quotation;
import com.siberalt.singularity.entity.candle.Candle;
import com.siberalt.singularity.entity.candle.TimePoint;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Тренд по полосе: сначала на заглушках стороны и расстояния, потом - на дневных барах из часовых, где кривая -
 * прямая на 100, а волатильность - единица, так что расстояние равно разности закрытия дня с сотней.
 */
class BandTrendTest {
    private static final Instant DAY_START = Instant.parse("2024-03-04T00:00:00Z");

    private static final List<Candle> ANY = List.of(hour(0, 10, 100));

    private static BandTrend rising(double side, double distance) {
        return new BandTrend(candles -> side, candles -> distance, 1, 1);
    }

    @Test
    void holdsOnTheRightSideFarFromTheCurve() {
        assertTrue(rising(1, 1.5).holds(ANY));
        assertTrue(rising(1, 1).holds(ANY), "ровно на границе - уже тренд");
    }

    /** Сторона ещё вверх, но цена вернулась к кривой - это боковик. */
    @Test
    void refusesNearTheCurveWhateverTheSide() {
        assertFalse(rising(1, 0.5).holds(ANY));
        assertFalse(rising(1, -0.9).holds(ANY));
    }

    @Test
    void refusesTheOtherSide() {
        assertFalse(rising(-1, -3).holds(ANY));
        assertTrue(new BandTrend(candles -> -1, candles -> -3, -1, 1).holds(ANY));
        assertFalse(new BandTrend(candles -> 1, candles -> 3, -1, 1).holds(ANY));
    }

    /** Полоса не прогрелась - тренда нет; не измерено расстояние - решает сторона, как на стенде. */
    @Test
    void readsWhatCannotBeMeasured() {
        assertFalse(rising(Double.NaN, 3).holds(ANY));
        assertTrue(rising(1, Double.NaN).holds(ANY));
    }

    /** Оба чтения - на каждом вызове, даже когда сторона уже решила: иначе дневные бары соберутся с дырами. */
    @Test
    void asksBothReadingsEveryTime() {
        int[] asked = {0, 0};
        BandTrend trend = new BandTrend(candles -> {
            asked[0]++;

            return -1;
        }, candles -> {
            asked[1]++;

            return 0;
        }, 1, 1);

        trend.holds(ANY);
        trend.holds(ANY);

        assertEquals(2, asked[0]);
        assertEquals(2, asked[1]);
    }

    /**
     * На дневных барах: день D известен с первой свечи D + 1. Цена ушла на 103 - вверх и далеко; вернулась к
     * 100.5 - сторона прежняя, но это уже боковик.
     */
    @Test
    void readsClosedDaysOfAnHourlyFeed() {
        BandTrend trend = BandTrend.risingDaily(band(), 10, 1);

        assertFalse(trend.holds(List.of(hour(0, 10, 103), hour(0, 15, 103))), "день ещё не закрыт");
        assertTrue(trend.holds(List.of(hour(1, 10, 100.5))), "закрыт день на 103");
        assertTrue(trend.holds(List.of(hour(1, 15, 100.5))), "день на 100.5 ещё идёт");
        assertFalse(trend.holds(List.of(hour(2, 10, 100.5))), "закрыт день на 100.5: сторона вверх, но у кривой");
    }

    @Test
    void readsAFallingTrendTheSameWay() {
        BandTrend trend = BandTrend.fallingDaily(band(), 10, 1);

        trend.holds(List.of(hour(0, 10, 96)));

        assertTrue(trend.holds(List.of(hour(1, 10, 96))));
    }

    /** Окно стратегии повторяет уже показанные часы - их не считают второй раз. */
    @Test
    void skipsHoursAlreadySeen() {
        BandTrend trend = BandTrend.risingDaily(band(), 10, 1);

        trend.holds(List.of(hour(0, 10, 103)));
        trend.holds(List.of(hour(0, 10, 103), hour(1, 10, 100.5)));

        assertTrue(trend.holds(List.of(hour(0, 10, 103), hour(1, 10, 100.5), hour(1, 15, 100.5))));
    }

    @Test
    void refusesWhatCannotWork() {
        MarketCoefficient any = candles -> 1;

        assertThrows(IllegalArgumentException.class, () -> new BandTrend(null, any, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new BandTrend(any, null, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new BandTrend(any, any, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new BandTrend(any, any, 2, 1));
        assertThrows(IllegalArgumentException.class, () -> new BandTrend(any, any, 1, -1));
        assertThrows(IllegalArgumentException.class, () -> new BandTrend(any, any, 1, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> BandTrend.risingDaily(null, 10, 1));
    }

    private static DistanceBand band() {
        return new DistanceBand(candles -> {
            double[] curve = new double[candles.size()];

            Arrays.fill(curve, 100);

            return curve;
        }, 2).setVolatilityCalculator(candles -> 1);
    }

    private static Candle hour(int day, int hour, double close) {
        return new Candle(
            1L,
            new TimePoint(DAY_START.plusSeconds(86400L * day + 3600L * hour)),
            Quotation.of(close),
            Quotation.of(close),
            Quotation.of(close),
            Quotation.of(close),
            100
        );
    }
}
