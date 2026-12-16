import com.siberalt.singularity.broker.contract.execution.EventSubscriptionBroker;
import com.siberalt.singularity.broker.contract.service.exception.AbstractException;
import com.siberalt.singularity.broker.contract.service.instrument.DividendInstrumentService;
import com.siberalt.singularity.broker.contract.service.instrument.common.Dividend;
import com.siberalt.singularity.broker.contract.service.instrument.common.InstrumentType;
import com.siberalt.singularity.broker.contract.service.instrument.request.GetDividendsRequest;
import com.siberalt.singularity.broker.contract.service.market.request.CandleInterval;
import com.siberalt.singularity.broker.contract.value.money.Money;
import com.siberalt.singularity.broker.impl.mock.EventMockBroker;
import com.siberalt.singularity.broker.contract.service.margin.CurveFunding;
import com.siberalt.singularity.broker.contract.service.margin.FundingPolicy;
import com.siberalt.singularity.entity.instrument.SqliteCanonicalInstrumentRepository;
import com.siberalt.singularity.broker.impl.tinkoff.shared.factory.TinkoffInstrumentServiceFactory;
import com.siberalt.singularity.configuration.ConfigInterface;
import com.siberalt.singularity.configuration.YamlConfig;
import com.siberalt.singularity.entity.candle.Candle;
import com.siberalt.singularity.entity.candle.ReadCandleRepository;
import com.siberalt.singularity.entity.candle.SqliteCandleRepository;
import com.siberalt.singularity.entity.candle.SqliteCandleRepositoryFactory;
import com.siberalt.singularity.entity.instrument.InMemoryInstrumentRepository;
import com.siberalt.singularity.entity.instrument.Instrument;
import com.siberalt.singularity.entity.instrument.InstrumentIdResolver;
import com.siberalt.singularity.entity.instrument.InstrumentRepository;
import com.siberalt.singularity.entity.instrument.SqliteInstrumentRepository;
import com.siberalt.singularity.entity.operation.InMemoryOperationRepository;
import com.siberalt.singularity.entity.operation.Operation;
import com.siberalt.singularity.entity.operation.OperationRepository;
import com.siberalt.singularity.entity.operation.OperationState;
import com.siberalt.singularity.entity.order.InMemoryOrderRepository;
import com.siberalt.singularity.entity.order.OrderRepository;
import com.siberalt.singularity.presenter.google.PriceChart;
import com.siberalt.singularity.presenter.google.RsiChart;
import com.siberalt.singularity.presenter.google.VolatilityChart;
import com.siberalt.singularity.presenter.google.VolumeChart;
import com.siberalt.singularity.presenter.google.series.BarAxis;
import com.siberalt.singularity.presenter.google.series.FunctionSeriesProvider;
import com.siberalt.singularity.presenter.google.series.OrderSeriesProvider;
import com.siberalt.singularity.service.ConfigFacade;
import com.siberalt.singularity.shared.TimeRange;
import com.siberalt.singularity.simulation.SimulationClock;
import com.siberalt.singularity.strategy.Strategy;
import com.siberalt.singularity.strategy.extreme.ZigZagExtremeLocator;
import com.siberalt.singularity.strategy.impl.BasicTradeStrategy;
import com.siberalt.singularity.strategy.impl.quantity.FullLongQuantity;
import com.siberalt.singularity.strategy.indicator.Sma;
import com.siberalt.singularity.strategy.market.*;
import com.siberalt.singularity.strategy.signal.AggregatingSignalSource;
import com.siberalt.singularity.strategy.signal.AnchoredLegSlopeSignalSource;
import com.siberalt.singularity.strategy.signal.AnyOfSignalSource;
import com.siberalt.singularity.strategy.signal.ConditionalExitSignalSource;
import com.siberalt.singularity.strategy.signal.EntryExitSignalSource;
import com.siberalt.singularity.strategy.signal.Recovery;
import com.siberalt.singularity.strategy.signal.ResettingSignalSource;
import com.siberalt.singularity.strategy.signal.Signal;
import com.siberalt.singularity.strategy.signal.SignalSource;
import com.siberalt.singularity.strategy.signal.SlopeChangeFormula;
import com.siberalt.singularity.strategy.signal.SlopeChangeSignalSource;
import com.siberalt.singularity.strategy.signal.StretchPolicy;
import com.siberalt.singularity.strategy.signal.WindowSignalSource;
import com.siberalt.singularity.strategy.simulation.runner.AnalysisReport;
import com.siberalt.singularity.strategy.simulation.runner.EffectivenessAnalyzer;
import com.siberalt.singularity.strategy.simulation.runner.SimulationBrokerFactory;
import com.siberalt.singularity.strategy.simulation.runner.StrategyResult;
import com.siberalt.singularity.strategy.simulation.runner.StrategyStarter;
import ru.ttech.piapi.core.connector.ConnectorConfiguration;
import ru.ttech.piapi.core.connector.ServiceStubFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/**
 * Симуляция стратегии с сигналом ноги ({@link AnchoredLegSlopeSignalSource}) - отдельно от основной, чтобы разбирать
 * ногу, не трогая её.
 * <p>
 * Стратегия - та же, что в {@code BasicTradeStrategySimulation} (MIRROR между разворотами ZigZag(6),
 * EntryExit, запрет крутизны везде, кроме восходящего режима), и над ней - нога: включилась - выйти и не
 * входить, выключилась - слово снова за кривизной. На графике - заявки, SMA(70) и красная линия «Нога: спуск»
 * по закрытию, пока сигнал включён.
 * <p>
 * Что известно до этого (Сбербанк 2019-2026, окно 30 дней, отскок 3 ATR): ни одна из 27 настроек длины ноги,
 * среза регрессии и порога не находит спуск раньше случайного дня - через 10 дней после включения в среднем от
 * −0.4% до +2.2% при +0.31% у любого дня. Регрессия за дни крута, когда основная часть падения позади.
 */
