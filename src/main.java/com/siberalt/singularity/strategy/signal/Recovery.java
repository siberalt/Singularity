package com.siberalt.singularity.strategy.signal;

import com.siberalt.singularity.entity.candle.Candle;

import java.util.List;

/** Release criterion combining elapsed bars and a bounce from the leg extreme. */
public record Recovery(int plateauBars, double bounce, double tolerance, double power, double retestAway) {
    public Recovery {
        if (plateauBars < 1 || !Double.isFinite(bounce) || bounce <= 0
            || !Double.isFinite(tolerance) || tolerance < 0 || !(power > 0)
            || !Double.isFinite(retestAway) || retestAway < 0) {
            throw new IllegalArgumentException("Invalid recovery parameters");
        }
    }

    public Recovery(int plateauBars, double bounce, double tolerance, double power) {
        this(plateauBars, bounce, tolerance, power, 0);
    }

    /**
     * Counts closed bars from activation onward. Without a positive, finite ATR,
     * the time component still works, with zero tolerance and no retest or bounce.
     */
    public boolean reached(List<Candle> bars, int from, double side, double bounceDistance, double atr) {
        boolean hasScale = Double.isFinite(atr) && atr > 0;
        double scale = hasScale ? atr : 0;
        double time = from < bars.size() ? (double) age(bars, from, side, scale) / plateauBars : 0;
        double distance = hasScale ? Math.max(0, bounceDistance) / atr / bounce : 0;

        if (time >= 1 || distance >= 1) {
            return true;
        }
        return Math.pow(time, power) + Math.pow(distance, power) >= 1;
    }

    private int age(List<Candle> bars, int from, double side, double scale) {
        double edge = bars.get(from).getCloseAsDouble();
        double toleranceDistance = tolerance * scale;
        double retestDistance = retestAway * scale;
        double away = 0;
        int lastExtreme = from;

        for (int at = from + 1; at < bars.size(); at++) {
            double close = bars.get(at).getCloseAsDouble();
            double along = side * (close - edge);
            if (along > toleranceDistance) {
                edge = close;
                lastExtreme = at;
                away = 0;
            } else if (retestDistance > 0 && along >= -toleranceDistance && away >= retestDistance) {
                lastExtreme = at;
                away = 0;
            } else {
                away = Math.max(away, -along);
            }
        }
        return bars.size() - 1 - lastExtreme;
    }
}
