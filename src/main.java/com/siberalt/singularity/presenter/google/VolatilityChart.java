package com.siberalt.singularity.presenter.google;

import com.siberalt.singularity.broker.contract.service.market.request.CandleInterval;
import com.siberalt.singularity.entity.candle.Candle;
import com.siberalt.singularity.presenter.google.render.DataRenderer;
import com.siberalt.singularity.presenter.google.render.FasterXmlRenderer;
import com.siberalt.singularity.presenter.google.series.BarAxis;
import com.siberalt.singularity.presenter.google.series.Column;
import com.siberalt.singularity.presenter.google.series.ColumnRole;
import com.siberalt.singularity.presenter.google.series.ColumnType;
import com.siberalt.singularity.presenter.google.series.SeriesChunk;
import com.siberalt.singularity.strategy.volatility.IncrementalATR;

import java.util.List;
import java.util.Map;

/**
 * Волатильность баров графика, рядом с ценой: ATR в процентах цены закрытия, строка на бар.
 * <p>
 * В процентах, а не в рублях: так видно, когда рынок для этой бумаги стал бурным, а не только то, что она
 * подорожала. Считает тот же {@link IncrementalATR}, что и меры стратегий, по барам оси, а не по минутам за
 * ними. Пока период не набран, строка несёт {@code null} - разрыв, а не ноль.
 */
public class VolatilityChart {
    private static final String DEFAULT_OUTPUT = "src/main/resources/presenter/google/VolatilityChart.json";

    private int stepInterval = 1;

    private int period = 14;

    private CandleInterval interval;

    private DataRenderer dataRenderer = new FasterXmlRenderer(DEFAULT_OUTPUT);

    public VolatilityChart(int stepInterval, DataRenderer dataRenderer) {
        this.stepInterval = stepInterval;
        this.dataRenderer = dataRenderer;
    }

    public VolatilityChart(int stepInterval) {
        this.stepInterval = stepInterval;
    }

    public VolatilityChart() {
    }

    /** Ширина бара, как у {@link PriceChart#setInterval}: волатильность - этих баров. */
    public VolatilityChart setInterval(CandleInterval interval) {
        this.interval = interval;

        return this;
    }

    public VolatilityChart setPeriod(int period) {
        if (period < 1) {
            throw new IllegalArgumentException("Период ATR хотя бы в один бар, получено " + period);
        }

        this.period = period;

        return this;
    }

    public void render(List<Candle> candles) {
        dataRenderer.render(chunkOf(candles));
    }

    /** Что {@link #render(List)} отдаёт рендереру. */
    public SeriesChunk chunkOf(List<Candle> candles) {
        if (candles.isEmpty()) {
            throw new IllegalArgumentException("Нечего рисовать: свечей нет");
        }

        BarAxis axis = interval == null ? BarAxis.ofBars(candles) : BarAxis.of(candles, interval);
        List<Candle> bars = axis.bars();
        IncrementalATR atr = new IncrementalATR(period);
        Object[][] data = new Object[axis.rowsAt(stepInterval)][2];

        // Через ATR проходит каждый бар, нарисованный или нет: пропуск сдвинул бы сглаживание.
        for (int row = 0; row < bars.size(); row++) {
            double value = atr.add(bars.get(row));
            double close = bars.get(row).getCloseAsDouble();

            if (row % stepInterval == 0) {
                data[row / stepInterval] = new Object[]{
                    bars.get(row).getTime().toString(),
                    value > 0 && close > 0 ? 100 * value / close : null
                };
            }
        }

        return new SeriesChunk(
            List.of(
                new Column(ColumnType.DATE, ColumnRole.DOMAIN, "Time"),
                new Column(ColumnType.NUMBER, ColumnRole.DATA, "ATR(" + period + "), % цены")
            ),
            data,
            List.of(
                Map.of(),
                Map.of("color", "#c62828", "lineWidth", 1)
            )
        );
    }
}