public class AnchoredLegSlopeSimulation {
    private static final String INSTRUMENT_ID = "e6123145-9665-43e0-8413-cd61b8aa9b13"; // Сбербанк
    private static final CandleInterval CANDLE_INTERVAL = CandleInterval.DAY;

    /** Сторона сигнала ноги на каждом часе, по времени часа: −1 - включён, 0 - молчит. Для графика. */
    private static final TreeMap<Instant, Double> LEG_STATE = new TreeMap<>();

    public static void main(String[] args) throws AbstractException, IOException, java.sql.SQLException {
        Instant startTime = Instant.parse(System.getProperty("from", "2020-01-11T00:00:00Z"));
        Instant endTime = Instant.parse(System.getProperty("to", "2026-12-27T00:00:00Z"));

        double shortFraction = Double.parseDouble(System.getProperty("shortFraction", "1"));
        double borrowSpread = Double.parseDouble(System.getProperty("borrowSpread", "0"));

        if (!(shortFraction >= 0 && shortFraction <= 1) || !Double.isFinite(borrowSpread) || borrowSpread < 0) {
            throw new IllegalArgumentException("shortFraction должен быть в [0, 1], borrowSpread конечным и >= 0");
        }
        LEG_STATE.clear();

        ConfigInterface configuration = new YamlConfig(Files.newInputStream(Paths.get("src/main/resources/app.yaml")));
        String dbPath = ConfigFacade.of(configuration).getAsString("dbPath");
        SqliteCandleRepository candleRepository = new SqliteCandleRepositoryFactory().create(dbPath);
        SqliteInstrumentRepository instruments = new SqliteInstrumentRepository(java.sql.DriverManager.getConnection(dbPath));

        OrderRepository orderRepository = new InMemoryOrderRepository();
        OperationRepository operationRepository = new InMemoryOperationRepository();
        InstrumentRepository instrumentRepository = new InMemoryInstrumentRepository();
        instrumentRepository.save(
            EventMockBroker.DEFAULT_ID,
            new Instrument()
                .setInstrumentType(InstrumentType.SHARE)
                .setLot(1)
                .setIsin("RU102")
                .setCurrency("RUB")
                .setUid(INSTRUMENT_ID)
        );

        DividendCalendar dividends = tinkoffDividends(instruments, startTime, endTime);
        double commission = 0.0005;
        Money initialInvestment = Money.of("RUB", 1000000.00);

        FundingPolicy stockFunding = shortFraction > 0
            ? fundBorrowing(dbPath, candleRepository, borrowSpread) : FundingPolicy.FREE;
        SimulationBrokerFactory<EventMockBroker> brokerFactory = (clock, orders, operations) ->
            createBroker(candleRepository, instruments, instrumentRepository, orders, operations, clock,
                commission, shortFraction > 0 ? stockFunding : null);
        StrategyStarter<EventMockBroker> strategyStarter = (timeRange, accountId, broker, observer) -> {
            if (shortFraction > 0) {
                var service = broker.getOrderService();
                service.setShortsAllowed(true);
            }
            createStrategy(candleRepository, broker, accountId, dividends, shortFraction).run(observer);
        };

        AnalysisReport report = new EffectivenessAnalyzer<>(
            strategyStarter,
            INSTRUMENT_ID,
            initialInvestment,
            candleRepository,
            instruments,
            brokerFactory,
            orderRepository,
            operationRepository
        ).run(startTime, endTime);

        List<Operation> orders = operationRepository.getByAccountId(report.accountId(), new TimeRange(startTime, endTime))
            .stream()
            .filter(operation -> operation.state() == OperationState.EXECUTED)
            .filter(operation -> operation.direction().isBuy() || operation.direction().isSell())
            .sorted(Comparator.comparing(Operation::date)).toList();

        StrategyResult strategyResult = report.mainStrategyResult();

        System.out.println("----------------------------");
        System.out.println("Period days: " + Duration.between(startTime, endTime).toDays());
        System.out.printf("Total profit percent: %.2f%%\n", strategyResult.profitPercent());
        System.out.println("Total orders: " + orders.size());
        System.out.printf("APY: %.2f%%\n", strategyResult.apy());
        System.out.printf("Conservative APY: %.2f%%\n", report.conservativeStrategyResult().apy());
        System.out.printf("Efficiency: %.2f%%\n", report.effectivenessRatio());
        printLegSwitches(startTime);

        if (!java.awt.GraphicsEnvironment.isHeadless()) {
            drawChart(orders, candleRepository, instruments.idOf(INSTRUMENT_ID).orElseThrow(), startTime, endTime);
        }
    }

