package com.siberalt.singularity.strategy.market;

import com.siberalt.singularity.entity.candle.Candle;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * Сдвигает бары до отсечки так, чтобы ночь дивидендного гэпа прошла без разрыва.
 * <p>
 * Свечи в базе не скорректированы на дивиденды, и гэп отсечки выглядит для меры как обвал: у {@link LegSlope}
 * это крутая правая нога на ровном рынке, а у ATR - день с огромным истинным диапазоном. Размера дивиденда
 * {@link DividendCalendar} не знает, поэтому убирается сам гэп: бары до ночи гэпа включительно умножаются на
 * {@code открытие после неё / закрытие перед ней}. Вместе с дивидендом уходит и обычное ночное движение той
 * ночи - одна ночь в год, и это дешевле, чем обвал из ничего. Несколько отсечек в окне - множители копятся от
 * конца к началу. Последний бар окна не трогается никогда: мера читается в ценах «сейчас».
 *
 * <h2>Ночь гэпа ищется, а не вычисляется из даты</h2>
 * По дню последней покупки ночь гэпа не вычислить: у Сбербанка в данных Тинькофф до перехода на T+1 гэп
 * приходится на открытие самого этого дня (2020-10-02, 2021-05-11, 2023-05-10) или дня раньше (2019-06-12), а
 * с 2024 года - на открытие следующего (2024-07-10, 2025-07-17). Поэтому ночь гэпа - самое сильное ночное
 * падение среди ночей, у которых бар перед ночью не раньше {@value #NIGHTS_BEFORE} календарных дней до дня
 * покупки и не позже него самого. Падения нет вовсе - и сдвигать нечего.
 *
 * <h2>Что известно и когда</h2>
 * Про ночь после бара {@code k} календарь спрашивается на момент самого бара: какая ближайшая отсечка была к
 * нему объявлена. Знания из будущего бара так не получают. Отсечку, объявленную позже своего дня покупки (у
 * брокера такие бывают, см. {@link AnnouncedDividendCalendar#tooLate()}), так не увидеть - её гэп останется.
 */
public final class ExDateGapFilter implements UnaryOperator<List<Candle>> {
    /** Насколько раньше дня покупки может стоять бар перед ночью гэпа: T+2 и выходные. */
    public static final int NIGHTS_BEFORE = 4;

    private final DividendCalendar calendar;

    public ExDateGapFilter(DividendCalendar calendar) {
        if (calendar == null) {
            throw new IllegalArgumentException("Нужен календарь отсечек");
        }
        this.calendar = calendar;
    }
    /** Те же свечи, у которых бары до ночи гэпа умножены так, что гэпа нет. */
    @Override
    public List<Candle> apply(List<Candle> candles) {
        if (candles == null || candles.size() < 2) {
            return candles;
        }

        int count = candles.size();
        // День покупки -> бар перед ночью с самым сильным падением рядом с ним.
        Map<Long, Integer> gapNights = new HashMap<>();
        double[] drop = new double[count];

        for (int at = 0; at < count - 1; at++) {
            Candle bar = candles.get(at);
            Candle next = candles.get(at + 1);

            drop[at] = bar.getCloseAsDouble() > 0 && next.getOpenAsDouble() > 0
                ? next.getOpenAsDouble() / bar.getCloseAsDouble() : 1;

            Instant lastBuyDate = calendar.nextLastBuyDate(bar.instrumentId(), bar.getTime());

            if (lastBuyDate == null || !(drop[at] < 1)) {
                continue;
            }

            long lastBuyDay = DividendCalendar.dayOf(lastBuyDate);
            long barDay = DividendCalendar.dayOf(bar.getTime());

            if (barDay < lastBuyDay - NIGHTS_BEFORE || barDay > lastBuyDay) {
                continue;
            }

            gapNights.merge(lastBuyDay, at, (one, other) -> drop[other] < drop[one] ? other : one);
        }

        if (gapNights.isEmpty()) {
            return candles;
        }

        boolean[] gapAfter = new boolean[count];

        for (int night : gapNights.values()) {
            gapAfter[night] = true;
        }

        Candle[] adjusted = new Candle[count];
        double factor = 1;

        adjusted[count - 1] = candles.get(count - 1);

        for (int at = count - 2; at >= 0; at--) {
            if (gapAfter[at]) {
                factor *= drop[at];
            }

            adjusted[at] = factor == 1 ? candles.get(at) : scaled(candles.get(at), factor);
        }

        return new ArrayList<>(List.of(adjusted));
    }

    private static Candle scaled(Candle bar, double factor) {
        return new Candle(
            bar.instrumentId(),
            bar.timePoint(),
            bar.open().multiply(factor),
            bar.close().multiply(factor),
            bar.high().multiply(factor),
            bar.low().multiply(factor),
            bar.volume(),
            bar.volumeBuy(),
            bar.volumeSell()
        );
    }
}
