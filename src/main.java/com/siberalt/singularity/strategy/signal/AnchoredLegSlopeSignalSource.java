package com.siberalt.singularity.strategy.signal;

import com.siberalt.singularity.broker.contract.service.market.request.CandleInterval;
import com.siberalt.singularity.entity.candle.Candle;
import com.siberalt.singularity.strategy.market.ClosedBars;
import com.siberalt.singularity.strategy.market.DividendCalendar;
import com.siberalt.singularity.strategy.market.ExDateGapFilter;
import com.siberalt.singularity.strategy.market.LegSlope;
import com.siberalt.singularity.strategy.volatility.ATRVolatilityCalculator;
import com.siberalt.singularity.strategy.volatility.VolatilityCalculator;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.function.ToDoubleFunction;

/**
 * Tracks a decline from the extremum selected by {@link LegSlope} at activation.
 * The tracking slope uses the whole anchored segment once it has enough bars.
 * {@link Recovery} and the optional activation-price ceiling release the signal.
 * The recovery low and clock start at activation.
 */
public final class AnchoredLegSlopeSignalSource implements SignalSource {
    private static final Signal EXIT = new Signal(SignalType.POSITION_EXIT, -1, 1, Signal.UNDEFINED_SHARE);

    private final ClosedBars closedBars;
    private final VolatilityCalculator volatility;
    private final LegSlope entryLeg;
    private final ToDoubleFunction<List<Candle>> trackingMeasure;
    private final int trackingMinBars;
    private final double threshold;
    private final Recovery recovery;

    private Instant lastSeen;
    private Signal lastSignal = Signal.NEUTRAL;
    private int anchor = -1;
    private int activationBar;
    private boolean armed = true;
    private boolean shortMode;
    private double low;
    private double activationPrice;
    private double ceilingAtr = Double.POSITIVE_INFINITY;
    private double maxEntryBounceAtr = Double.POSITIVE_INFINITY;
    private List<Candle> previousBars;
    private double currentAtr = Double.NaN;
    private double entrySlope = Double.NaN;
    private int entryAnchor;

    /**
     * The feed must retain its closed bars in append-only order for the duration
     * of the run. A price adjustment may change their prices, but not their positions.
     * The entry leg selects the anchor and measures its slope. The tracking
     * function receives the segment starting at that fixed anchor and returns
     * a slope in price per bar, which is divided by the current local ATR.
     */
    public AnchoredLegSlopeSignalSource(ClosedBars closedBars, VolatilityCalculator volatility,
                                        LegSlope entryLeg, int trackingMinBars,
                                        ToDoubleFunction<List<Candle>> trackingMeasure,
                                        double threshold, Recovery recovery) {
        if (trackingMinBars < 2 || !Double.isFinite(threshold) || threshold <= 0) {
            throw new IllegalArgumentException("Invalid leg parameters");
        }

        this.closedBars = Objects.requireNonNull(closedBars);
        this.volatility = Objects.requireNonNull(volatility);
        this.entryLeg = Objects.requireNonNull(entryLeg);
        this.trackingMeasure = Objects.requireNonNull(trackingMeasure);
        this.trackingMinBars = trackingMinBars;
        this.threshold = threshold;
        this.recovery = Objects.requireNonNull(recovery);
    }

    public static AnchoredLegSlopeSignalSource daily(LegSlope entryLeg, int trackingMinBars,
                                                    double threshold, Recovery recovery, DividendCalendar dividends) {
        return new AnchoredLegSlopeSignalSource(
            new ClosedBars(CandleInterval.DAY, Integer.MAX_VALUE, new ExDateGapFilter(dividends)),
            new ATRVolatilityCalculator(), entryLeg, trackingMinBars,
            bars -> LegSlope.slopeOf(bars, 0), threshold, recovery);
    }

