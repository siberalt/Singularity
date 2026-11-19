package com.siberalt.singularity.presenter.google;

import com.siberalt.singularity.entity.candle.Candle;
import com.siberalt.singularity.presenter.google.series.SeriesChunk;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class VolatilityChartTest {
    /** Минуты с размахом 2 при цене 100: истинный диапазон - 2, ATR - 2% цены. */
    private List<Candle> minutes(int count) {
        List<Candle> candles = new ArrayList<>(count);
        Instant open = Instant.parse("2026-02-09T07:00:00Z");

        for (int at = 0; at < count; at++) {
            candles.add(Candle.of(open.plusSeconds(60L * at), 100, 100, 101, 99, 100));
        }

        return candles;
    }

    @Test
    void laysOutTheVolatilityOnARowPerBar() {
        SeriesChunk chunk = new VolatilityChart(1).setPeriod(3).chunkOf(minutes(10));

        assertEquals(2, chunk.columns().size());
        assertEquals(10, chunk.data().length);
        assertEquals(2, chunk.options().size());
    }

    @Test
    void readsTheRangeAsAShareOfThePrice() {
        Object[][] data = new VolatilityChart(1).setPeriod(3).chunkOf(minutes(10)).data();

        assertEquals(2.0, (Double) data[9][1], 1e-9);
    }

    @Test
    void leavesAGapWhereThereIsNoReadingYet() {
        Object[][] data = new VolatilityChart(1).setPeriod(3).chunkOf(minutes(10)).data();

        assertNull(data[0][1]);
        assertNotNull(data[9][1]);
    }

    @Test
    void refusesWhenThereIsNothingToDraw() {
        assertThrows(IllegalArgumentException.class, () -> new VolatilityChart(1).chunkOf(List.of()));
        assertThrows(IllegalArgumentException.class, () -> new VolatilityChart(1).setPeriod(0));
    }
}
