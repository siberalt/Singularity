package com.siberalt.singularity.strategy.market;

import com.siberalt.singularity.broker.contract.service.market.request.CandleInterval;
import com.siberalt.singularity.broker.contract.value.quotation.Quotation;
import com.siberalt.singularity.entity.candle.Candle;
import com.siberalt.singularity.entity.candle.TimePoint;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Дневные бары из часовых: день закрыт, когда пришла свеча следующего. */
class ClosedBarsTest {
    private static final Instant START = Instant.parse("2024-03-04T07:00:00Z");

    @Test
    void givesOnlyTheClosedBarsWithinTheWindow() {
        ClosedBars days = new ClosedBars(CandleInterval.DAY, 2);

        assertEquals(List.of(), days.of(List.of(hour(0, 0, 100), hour(1, 0, 101))), "первый день ещё открыт");

        List<Candle> closed = days.of(List.of(hour(2, 1, 102)));

        assertEquals(1, closed.size());
        assertEquals(101, closed.getFirst().getCloseAsDouble(), 1e-9);

        days.of(List.of(hour(3, 2, 103)));

        List<Candle> window = days.of(List.of(hour(4, 3, 104)));

        assertEquals(List.of(102.0, 103.0), window.stream().map(Candle::getCloseAsDouble).toList());
    }

    /** Свечи, уже виденные, второй раз не считаются; что сделать с барами - делается перед выдачей. */
    @Test
    void appliesTheViewAndSkipsWhatItHasSeen() {
        ClosedBars days = new ClosedBars(CandleInterval.DAY, 5, bars -> bars.subList(bars.size() - 1, bars.size()));
        List<Candle> feed = List.of(hour(0, 0, 100), hour(1, 1, 101), hour(2, 2, 102));

        List<Candle> snapshot = days.of(feed);
        assertEquals(List.of(101.0), snapshot.stream().map(Candle::getCloseAsDouble).toList());
        assertSame(snapshot, days.of(feed));
        assertSame(snapshot, days.of(List.of(hour(3, 2, 103))));
    }

    @Test
    void refusesWhatCannotWork() {
        assertThrows(IllegalArgumentException.class, () -> new ClosedBars(CandleInterval.DAY, 2, null));
        assertThrows(IllegalArgumentException.class, () -> new ClosedBars(CandleInterval.DAY, 0));
    }

    /** Свеча {@code index} в день {@code day}, через час после предыдущей свечи того же дня. */
    private static Candle hour(long index, int day, double close) {
        Quotation price = Quotation.of(close);
        Instant time = START.plusSeconds(86400L * day + 3600L * index);

        return new Candle(1L, new TimePoint(index, time), price, price, price, price, 100);
    }
}
