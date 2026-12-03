package com.siberalt.singularity.strategy.market;

import com.siberalt.singularity.entity.candle.Candle;
import com.siberalt.singularity.strategy.extreme.BaseExtremeLocator;
import com.siberalt.singularity.strategy.extreme.ExtremeLocator;
import com.siberalt.singularity.strategy.extreme.ExtremePositions;
import com.siberalt.singularity.strategy.extreme.MergingExtremeLocator;
import com.siberalt.singularity.strategy.volatility.ATRVolatilityCalculator;
import com.siberalt.singularity.strategy.volatility.VolatilityCalculator;

import java.util.Arrays;
import java.util.List;

/**
 * Наклон правой ноги: регрессия закрытий от последнего экстремума окна до конца окна, в волатильностях за бар.
 * <pre>
 *     наклон = регрессия(закрытия[якорь .. конец]) / волатильность окна
 * </pre>
 * Информация до разворота в наклон не входит: спуск, который уже сменился отскоком, не тянет вниз наклон
 * отскока. Экстремумы ищет любой {@link ExtremeLocator}; по умолчанию - наибольшее и наименьшее закрытие
 * окна, без окрестности ({@link BaseExtremeLocator}).
 *
 * <h2>Нога не короче {@code minLegBars}</h2>
 * Ближайший экстремум бывает самим последним баром: на ровном спуске минимум окна - сегодняшнее закрытие, и
 * ноги у него нет. Поэтому якорь - ближайший экстремум, от которого до конца окна не меньше
 * {@code minLegBars} баров, включая оба конца; такого нет - начало окна, то есть склон или подъём от начала.
 * Окно короче {@code minLegBars} - {@link Double#NaN}.
 *
 * <h2>Где мерить нечем</h2>
 * {@link Double#NaN}: окно короче ноги или волатильность не положительна. Свечи нужны с растущим индексом
 * ({@link ExtremePositions#requireIndexed}), как у всех читателей позиций экстремумов.
 * <p>
 * На дневных барах - через {@link ClosedBarsCoefficient}: {@code new ClosedBarsCoefficient(DAY, 30, new
 * LegSlope(5))} - окно 30 закрытых дней, нога не короче пяти.
 */
public class LegSlope implements MarketCoefficient {
    private final ExtremeLocator locator;

    private final int minLegBars;

    private VolatilityCalculator volatility = new ATRVolatilityCalculator();

    /**
     * @param locator    где искать экстремумы, от которых идёт нога
     * @param minLegBars сколько баров нужно ноге, включая экстремум и последний бар; не меньше двух
     */
    public LegSlope(ExtremeLocator locator, int minLegBars) {
        if (locator == null) {
            throw new IllegalArgumentException("Нужен локатор экстремумов");
        }

        if (minLegBars < 2) {
            throw new IllegalArgumentException("Наклон меряется хотя бы по двум барам, получено " + minLegBars);
        }

        this.locator = locator;
        this.minLegBars = minLegBars;
    }

    /** Экстремумы - наибольшее и наименьшее закрытие окна, без окрестности. */
    public LegSlope(int minLegBars) {
        this(new MergingExtremeLocator(
            BaseExtremeLocator.createMinLocator(Candle::getCloseAsDouble),
            BaseExtremeLocator.createMaxLocator(Candle::getCloseAsDouble)
        ), minLegBars);
    }

    /** В чём мерить наклон; по умолчанию ATR(14) по тем же свечам, в цене за бар. */
    public LegSlope setVolatilityCalculator(VolatilityCalculator volatility) {
        if (volatility == null) {
            throw new IllegalArgumentException("Нужна мера волатильности");
        }

        this.volatility = volatility;

        return this;
    }

    @Override
    public double of(List<Candle> lastCandles) {
        return of(lastCandles, anchorOf(lastCandles));
    }

    /** Measures the slope using an anchor already selected by this leg. */
    public double of(List<Candle> lastCandles, int anchor) {
        if (anchor < 0) {
            return Double.NaN;
        }

        double scale = volatility.calculate(lastCandles);

        if (!(scale > 0)) {
            return Double.NaN;
        }

        return slopeOf(lastCandles, anchor) / scale;
    }

    /**
     * Номер бара, с которого идёт нога: ближайший экстремум с ногой не короче {@code minLegBars}, иначе
     * начало окна; {@code -1}, если окно короче ноги.
     */
    public int anchorOf(List<Candle> lastCandles) {
        if (lastCandles == null || lastCandles.size() < minLegBars) {
            return -1;
        }

        ExtremePositions.requireIndexed(lastCandles);

        int last = lastCandles.size() - 1;
        int[] positions = ExtremePositions.of(lastCandles, locator.locate(lastCandles));

        Arrays.sort(positions);

        for (int k = positions.length - 1; k >= 0; k--) {
            if (last - positions[k] + 1 >= minLegBars) {
                return positions[k];
            }
        }

        return 0;
    }

    /** Наклон регрессии закрытий от {@code anchor} до конца, в цене за бар. */
    public static double slopeOf(List<Candle> candles, int anchor) {
        if (anchor < 0 || anchor >= candles.size() - 1) {
            return Double.NaN;
        }

        int count = candles.size() - anchor;
        double meanX = (count - 1) / 2.0;
        double meanY = 0;

        for (int at = anchor; at < candles.size(); at++) {
            meanY += candles.get(at).getCloseAsDouble() / count;
        }

        double sxy = 0;
        double sxx = 0;

        for (int at = anchor; at < candles.size(); at++) {
            double x = at - anchor - meanX;

            sxy += x * (candles.get(at).getCloseAsDouble() - meanY);
            sxx += x * x;
        }

        return sxy / sxx;
    }
}