    private static FundingPolicy fundBorrowing(String dbPath, ReadCandleRepository candles, double spread)
        throws java.sql.SQLException {
        try (var connection = java.sql.DriverManager.getConnection(dbPath)) {
            long fund = new SqliteCanonicalInstrumentRepository(connection).findByIsin("RU000A1014L8")
                .orElseThrow(() -> new IllegalStateException("Нет инструмента LQDT")).getId();
            Candle first = candles.findAfterOrEqual(fund, Instant.EPOCH, 1).getFirst();
            return new CurveFunding(time -> time.isBefore(first.getTime()) ? first.getOpenAsDouble()
                : candles.findBeforeOrEqual(fund, time, 0).getLast().getOpenAsDouble(), spread);
        }
    }

    private static Strategy createStrategy(
        ReadCandleRepository candleRepository,
        EventSubscriptionBroker broker,
        String accountId,
        DividendCalendar dividends,
        double shortFraction
    ) {
        SlopeChangeSignalSource priceChange = new SlopeChangeSignalSource(
            StretchPolicy.betweenPivots(new ZigZagExtremeLocator(6))).setFormula(SlopeChangeFormula.MIRROR);

        // Recovery: бары плато, отскок в ATR, допуск нового минимума, степень границы, отход для ретеста.
        AnchoredLegSlopeSignalSource leg = AnchoredLegSlopeSignalSource.daily(
            new LegSlope(20), 40, 0.135, new Recovery(25, 4.5, 0.3, 10, 1), dividends)
            .setCeiling(0.5)
            .setMaxEntryBounce(0.5)
            .setShortMode(shortFraction > 0);

        SignalSource legSeen = candles -> {
            Signal signal = leg.calculate(candles);

            LEG_STATE.put(candles.getLast().getTime(), leg.isActive() ? -1.0 : 0.0);

            return signal;
        };
        SignalSource exit = new AnyOfSignalSource(
            legSeen,
            new ConditionalExitSignalSource(new ExDateWindow(dividends), ConditionalExitSignalSource.Side.LONG),
            priceChange
        );
        SignalSource entry = new AnyOfSignalSource(legSeen, priceChange);

        var entryExit = new EntryExitSignalSource(entry, exit, 0.65).setSide(EntryExitSignalSource.Side.LONG);
        var longQuantity = new FullLongQuantity();
        var shorts = new LegShortPosition(longQuantity, shortFraction);

        SignalSource signals = shortFraction > 0
            ? new AnyOfSignalSource(new ResettingSignalSource(legSeen, entryExit, Signal.SHORT_ENTRY::equals), entryExit)
            : entryExit;

        BasicTradeStrategy strategy = new BasicTradeStrategy(
            broker,
            INSTRUMENT_ID,
            accountId,
            new AggregatingSignalSource(CandleInterval.HOUR, new WindowSignalSource(signals, 300)),
            candleRepository
        );
        strategy.setTradeQuantity(shortFraction > 0 ? shorts : longQuantity);
        strategy.setLookbackCandles(60 * 24 * 300);
        strategy.setBuyThreshold(0.65);
        strategy.setSellThreshold(-0.65);
        strategy.setStep(1);

        return strategy;
    }

