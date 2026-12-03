package com.siberalt.singularity.strategy.market;

import com.siberalt.singularity.entity.candle.Candle;

import java.util.List;

/** Применяет меру к свечам, скорректированным фильтром дивидендных гэпов. */
public class ExDateGapFree implements MarketCoefficient {
    private final ExDateGapFilter filter;
    private final MarketCoefficient delegate;

    public ExDateGapFree(DividendCalendar calendar, MarketCoefficient delegate) {
        if (delegate == null) {
            throw new IllegalArgumentException("Нужна мера, которой отдавать свечи");
        }
        this.filter = new ExDateGapFilter(calendar);
        this.delegate = delegate;
    }

    @Override
    public double of(List<Candle> candles) {
        return delegate.of(filter.apply(candles));
    }
}
