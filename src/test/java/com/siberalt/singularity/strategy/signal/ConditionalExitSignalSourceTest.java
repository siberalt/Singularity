package com.siberalt.singularity.strategy.signal;

import com.siberalt.singularity.entity.candle.Candle;
import com.siberalt.singularity.entity.candle.TimePoint;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ConditionalExitSignalSourceTest {
    private static final List<Candle> ANY_CANDLES = List.of(
        Candle.of(TimePoint.NULL, 100, 100, 100, 100, 100)
    );

    /** Вход по сценарию на первом баре, дальше - условие выхода держится. */
    private Signal closingAfter(double entered, ConditionalExitSignalSource.Side side) {
        boolean[] first = {true};
        SignalSource entry = candles -> {
            Signal signal = first[0] ? new Signal(entered, 1) : Signal.NEUTRAL;

            first[0] = false;

            return signal;
        };
        SignalSource rule = new EntryExitSignalSource(entry,
            new ConditionalExitSignalSource(candles -> true).setClosing(side));

        rule.calculate(ANY_CANDLES);

        return rule.calculate(ANY_CANDLES);
    }

    @Test
    void closesEitherSideByDefault() {
        ConditionalExitSignalSource exit = new ConditionalExitSignalSource(candles -> true);

        assertEquals(SignalType.POSITION_EXIT_ANY, exit.calculate(ANY_CANDLES).type());
        assertEquals(-1, closingAfter(1, ConditionalExitSignalSource.Side.ANY).confidence());
        assertEquals(1, closingAfter(-1, ConditionalExitSignalSource.Side.ANY).confidence());
    }

    /** Шорт, открытый обёрткой на продаже, выход из лонга не закрывает - и покупки нет. */
    @Test
    void leavesTheShortAloneWhenToldToCloseALong() {
        assertEquals(-1, closingAfter(1, ConditionalExitSignalSource.Side.LONG).confidence());
        assertEquals(Signal.NEUTRAL, closingAfter(-1, ConditionalExitSignalSource.Side.LONG));
    }

    @Test
    void leavesTheLongAloneWhenToldToCloseAShort() {
        assertEquals(1, closingAfter(-1, ConditionalExitSignalSource.Side.SHORT).confidence());
        assertEquals(Signal.NEUTRAL, closingAfter(1, ConditionalExitSignalSource.Side.SHORT));
    }

    /** Без обёртки названная сторона - сделка: выход из лонга - продажа, из шорта - покупка. */
    @Test
    void readsAsATradeWithoutAWrapper() {
        assertEquals(-1, new ConditionalExitSignalSource(candles -> true)
            .setClosing(ConditionalExitSignalSource.Side.LONG).calculate(ANY_CANDLES).confidence());
        assertEquals(1, new ConditionalExitSignalSource(candles -> true)
            .setClosing(ConditionalExitSignalSource.Side.SHORT).calculate(ANY_CANDLES).confidence());
    }

    @Test
    void staysSilentWhileTheConditionDoesNotHold() {
        assertEquals(Signal.NEUTRAL, new ConditionalExitSignalSource(candles -> false)
            .setClosing(ConditionalExitSignalSource.Side.LONG).calculate(ANY_CANDLES));
    }

    @Test
    void refusesAMissingSide() {
        assertThrows(IllegalArgumentException.class,
            () -> new ConditionalExitSignalSource(candles -> true).setClosing(null));
    }
}