    /** Когда нога включалась и выключалась - по часам, которые видела стратегия; до начала окна - прогрев. */
    private static void printLegSwitches(Instant startTime) {
        double side = 0;

        System.out.println("Нога:");

        for (Map.Entry<Instant, Double> hour : LEG_STATE.entrySet()) {
            if (hour.getValue() != side) {
                System.out.println("  " + hour.getKey() + (hour.getValue() < 0 ? " включилась" : " выключилась")
                    + (hour.getKey().isBefore(startTime) ? " (прогрев)" : ""));
                side = hour.getValue();
            }
        }
    }

    /** Восходящий режим карты тренда стенда: полоса над SMA(80) вверх и не ближе 1 ATR(14) к средней. */
    private static MarketCondition upTrendRegime() {
        MarketSeries curve = candles -> Sma.seriesOf(candles, 80, Candle::getCloseAsDouble);
        DistanceBand band = new DistanceBand(curve, 2.5).setSlopeNarrowing(5, 5, 1).setReclaim((2.5 - 1) / 5);

        return BandTrend.risingDaily(band, 480, 1);
    }

    /** Календарь отсечек с Тинькофф: один запрос на весь прогон, с запасом в год назад. */
    private static DividendCalendar tinkoffDividends(SqliteInstrumentRepository instruments, Instant from, Instant to)
        throws IOException, AbstractException {
        ConfigInterface tinkoffConfiguration = new YamlConfig(
            Files.newInputStream(Paths.get("src/test/resources/broker/tinkoff/test-settings.yaml")));
        Properties properties = new Properties();

        properties.put("token", tinkoffConfiguration.get("readonlyToken"));

        DividendInstrumentService service = new TinkoffInstrumentServiceFactory()
            .create(ServiceStubFactory.create(ConnectorConfiguration.loadFromProperties(properties)));
        long instrumentId = instruments.idOf(INSTRUMENT_ID).orElseThrow();
        List<Dividend> paid = service.getDividends(
            GetDividendsRequest.of(INSTRUMENT_ID, from.minus(Duration.ofDays(365)), to)).getDividends();
        AnnouncedDividendCalendar calendar = new AnnouncedDividendCalendar(Map.of(instrumentId, paid));

        System.out.printf("Отсечек с Тинькофф по %s: %d, без дат %d, объявлено слишком поздно %d%n",
            INSTRUMENT_ID, paid.size(), calendar.skipped(), calendar.tooLate());

        return calendar;
    }

