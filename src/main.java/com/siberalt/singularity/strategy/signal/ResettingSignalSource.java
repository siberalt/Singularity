package com.siberalt.singularity.strategy.signal;

import com.siberalt.singularity.entity.candle.Candle;

import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/** Передаёт сигнал делегата и сбрасывает указанный компонент, если сигнал удовлетворяет условию. */
public class ResettingSignalSource implements SignalSource {
    private final SignalSource delegate;
    private final Resettable target;
    private final Predicate<Signal> resetWhen;

    public ResettingSignalSource(SignalSource delegate, Resettable target, Predicate<Signal> resetWhen) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.target = Objects.requireNonNull(target, "target");
        this.resetWhen = Objects.requireNonNull(resetWhen, "resetWhen");
    }

    @Override
    public Signal calculate(List<Candle> lastCandles) {
        Signal signal = delegate.calculate(lastCandles);
        if (resetWhen.test(signal)) {
            target.reset();
        }
        return signal;
    }
}
