package com.siberalt.singularity.strategy.signal;

import com.siberalt.singularity.entity.candle.Candle;
import com.siberalt.singularity.strategy.market.MarketCondition;

import java.util.List;

/**
 * Продажа исполняется не на баре сигнала, а через {@code bars} баров после него - если за это время делегат
 * не позвал купить снова.
 * <p>
 * Зачем: выход по развороту приходит на баре, где разворот подтвердился, то есть сразу после резкого спуска,
 * а за таким спуском цена в первые часы обычно отскакивает. Отложенный выход забирает этот отскок, а если
 * делегат за время ожидания снова покупает - продажи не было вовсе, и круг не оплачен.
 * <p>
 * Как работает:
 * <ul>
 *   <li>Делегат спрашивается на каждом баре, в том числе во время ожидания: {@link EntryExitSignalSource} и
 *   другие делегаты с состоянием должны видеть каждый бар, иначе их состояние разойдётся с рынком.</li>
 *   <li>Откладывается только продажа не слабее {@code threshold} - то есть та, которую стратегия исполнила
 *   бы. Слабый сигнал проходит как есть: стратегия его всё равно не исполнит, а придержать его - значит
 *   потом закрыть его тенью сильную продажу.</li>
 *   <li>Во время ожидания покупка не слабее порога отменяет продажу и проходит дальше; остальное молчит.
 *   Повторная продажа ожидание не продлевает: ждут от первого сигнала.</li>
 *   <li>На баре {@code bars} после сигнала выходит сам придержанный сигнал - с его типом и уверенностью.</li>
 *   <li>Пока держится условие {@link #setImmediateWhen срочного выхода} - окно перед дивидендной
 *   отсечкой, скажем, - продажа не ждёт, а придержанная выходит сразу.</li>
 * </ul>
 * Ставить - над тем, что открывает и закрывает позицию целиком, и под окном баров: бары здесь считаются
 * вызовами. Порог - тот же, что у стратегии.
 *
 * <h2>Замер</h2>
 * Стратегия симуляции (MIRROR между разворотами ZigZag(6), EntryExit, запрет покупок круче 0.133), 24 часовых
 * бара, 12.5 бп за сторону, разница с выходом сразу, пп за окно, 16 стартов. Ликвидная треть (11 бумаг):
 * +17.1 ± 6.1, по периодам +2.2 / −2.8 / +8.2 / +8.0 - правило стенда (плюс во всех периодах) не пройдено
 * из-за одного. Другие 24 бумаги: +1.9 ± 4.2. Добирает в основном в боковике: +6.0 ± 2.2 пп на бумагу за
 * историю, плюс в обеих половинах. Отскок найден на тех же сделках ликвидной трети, так что вне её это пока
 * «не вредит», а не «доказано». Цепочка из этого класса совпала со стендом час в час на всех 11 бумагах.
 */
public class DelayedExitSignalSource implements SignalSource {
    private final SignalSource delegate;

    private final int bars;

    private final double threshold;

    private MarketCondition immediate = lastCandles -> false;

    /** Придержанная продажа; null - ничего не ждёт. */
    private Signal held;

    private int waited;

    /**
     * @param delegate  чьи сигналы передавать
     * @param bars      через сколько баров после сигнала исполнять продажу
     * @param threshold с какой уверенности сигнал - сделка; тот же, что у стратегии
     */
    public DelayedExitSignalSource(SignalSource delegate, int bars, double threshold) {
        if (delegate == null) {
            throw new IllegalArgumentException("Нужно, чьи сигналы откладывать");
        }

        if (bars < 1) {
            throw new IllegalArgumentException("Отложить можно хотя бы на один бар, получено " + bars);
        }

        if (!(threshold > 0 && threshold <= 1)) {
            throw new IllegalArgumentException("Порог сделки - от нуля до единицы, получено " + threshold);
        }

        this.delegate = delegate;
        this.bars = bars;
        this.threshold = threshold;
    }

    /** Пока условие держится, продажа не откладывается, а придержанная выходит сразу. */
    public DelayedExitSignalSource setImmediateWhen(MarketCondition immediate) {
        if (immediate == null) {
            throw new IllegalArgumentException("Нужно условие срочного выхода");
        }

        this.immediate = immediate;

        return this;
    }

    @Override
    public Signal calculate(List<Candle> lastCandles) {
        Signal signal = delegate.calculate(lastCandles);

        if (held == null) {
            if (signal.confidence() <= -threshold && !immediate.holds(lastCandles)) {
                held = signal;
                waited = 0;

                return Signal.NEUTRAL;
            }

            return signal;
        }

        if (signal.confidence() >= threshold) {
            held = null;

            return signal;
        }

        if (++waited >= bars || immediate.holds(lastCandles)) {
            Signal released = held;

            held = null;

            return released;
        }

        return Signal.NEUTRAL;
    }
}
