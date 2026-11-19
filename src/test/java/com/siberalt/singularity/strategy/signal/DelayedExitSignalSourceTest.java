package com.siberalt.singularity.strategy.signal;

import com.siberalt.singularity.entity.candle.Candle;
import com.siberalt.singularity.entity.candle.TimePoint;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DelayedExitSignalSourceTest {
    private static final List<Candle> ANY_CANDLES = List.of(
        Candle.of(TimePoint.NULL, 100, 100, 100, 100, 100)
    );

    private static final Signal EXIT = new Signal(SignalType.POSITION_EXIT, -1, 1, Signal.UNDEFINED_SHARE);

    private static final Signal BUY = new Signal(1, 1);

    /** Говорит по сценарию, бар за баром, и помнит, сколько раз спросили. */
    private static class Scripted implements SignalSource {
        private final List<Signal> script;

        private int asked;

        Scripted(Signal... script) {
            this.script = List.of(script);
        }

        @Override
        public Signal calculate(List<Candle> lastCandles) {
            Signal signal = asked < script.size() ? script.get(asked) : Signal.NEUTRAL;

            asked++;

            return signal;
        }
    }

    private List<Signal> run(SignalSource source, int bars) {
        List<Signal> answers = new ArrayList<>();

        for (int bar = 0; bar < bars; bar++) {
            answers.add(source.calculate(ANY_CANDLES));
        }

        return answers;
    }

    @Test
    void passesWhatIsNotAStrongSellUntouched() {
        Signal weakSell = new Signal(-0.5, 1);
        List<Signal> answers = run(new DelayedExitSignalSource(new Scripted(BUY, weakSell, Signal.NEUTRAL), 3, 0.9), 3);

        assertSame(BUY, answers.get(0));
        assertSame(weakSell, answers.get(1));
        assertSame(Signal.NEUTRAL, answers.get(2));
    }

    @Test
    void releasesTheSellTheGivenNumberOfBarsAfterIt() {
        List<Signal> answers = run(new DelayedExitSignalSource(new Scripted(EXIT), 3, 0.9), 5);

        assertEquals(List.of(Signal.NEUTRAL, Signal.NEUTRAL, Signal.NEUTRAL, EXIT, Signal.NEUTRAL), answers);
    }

    @Test
    void dropsTheSellWhenABuyComesBackWhileWaiting() {
        List<Signal> answers = run(new DelayedExitSignalSource(new Scripted(EXIT, Signal.NEUTRAL, BUY), 3, 0.9), 6);

        assertEquals(List.of(Signal.NEUTRAL, Signal.NEUTRAL, BUY, Signal.NEUTRAL, Signal.NEUTRAL, Signal.NEUTRAL), answers);
    }

    @Test
    void keepsCountingFromTheFirstSellWhenAnotherOneArrives() {
        List<Signal> answers = run(new DelayedExitSignalSource(new Scripted(EXIT, EXIT, EXIT), 2, 0.9), 4);

        assertEquals(List.of(Signal.NEUTRAL, Signal.NEUTRAL, EXIT, Signal.NEUTRAL), answers);
    }

    @Test
    void asksTheDelegateOnEveryBarWhileWaiting() {
        Scripted delegate = new Scripted(EXIT);

        run(new DelayedExitSignalSource(delegate, 4, 0.9), 6);

        assertEquals(6, delegate.asked);
    }

    @Test
    void sellsAtOnceWhileTheUrgentConditionHolds() {
        boolean[] urgent = {true};
        DelayedExitSignalSource source = new DelayedExitSignalSource(new Scripted(EXIT), 3, 0.9)
            .setImmediateWhen(candles -> urgent[0]);

        assertSame(EXIT, source.calculate(ANY_CANDLES));
    }

    @Test
    void releasesTheHeldSellAsSoonAsTheUrgentConditionStarts() {
        boolean[] urgent = {false};
        DelayedExitSignalSource source = new DelayedExitSignalSource(new Scripted(EXIT), 10, 0.9)
            .setImmediateWhen(candles -> urgent[0]);

        assertSame(Signal.NEUTRAL, source.calculate(ANY_CANDLES));
        assertSame(Signal.NEUTRAL, source.calculate(ANY_CANDLES));

        urgent[0] = true;

        assertSame(EXIT, source.calculate(ANY_CANDLES));
    }

    @Test
    void refusesWhatCannotWork() {
        SignalSource any = new Scripted(EXIT);

        assertThrows(IllegalArgumentException.class, () -> new DelayedExitSignalSource(null, 3, 0.9));
        assertThrows(IllegalArgumentException.class, () -> new DelayedExitSignalSource(any, 0, 0.9));
        assertThrows(IllegalArgumentException.class, () -> new DelayedExitSignalSource(any, 3, 0));
        assertThrows(IllegalArgumentException.class, () -> new DelayedExitSignalSource(any, 3, 1.5));
        assertThrows(IllegalArgumentException.class, () -> new DelayedExitSignalSource(any, 3, 0.9).setImmediateWhen(null));
    }
}