    /** Брокер с теми же условиями исполнения, что в основной симуляции. */
    private static EventMockBroker createBroker(
        ReadCandleRepository candleRepository,
        InstrumentIdResolver instrumentIds,
        InstrumentRepository instrumentRepository,
        OrderRepository orderRepository,
        OperationRepository operationRepository,
        SimulationClock clock,
        double commission,
        FundingPolicy stockFunding
    ) {
        var builder = EventMockBroker.builder(
            candleRepository,
            instrumentIds,
            instrumentRepository,
            orderRepository,
            operationRepository,
            clock
        ).setCommissionRatio(commission);
        if (stockFunding != null) {
            builder.setMarginSettlement(FundingPolicy.FREE, stockFunding, false);
        }
        EventMockBroker broker = builder.build();

        broker.getOrderService().getPriceModel().setHalfSpreadRatio(0.00015).setSlippageImpactRatio(0.0006);
        broker.getOrderService().getLiquidityModel().setInfiniteLiquidity(true).setParticipationRate(0.1);

        return broker;
    }

    private static void drawChart(List<Operation> orders, ReadCandleRepository candleRepository, long instrumentId,
                                  Instant startTime, Instant endTime) {
        List<Candle> candles = candleRepository.getPeriod(instrumentId, startTime, endTime);
        PriceChart priceChart = new PriceChart(candleRepository, instrumentId, Candle::getCloseAsDouble);

        priceChart.addSeriesProvider(new OrderSeriesProvider(orders)
            .setBuyPointsSize(4)
            .setSellPointsSize(4)
            .setIncludeOutOfRangeOrders(true));
        priceChart.addSeriesProvider(createSmaSeries(candles, 70, "#FFA500"));
        priceChart.addSeriesProvider(createLegSeries(candles));
        priceChart.setStepInterval(1);
        priceChart.setInterval(CANDLE_INTERVAL);
        priceChart.render(candles);

        // Нижние панели пишутся в свои файлы; без них страница показала бы их от прошлой симуляции.
        VolumeChart volumeChart = new VolumeChart(1);
        volumeChart.setInterval(CANDLE_INTERVAL);
        volumeChart.render(candles);
        RsiChart rsiChart = new RsiChart(1);
        rsiChart.setPeriod(14);
        rsiChart.setInterval(CANDLE_INTERVAL);
        rsiChart.render(candles);
        VolatilityChart volatilityChart = new VolatilityChart(1);
        volatilityChart.setPeriod(14);
        volatilityChart.setInterval(CANDLE_INTERVAL);
        volatilityChart.render(candles);
    }

    /** Линия по закрытию бара, пока нога включена; разрыв, пока молчит или бар не записан. */
    private static FunctionSeriesProvider createLegSeries(List<Candle> candles) {
        BarAxis axis = BarAxis.of(candles, CANDLE_INTERVAL);
        long[] indices = new long[axis.size()];
        double[] values = new double[axis.size()];

        for (int row = 0; row < axis.size(); row++) {
            Candle bar = axis.bars().get(row);
            Double side = LEG_STATE.get(bar.getTime());

            indices[row] = axis.indexAt(row);
            values[row] = side != null && side < 0 ? bar.getCloseAsDouble() : Double.NaN;
        }

        return createLineSeries("Нога: спуск", "#FF0000", indices, values);
    }

    private static FunctionSeriesProvider createSmaSeries(List<Candle> candles, int period, String color) {
        BarAxis axis = BarAxis.of(candles, CANDLE_INTERVAL);
        long[] indices = new long[axis.size()];

        for (int row = 0; row < axis.size(); row++) {
            indices[row] = axis.indexAt(row);
        }

        return createLineSeries("SMA(" + period + ")", color, indices,
            Sma.seriesOf(axis.bars(), period, Candle::getCloseAsDouble));
    }

    /** Линия через {@code values}, по одному на индекс свечи; {@link Double#NaN} - разрыв. */
    private static FunctionSeriesProvider createLineSeries(String title, String color, long[] indices, double[] values) {
        FunctionSeriesProvider provider = new FunctionSeriesProvider(title).setColor(color);

        if (indices.length < 2) {
            return provider;
        }

        Map<Long, Double> byIndex = new HashMap<>();

        for (int at = 0; at < indices.length; at++) {
            if (!Double.isNaN(values[at])) {
                byIndex.put(indices[at], values[at]);
            }
        }

        provider.addFunction(indices[0], indices[indices.length - 1], x -> byIndex.get(Math.round(x)));

        return provider;
    }
}
