package com.siberalt.singularity.strategy.market;

import com.siberalt.singularity.broker.contract.service.market.request.CandleInterval;
import com.siberalt.singularity.entity.candle.Candle;
import com.siberalt.singularity.entity.candle.ClosedCandleAggregator;

import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Сами закрытые широкие бары узкой ленты - то, что {@link ClosedBarsCoefficient} отдаёт мере, для того, кому
 * нужна не одна мера, а бары целиком. Правила те же: бар закрыт, когда пришла свеча следующего, отдаются не
 * больше {@code window} последних, спрашивать надо на каждом баре ленты. До первого закрытого бара - пустой
 * список.
 */
public class ClosedBars {
    private final ClosedCandleAggregator aggregator;

    private final UnaryOperator<List<Candle>> view;

    private List<Candle> bars = List.of();

    private List<Candle> lastRead;

    /**
     * @param view что сделать с закрытыми барами, прежде чем отдать, например {@link ExDateGapFilter};
     *             делается раз на новый снимок закрытых баров
     */
    public ClosedBars(CandleInterval interval, int window, UnaryOperator<List<Candle>> view) {
        if (view == null) {
            throw new IllegalArgumentException("Нужно, что делать с барами; без изменений - UnaryOperator.identity()");
        }

        this.view = view;
        this.aggregator = new ClosedCandleAggregator(interval, window);
    }

    public ClosedBars(CandleInterval interval, int window) {
        this(interval, window, UnaryOperator.identity());
    }

    /** Закрытые бары, старые первыми, с учётом свечей {@code lastCandles}. */
    public List<Candle> of(List<Candle> lastCandles) {
        List<Candle> closed = aggregator.update(lastCandles);
        if (!closed.isEmpty() && closed != lastRead) {
            bars = List.copyOf(view.apply(closed));
            lastRead = closed;
        }

        return bars;
    }
}