    @Override
    public Signal calculate(List<Candle> candles) {
        if (!candles.isEmpty() && (lastSeen == null || candles.getLast().getTime().isAfter(lastSeen))) {
            boolean wasActive = anchor >= 0;
            lastSeen = candles.getLast().getTime();
            update(candles);
            if (anchor < 0) {
                lastSignal = shortMode && wasActive ? Signal.SHORT_EXIT : Signal.NEUTRAL;
            } else if (!wasActive) {
                lastSignal = shortMode ? Signal.SHORT_ENTRY : EXIT;
            } else {
                double slope = trackingSlope();
                double confidence = Double.isNaN(slope) ? 0 : Math.tanh(slope / threshold);
                lastSignal = new Signal(SignalType.UPSIDE, confidence, 1, Signal.UNDEFINED_SHARE);
            }
        }

        return lastSignal;
    }

    /** В режиме шорта активация открывает шорт, а деактивация запрашивает откуп. */
    public AnchoredLegSlopeSignalSource setShortMode(boolean shortMode) {
        this.shortMode = shortMode;
        return this;
    }

    public boolean quiet(List<Candle> candles) {
        calculate(candles);
        return !isActive();
    }

    public boolean isActive() {
        return anchor >= 0;
    }

    /** Releases when the close reaches the activation price plus this many current ATRs. */
    public AnchoredLegSlopeSignalSource setCeiling(double atr) {
        if (!Double.isFinite(atr) || atr < 0) {
            throw new IllegalArgumentException("The ceiling in ATR must be finite and non-negative");
        }
        ceilingAtr = atr;
        return this;
    }

    /** Limits the rebound above the lowest closed-bar close since the entry anchor. */
    public AnchoredLegSlopeSignalSource setMaxEntryBounce(double atr) {
        if (!Double.isFinite(atr) || atr < 0) {
            throw new IllegalArgumentException("The entry bounce limit in ATR must be finite and non-negative");
        }
        maxEntryBounceAtr = atr;
        return this;
    }

    /** Slope in ATR per bar from the activation extremum, once trackingMinBars is reached. */
    public double trackingSlope() {
        if (anchor < 0 || previousBars.size() - anchor < trackingMinBars
            || !Double.isFinite(currentAtr) || currentAtr <= 0) {
            return Double.NaN;
        }
        return trackingMeasure.applyAsDouble(previousBars.subList(anchor, previousBars.size())) / currentAtr;
    }

    private void update(List<Candle> candles) {
        List<Candle> bars = closedBars.of(candles);
        if (bars.isEmpty()) {
            return;
        }

        double price = candles.getLast().getCloseAsDouble();
        if (bars != previousBars) {
            previousBars = bars;
            currentAtr = volatility.calculate(bars);
            entryAnchor = entryLeg.anchorOf(bars);
            entrySlope = entryAnchor >= 0 ? entryLeg.of(bars, entryAnchor) : Double.NaN;
        }

        if (anchor < 0) {
            if (entrySlope > -threshold) {
                armed = true;
            }
            if (armed && entrySlope <= -threshold && entryBounceAllowed(bars, price)) {
                anchor = entryAnchor;
                activationBar = bars.size() - 1;
                low = price;
                activationPrice = price;
            }
            return;
        }

        low = Math.min(low, price);
        boolean ceilingReached = Double.isFinite(currentAtr) && currentAtr > 0
            && price - activationPrice >= ceilingAtr * currentAtr;
        if (ceilingReached || recovery.reached(bars, activationBar, -1, price - low, currentAtr)) {
            anchor = -1;
            armed = entrySlope > -threshold;
        }
    }

    private boolean entryBounceAllowed(List<Candle> bars, double price) {
        if (Double.isInfinite(maxEntryBounceAtr)) {
            return true;
        }
        if (!Double.isFinite(currentAtr) || currentAtr <= 0) {
            return false;
        }

        double minimum = price;
        for (int at = entryAnchor; at < bars.size(); at++) {
            minimum = Math.min(minimum, bars.get(at).getCloseAsDouble());
        }
        return price - minimum <= maxEntryBounceAtr * currentAtr;
    }
}
