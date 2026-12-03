package com.siberalt.singularity.strategy.market;

import com.siberalt.singularity.broker.contract.value.quotation.Quotation;
import com.siberalt.singularity.entity.candle.Candle;
import com.siberalt.singularity.entity.candle.TimePoint;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Дневные бары; день последней покупки - день 2, наутро гэп со 100 до 94. */
class ExDateGapFreeTest {
    private static final Instant START = Instant.parse("2024-03-04T07:00:00Z");

    /** Календарь, в котором отсечка с днём покупки {@code lastBuyDay} известна с дня {@code declaredDay}. */
    private static DividendCalendar exDate(int lastBuyDay, int declaredDay) {
        Instant lastBuy = START.plusSeconds(86400L * lastBuyDay);
        Instant declared = START.plusSeconds(86400L * declaredDay);

        return (instrumentId, asOf) -> !asOf.isBefore(declared)
            && DividendCalendar.dayOf(lastBuy) >= DividendCalendar.dayOf(asOf) ? lastBuy : null;
    }

    @Test
    void shiftsTheBarsBeforeTheGapToTheOpenAfterIt() {
        List<Candle> bars = days(new double[][]{{100, 100}, {100, 101}, {101, 100}, {94, 94}, {94, 95}});
        List<Candle> free = new ExDateGapFilter(exDate(2, 0)).apply(bars);

        assertEquals(94, free.get(2).getCloseAsDouble(), 1e-6, "закрытие дня покупки - на открытии после гэпа");
        assertEquals(94.94, free.get(1).getCloseAsDouble(), 1e-6);
        assertEquals(94.94, free.get(1).getHighAsDouble(), 1e-6);
        assertSame(bars.get(3), free.get(3), "после гэпа свечи прежние");
        assertSame(bars.get(4), free.get(4));
        assertEquals(bars.get(1).timePoint(), free.get(1).timePoint());
    }

    /** На ровном рынке с отсечкой нога без поправки - спуск, с поправкой - ровно. */
    @Test
    void takesTheFallOutOfTheLeg() {
        List<Candle> bars = days(new double[][]{{100, 100}, {100, 100}, {100, 100}, {94, 94}, {94, 94}, {94, 94}});
        LegSlope leg = new LegSlope(5).setVolatilityCalculator(candles -> 1);

        assertTrue(leg.of(bars) < -1);
        assertEquals(0, new ExDateGapFree(exDate(2, 0), leg).of(bars), 1e-9);
    }

    /**
     * Гэп раньше дня покупки - так в данных Тинькофф до T+1. Из ночей рядом с днём покупки берётся самое сильное
     * падение, а не первое попавшееся.
     */
    @Test
    void findsTheGapNightBeforeTheLastBuyDay() {
        List<Candle> bars = days(new double[][]{{100, 100}, {99.5, 100}, {94, 94}, {94, 94}});
        List<Candle> free = new ExDateGapFilter(exDate(3, 0)).apply(bars);

        assertEquals(94, free.get(1).getCloseAsDouble(), 1e-6);
        assertEquals(94, free.get(0).getCloseAsDouble(), 1e-6, "ночь с падением на полпроцента - не гэп отсечки");
        assertSame(bars.get(2), free.get(2));
    }

    /** Рядом с днём покупки цена ночами не падала - сдвигать нечего. */
    @Test
    void leavesTheBarsAloneWithoutAFallNearTheExDate() {
        List<Candle> bars = days(new double[][]{{100, 100}, {101, 101}, {102, 102}});

        assertEquals(bars, new ExDateGapFilter(exDate(1, 0)).apply(bars));
    }

    /** Две отсечки в окне - множители копятся от конца. */
    @Test
    void compoundsSeveralExDates() {
        List<Candle> bars = days(new double[][]{{100, 100}, {90, 90}, {81, 81}});
        DividendCalendar both = (instrumentId, asOf) -> {
            long day = DividendCalendar.dayOf(asOf) - DividendCalendar.dayOf(START);

            return day <= 1 ? START.plusSeconds(86400L * day) : null;
        };
        List<Candle> free = new ExDateGapFilter(both).apply(bars);

        assertEquals(81, free.get(0).getCloseAsDouble(), 1e-6);
        assertEquals(81, free.get(1).getCloseAsDouble(), 1e-6);
    }

    /** Отсечка, объявленная после своего дня покупки, на момент того бара не известна - гэп остаётся. */
    @Test
    void cannotRemoveAGapAnnouncedTooLate() {
        List<Candle> bars = days(new double[][]{{100, 100}, {100, 100}, {100, 100}, {94, 94}});

        assertEquals(bars, new ExDateGapFilter(exDate(2, 3)).apply(bars));
    }

    @Test
    void leavesAWindowWithoutExDatesAlone() {
        List<Candle> bars = days(new double[][]{{100, 100}, {94, 94}});

        assertEquals(bars, new ExDateGapFilter(DividendCalendar.EMPTY).apply(bars));
        assertEquals(List.of(), new ExDateGapFilter(exDate(0, 0)).apply(List.of()));
    }

    @Test
    void refusesWhatCannotWork() {
        assertThrows(IllegalArgumentException.class, () -> new ExDateGapFilter(null));
        assertThrows(IllegalArgumentException.class, () -> new ExDateGapFree(DividendCalendar.EMPTY, null));
    }

    /** Бары по дням: {открытие, закрытие}, максимум и минимум - по ним же. */
    private static List<Candle> days(double[][] openClose) {
        List<Candle> bars = new ArrayList<>();

        for (int day = 0; day < openClose.length; day++) {
            double open = openClose[day][0];
            double close = openClose[day][1];

            bars.add(new Candle(1L, new TimePoint(day, START.plusSeconds(86400L * day)), Quotation.of(open),
                Quotation.of(close), Quotation.of(Math.max(open, close)), Quotation.of(Math.min(open, close)), 100));
        }

        return bars;
    }
}
