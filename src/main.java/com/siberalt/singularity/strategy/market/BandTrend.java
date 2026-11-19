package com.siberalt.singularity.strategy.market;

import com.siberalt.singularity.broker.contract.service.market.request.CandleInterval;
import com.siberalt.singularity.entity.candle.Candle;

import java.util.List;

/**
 * Тренд, а не боковик: сторона полосы {@link DistanceBand} смотрит в нужную сторону, и цена не ближе
 * {@code minDistance} волатильностей к кривой.
 * <p>
 * Это режим «вверх» и «вниз» карты тренда часового стенда: боковик там - последний закрытый день ближе
 * 1 ATR(14) к SMA(80), остальное - сторона полосы. Одной стороны полосы для этого мало: она держится, пока
 * цена не пересекла полосу обратно, то есть и тогда, когда цена давно вернулась к средней и ходит около неё.
 * Расстояние отделяет от тренда именно это.
 *
 * <h2>Оба чтения - на каждом вызове</h2>
 * Сторона и расстояние спрашиваются всегда, и до того, как решено, держится ли условие. Обычно они идут
 * через {@link ClosedBarsCoefficient}, а тот собирает широкие бары из того, что ему показали, и пропуск
 * часа исказил бы день. Поэтому не «если сторона не та - расстояние не спрашивать», а наоборот, и поэтому
 * же условие стоит ставить первым в {@code ||}: второе слагаемое Java может и не вычислить, первое - всегда.
 *
 * <h2>Где мерить нечем</h2>
 * Нет стороны ({@link Double#NaN}: полоса не прогрелась) - тренда нет. Нет расстояния - решает одна сторона:
 * так на стенде, где боковиком считается только измеренная близость к кривой.
 *
 * <h2>Состояние</h2>
 * {@link ClosedBarsCoefficient} помнит, что видел, поэтому один экземпляр - одна бумага и один прогон.
 */
public class BandTrend implements MarketCondition {
    private final MarketCoefficient side;

    private final MarketCoefficient distance;

    private final double direction;

    private final double minDistance;

    /**
     * @param side        сторона полосы: больше нуля - вверх, меньше - вниз
     * @param distance    расстояние цены от кривой в волатильностях, со знаком
     * @param direction   какой тренд: {@code 1} - вверх, {@code -1} - вниз
     * @param minDistance ближе этого к кривой - боковик; ноль - только сторона
     */
    public BandTrend(MarketCoefficient side, MarketCoefficient distance, double direction, double minDistance) {
        if (side == null || distance == null) {
            throw new IllegalArgumentException("Нужны сторона полосы и расстояние до кривой");
        }

        if (direction != 1 && direction != -1) {
            throw new IllegalArgumentException("Тренд вверх (1) или вниз (-1), получено " + direction);
        }

        if (!(minDistance >= 0) || Double.isInfinite(minDistance)) {
            throw new IllegalArgumentException("Расстояние боковика конечно и неотрицательно, получено " + minDistance);
        }

        this.side = side;
        this.distance = distance;
        this.direction = direction;
        this.minDistance = minDistance;
    }

    /**
     * Полоса на закрытых барах {@code interval}, по последним {@code window} из них: сторона и расстояние
     * последнего закрытого бара. Бар D известен с первой свечи D + 1.
     */
    public static BandTrend onClosedBars(DistanceBand band, CandleInterval interval, int window, double direction,
                                         double minDistance) {
        if (band == null) {
            throw new IllegalArgumentException("Нужна полоса");
        }

        return new BandTrend(new ClosedBarsCoefficient(interval, window, band),
            new ClosedBarsCoefficient(interval, window, band::lastDistanceOf), direction, minDistance);
    }

    /** Восходящий режим на дневных барах. */
    public static BandTrend risingDaily(DistanceBand band, int window, double minDistance) {
        return onClosedBars(band, CandleInterval.DAY, window, 1, minDistance);
    }

    /** Нисходящий режим на дневных барах. */
    public static BandTrend fallingDaily(DistanceBand band, int window, double minDistance) {
        return onClosedBars(band, CandleInterval.DAY, window, -1, minDistance);
    }

    @Override
    public boolean holds(List<Candle> lastCandles) {
        double s = side.of(lastCandles);
        double d = distance.of(lastCandles);

        return s * direction > 0 && !(Math.abs(d) < minDistance);
    }
}
