package com.siberalt.singularity.entity.candle;

import com.siberalt.singularity.broker.contract.service.market.request.CandleInterval;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Собирает закрытые бары из входной ленты по времени. Бар становится закрытым
 * при поступлении свечи следующего интервала. Один экземпляр обслуживает одну ленту.
 */
public final class ClosedCandleAggregator {
    private final CandleInterval interval;

    private final int window;

    private final CandleAggregator aggregator = new CandleAggregator();

    private final ArrayDeque<Candle> closed = new ArrayDeque<>();

    private final List<Candle> openBar = new ArrayList<>();

    private long openBucket = Long.MIN_VALUE;

    private Instant lastSeen;

    private List<Candle> snapshot = List.of();

    public ClosedCandleAggregator(CandleInterval interval, int window) {
        if (interval == null || interval == CandleInterval.UNSPECIFIED || interval == CandleInterval.MONTH) {
            throw new IllegalArgumentException("Сворачивать можно только в интервал постоянной длины, получено "
                + interval);
        }

        if (window < 1) {
            throw new IllegalArgumentException("Окно хотя бы в один бар, получено " + window);
        }

        this.interval = interval;
        this.window = window;
    }

    /**
     * Возвращает неизменяемый снимок последних закрытых баров, старые первыми.
     * Пока новые бары не закрылись, возвращает тот же снимок.
     */
    public List<Candle> update(List<Candle> candles) {
        boolean closedAny = false;

        for (Candle candle : candles) {
            if (lastSeen != null && !candle.getTime().isAfter(lastSeen)) {
                continue;
            }

            lastSeen = candle.getTime();
            long bucket = aggregator.bucketOf(candle, interval);

            if (bucket != openBucket) {
                if (!openBar.isEmpty()) {
                    closed.addLast(aggregator.merge(openBar, interval));
                    closedAny = true;

                    if (closed.size() > window) {
                        closed.removeFirst();
                    }
                }

                openBar.clear();
                openBucket = bucket;
            }

            openBar.add(candle);
        }

        if (closedAny) {
            snapshot = List.copyOf(closed);
        }

        return snapshot;
    }
}
