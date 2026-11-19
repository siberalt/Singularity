import com.siberalt.singularity.broker.contract.execution.EventSubscriptionBroker;
import com.siberalt.singularity.broker.contract.service.exception.AbstractException;
import com.siberalt.singularity.broker.contract.service.instrument.common.InstrumentType;
import com.siberalt.singularity.broker.contract.service.market.request.CandleInterval;
import com.siberalt.singularity.broker.contract.value.money.Money;
import com.siberalt.singularity.broker.impl.decorator.PositionRiskManagerSignalSource;
import com.siberalt.singularity.broker.contract.service.instrument.DividendInstrumentService;
import com.siberalt.singularity.broker.contract.service.instrument.common.Dividend;
import com.siberalt.singularity.broker.contract.service.instrument.request.GetDividendsRequest;
import com.siberalt.singularity.broker.impl.mock.EventMockBroker;
import com.siberalt.singularity.broker.impl.tinkoff.shared.AbstractTinkoffBroker;
import com.siberalt.singularity.broker.impl.tinkoff.shared.factory.TinkoffInstrumentServiceFactory;
import com.siberalt.singularity.configuration.ConfigInterface;
import com.siberalt.singularity.configuration.YamlConfig;
import com.siberalt.singularity.entity.candle.*;
import com.siberalt.singularity.entity.instrument.InstrumentIdResolver;
import com.siberalt.singularity.entity.instrument.SqliteInstrumentRepository;
import com.siberalt.singularity.entity.instrument.InMemoryInstrumentRepository;
import com.siberalt.singularity.entity.instrument.Instrument;
import com.siberalt.singularity.entity.instrument.InstrumentRepository;
import com.siberalt.singularity.entity.operation.InMemoryOperationRepository;
import com.siberalt.singularity.entity.operation.Operation;
import com.siberalt.singularity.entity.operation.OperationRepository;
import com.siberalt.singularity.entity.operation.OperationState;
import com.siberalt.singularity.entity.operation.ReadOperationRepository;
import com.siberalt.singularity.entity.order.InMemoryOrderRepository;
import com.siberalt.singularity.entity.order.OrderRepository;
import com.siberalt.singularity.presenter.google.PriceChart;
import com.siberalt.singularity.presenter.google.VolatilityChart;
import com.siberalt.singularity.presenter.google.RsiChart;
import com.siberalt.singularity.presenter.google.VolumeChart;
import com.siberalt.singularity.presenter.google.series.FunctionGroupSeriesProvider;
import com.siberalt.singularity.presenter.google.series.BarAxis;
import com.siberalt.singularity.presenter.google.series.FunctionSeriesProvider;
import com.siberalt.singularity.presenter.google.series.OrderSeriesProvider;
import com.siberalt.singularity.service.ConfigFacade;
import com.siberalt.singularity.shared.TimeRange;
import com.siberalt.singularity.simulation.SimulationClock;
import com.siberalt.singularity.strategy.Strategy;
import com.siberalt.singularity.strategy.extreme.*;
import com.siberalt.singularity.strategy.impl.BasicTradeStrategy;
import com.siberalt.singularity.strategy.indicator.IncrementalRsi;
import com.siberalt.singularity.strategy.indicator.Sma;
import com.siberalt.singularity.strategy.indicator.Vwap;
import com.siberalt.singularity.strategy.level.Level;
import com.siberalt.singularity.strategy.level.LevelDetector;
import com.siberalt.singularity.strategy.level.linear.StatelessClusterLevelDetector;
import com.siberalt.singularity.strategy.level.selector.*;
import com.siberalt.singularity.strategy.level.track.*;
import com.siberalt.singularity.strategy.market.AnnouncedDividendCalendar;
import com.siberalt.singularity.strategy.market.DividendCalendar;
import com.siberalt.singularity.strategy.market.ExDateWindow;
import com.siberalt.singularity.strategy.market.BandTrend;
import com.siberalt.singularity.strategy.market.DistanceBand;
import com.siberalt.singularity.strategy.market.MarketCondition;
import com.siberalt.singularity.strategy.market.MarketSeries;
import com.siberalt.singularity.strategy.market.position.BaseEntryPriceCalculator;
import com.siberalt.singularity.strategy.simulation.runner.AnalysisReport;
import com.siberalt.singularity.strategy.simulation.runner.EffectivenessAnalyzer;
import com.siberalt.singularity.strategy.simulation.runner.StrategyResult;
import com.siberalt.singularity.strategy.simulation.runner.SimulationBrokerFactory;
import com.siberalt.singularity.strategy.simulation.runner.StrategyStarter;
import com.siberalt.singularity.strategy.signal.*;
import com.siberalt.singularity.strategy.signal.condition.SteepnessGate;
import com.siberalt.singularity.strategy.signal.extreme.MaximinSignalSource;
import com.siberalt.singularity.strategy.signal.level.KeyLevelsSignalSource;
import com.siberalt.singularity.strategy.signal.level.SimpleLevelBasedSignalSource;
import com.siberalt.singularity.strategy.signal.level.adaptive.AdaptiveSignalSource;
import com.siberalt.singularity.strategy.signal.subrange.CalendarPeriodFilterDecorator;
import com.siberalt.singularity.strategy.signal.trend.MacdSignalSource;
import com.siberalt.singularity.strategy.signal.trend.MovingAverageCrossSignalSource;
import com.siberalt.singularity.strategy.signal.volume.VWAPSignalSource;
import com.siberalt.singularity.strategy.volatility.ATRVolatilityCalculator;
import com.siberalt.singularity.strategy.volatility.VolatilityCalculator;
import ru.ttech.piapi.core.connector.ConnectorConfiguration;
import ru.ttech.piapi.core.connector.ServiceStubFactory;

import java.awt.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.List;
import java.util.stream.Collectors;

public class BasicTradeStrategySimulation {
    private final static String INSTRUMENT_ID = "e6123145-9665-43e0-8413-cd61b8aa9b13"; // Сбербанк
    private final static CandleInterval CANDLE_INTERVAL = CandleInterval.DAY; // Сбербанк
    /** The VWAP line starts over every day (true) or runs from the first candle of the period (false). */
    private final static boolean VWAP_RESET_DAILY = false;

    public static void main(String[] args) throws AbstractException, IOException, java.sql.SQLException {
//        Instant startTime = Instant.parse("2019-06-01T00:00:00Z");
//        Instant endTime = Instant.parse("2026-12-31T00:00:00Z");

        Instant startTime = Instant.parse("2021-10-11T00:00:00Z");
        Instant endTime = Instant.parse("2022-04-27T00:00:00Z");

//        Instant startTime = Instant.parse("2024-05-20T00:00:00Z");
//        Instant endTime = Instant.parse("2024-07-30T00:00:00Z");

        ConfigInterface configuration = new YamlConfig(
            Files.newInputStream(Paths.get("src/main/resources/app.yaml"))
        );

        String dbPath = ConfigFacade.of(configuration).getAsString("dbPath");
        SqliteCandleRepositoryFactory sqliteCandleRepositoryFactory = new SqliteCandleRepositoryFactory();
        SqliteCandleRepository candleRepository = sqliteCandleRepositoryFactory.create(dbPath);
        // The broker trades by uid and the candles are kept by our id; the listings say which is which.
        SqliteInstrumentRepository instruments = new SqliteInstrumentRepository(java.sql.DriverManager.getConnection(dbPath));

        OrderRepository orderRepository = new InMemoryOrderRepository();
        OperationRepository operationRepository = new InMemoryOperationRepository();
        boolean enableTracing = false;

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

        ExtremeLocator maximumLocator = PivotPointExtremeLocator.ofMaximums(100);
        ExtremeLocator minimumLocator = PivotPointExtremeLocator.ofMinimums(100);

        LevelDetectorWindowTracker supportTracker = createLevelDetector(1.4, minimumLocator);
        LevelDetectorWindowTracker resistanceTracker = createLevelDetector(1.4, maximumLocator);

        var levelSelector = new StrongestLevelPairSelector(2);
        LevelPairSelectorWindowTracker selectorTracker = new LevelPairSelectorWindowTracker(levelSelector);

        DividendCalendar dividends = tinkoffDividends(instruments, startTime, endTime);

        double commission = 0.0005;
        Money initialInvestment = Money.of("RUB", 1000000.00);

        // One definition of the execution terms, used for the strategy's broker and for the
        // benchmark's - a buy-and-hold measured on easier terms than the strategy is not a
        // comparison.
        SimulationBrokerFactory<EventMockBroker> brokerFactory = (clock, orders, operations) ->
            createBroker(candleRepository, instruments, instrumentRepository, orders, operations, clock, commission);

        StrategyStarter<EventMockBroker> strategyStarter = (timeRange, accountId, broker, observer) ->
        {
            Strategy strategy = createLevelsStrategy(
                operationRepository,
                candleRepository,
                broker,
                accountId,
                supportTracker,
                resistanceTracker,
                selectorTracker,
                maximumLocator,
                minimumLocator,
                dividends
            );
            strategy.run(observer);
        };

        EffectivenessAnalyzer<EventMockBroker> analyzer = new EffectivenessAnalyzer<>(
            strategyStarter,
            INSTRUMENT_ID,
            initialInvestment,
            candleRepository,
            instruments,
            brokerFactory,
            orderRepository,
            operationRepository
        );

        AnalysisReport report = analyzer.run(startTime, endTime);

        System.out.println("----------------------------");

        List<Operation> orders = operationRepository.getByAccountId(report.accountId(), new TimeRange(startTime, endTime))
            .stream()
            .filter(operation -> operation.state() == OperationState.EXECUTED)
            .filter(operation -> operation.direction().isBuy() || operation.direction().isSell())
            .sorted(Comparator.comparing(Operation::date)).toList();

        StrategyResult strategyResult = report.mainStrategyResult();
        StrategyResult conservativeStrategyResult = report.conservativeStrategyResult();

        System.out.println("Simulation completed. Time elapsed: " + strategyResult.executionDuration());
        System.out.println("Period days: " + Duration.between(startTime, endTime).toDays());
        System.out.printf("Absolute profit: %.2f\n", strategyResult.profit().getQuotation().toDouble());
        System.out.printf("Total profit percent: %.2f%%\n", strategyResult.profitPercent());
        System.out.println("Total orders: " + orders.size());
        System.out.printf("Initial investment: %.2f\n", initialInvestment.getQuotation().toDouble());
        System.out.printf("Result balance: %.2f\n", strategyResult.balance().getQuotation().toDouble());
        System.out.printf("APY: %.2f%%\n", strategyResult.apy());
        System.out.printf("Conservative APY: %.2f%%\n", conservativeStrategyResult.apy());
        System.out.printf("Efficiency: %.2f%%\n", report.effectivenessRatio());

        if (!enableTracing) {
            drawOrdersChart(
                List.of(),
                List.of(),
                orders,
                candleRepository,
                instruments.idOf(INSTRUMENT_ID).orElseThrow(),
                startTime,
                endTime,
                List.of()
            );
        } else {
            drawOrdersChart(
                supportTracker.getSnapshots(),
                resistanceTracker.getSnapshots(),
                orders,
                candleRepository,
                instruments.idOf(INSTRUMENT_ID).orElseThrow(),
                startTime,
                endTime,
                selectorTracker.getTrackedLevelPairs()
            );
        }
    }

    /**
     * Календарь отсечек с Тинькофф: один запрос на весь период прогона, дальше читается снимок.
     * <p>
     * Один, а не по мере надобности, и это существенно. {@link
     * com.siberalt.singularity.strategy.market.BrokerDividendCalendar} перезапрашивает брокера раз в сутки
     * <i>симулируемого</i> времени - на прогоне с 2023 по 2026 это около тысячи четырёхсот запросов, каждый
     * с одним и тем же ответом: что брокер знает сегодня про март 2023-го, от даты вопроса не зависит.
     * Перезапрос там нужен для живой торговли, где объявления приходят со временем; здесь он не нужен.
     * <p>
     * От подглядывания в будущее защищает не частота запросов, а {@code declaredDate} внутри
     * {@link AnnouncedDividendCalendar}: дивиденд, объявленный позже бара, на этом баре не виден, сколько
     * бы раз его ни скачивали.
     * <p>
     * Запрос идёт с запасом в год назад от начала: которой из своих дат брокер фильтрует диапазон -
     * объявления, отсечки или выплаты, - контракт не обещает, и дивиденд, объявленный до начала прогона, но
     * с отсечкой внутри него, терять нельзя.
     */
    private static DividendCalendar tinkoffDividends(SqliteInstrumentRepository instruments,
                                                     Instant from, Instant to)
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

        AnnouncedDividendCalendar calendar = new AnnouncedDividendCalendar(
            Map.of(instrumentId, paid));

        // Печатается, потому что иначе «правило ни разу не сработало» не отличить от «отсечек не было»:
        // declaredDate у брокера - не публичное объявление, и приходит он иногда уже после дня покупки.
        System.out.printf("Отсечек с Тинькофф по %s: %d, без дат %d, объявлено слишком поздно %d%n",
            INSTRUMENT_ID, paid.size(), calendar.skipped(), calendar.tooLate());

        return calendar;
    }

    /**
     * Восходящий режим карты тренда стенда: дневная полоса DistanceBand над SMA(80) (ширина 2.5, сужение
     * 5/5/1, отмена 0.3) смотрит вверх, и последний закрытый день не ближе 1 ATR(14) к средней.
     */
    private static MarketCondition upTrendRegime() {
        MarketSeries curve = candles -> Sma.seriesOf(candles, 80, Candle::getCloseAsDouble);
        DistanceBand band = new DistanceBand(curve, 2.5).setSlopeNarrowing(5, 5, 1).setReclaim((2.5 - 1) / 5);

        return BandTrend.risingDaily(band, 480, 1);
    }

    private static Strategy createLevelsStrategy(
        ReadOperationRepository readOperationRepository,
        ReadCandleRepository candleRepository,
        EventSubscriptionBroker broker,
        String accountId,
        LevelDetector supportDetector,
        LevelDetector resistanceDetector,
        LevelPairSelector selectorTracker,
        ExtremeLocator maximaBaseLocator,
        ExtremeLocator minimaBaseLocator,
        DividendCalendar dividends
    ) {
        // SignalSource priceChange = new PivotSlopeSignalSource(8);
        // SignalSource priceChange = new SlopeChangeSignalSource(120);

        SlopeChangeSignalSource priceChange = new SlopeChangeSignalSource(StretchPolicy.betweenPivots(new ZigZagExtremeLocator(6))).setFormula(SlopeChangeFormula.MIRROR);

        // Срок закрывает позицию под отсечку независимо от мнения выхода, и закрывает любую сторону:
        // направление позиции знает только сама обёртка. Окно по умолчанию - день покупки и день перед
        // ним, потому что гэп приходит на следующий день, а заявка доходит через бар.
        // Выходов два, и порядок значит приоритет: отсечка обязательна, своё правило условно. Смешивать
        // их нельзя - половина выхода не выход, - поэтому AnyOf, а не взвешенный состав.
        SignalSource exit = new AnyOfSignalSource(
            new ConditionalExitSignalSource(new ExDateWindow(dividends), ConditionalExitSignalSource.Side.LONG),
            priceChange
        );
        // Не покупать на крутых отрезках: 0.133 ATR за бар - медиана крутизны по ликвидной трети до 2023-07.
        // Продажи фильтр пропускает всегда. Замер - в javadoc SteepnessGate.
//        SignalSource entryExit = new FilterSignalSource(
//            new EntryExitSignalSource(priceChange, exit),
//            new SteepnessGate(new SlopeSteepness(priceChange), 0.133)
//        );

//        SignalSource entryExit = new EntryExitSignalSource(priceChange, exit);

        // UPFREE: запрет крутизны везде, кроме восходящего режима карты тренда стенда - сторона дневной
        // полосы вверх и дальше 1 ATR от SMA(80). Режим читается на каждом баре, до запрета: дневные бары
        // собираются из того, что прошло, и пропуск часа исказил бы день. На стенде: Сбербанк одним окном
        // с 2019-10 +584.7 против фонда (голая MIRROR +489.4), но на ликвидной трети минус FLAT −12.7 ± 9.2.
        MarketCondition upTrend = upTrendRegime();
        SteepnessGate steepness = new SteepnessGate(new SlopeSteepness(priceChange), 0.133);
        SignalSource entryExit = new FilterSignalSource(
            new EntryExitSignalSource(priceChange, exit),
            (candles, signal) -> upTrend.holds(candles) || steepness.holds(candles, signal)
        );

        // Продажа - через 24 часовых бара после сигнала, если кривизна не купила снова: после подтверждения
        // разворота цена в первые часы отскакивает. В окне отсечки - сразу. Под окном баров: бары считаются
        // вызовами. Задержка - над фильтром: над голой MIRROR она не помогает. Замер - в javadoc
        // DelayedExitSignalSource.
        SignalSource delayedExit = new DelayedExitSignalSource(entryExit, 24, 0.9)
            .setImmediateWhen(new ExDateWindow(dividends));

        BasicTradeStrategy strategy = new BasicTradeStrategy(
            broker,
            INSTRUMENT_ID,
            accountId,
            new AggregatingSignalSource(
                CandleInterval.HOUR,
                new WindowSignalSource(entryExit, 300)
            ),
            candleRepository
        );
        strategy.setLookbackCandles(60 * 24 * 300);
        strategy.setBuyThreshold(0.9);
        strategy.setSellThreshold(-0.9);
        strategy.setStep(1);

        return strategy;
    }

    /**
     * The broker one simulation run trades through, and the only place the execution terms are
     * written down. Both the strategy and the benchmark it is measured against are built from here,
     * so neither can quietly get an easier market than the other.
     */
    private static EventMockBroker createBroker(
        ReadCandleRepository candleRepository,
        InstrumentIdResolver instrumentIds,
        InstrumentRepository instrumentRepository,
        OrderRepository orderRepository,
        OperationRepository operationRepository,
        SimulationClock clock,
        double commission
    ) {
        EventMockBroker broker = EventMockBroker.builder(
            candleRepository,
            instrumentIds,
            instrumentRepository,
            orderRepository,
            operationRepository,
            clock
        )
            .setCommissionRatio(commission)
            .build();

        broker.getOrderService().getPriceModel().setHalfSpreadRatio(0.00015).setSlippageImpactRatio(0.0006);
        broker.getOrderService().getLiquidityModel().setInfiniteLiquidity(true).setParticipationRate(0.1);
//        broker.getOrderService().setExecutionLatency(Duration.ofMinutes(0));

        return broker;
    }

    private static void drawOrdersChart(
        List<SnapshotLevelGroup> supportLevelsSnapshots,
        List<SnapshotLevelGroup> resistanceLevelsSnapshots,
        List<Operation> ordersOperations,
        ReadCandleRepository candleRepository,
        long instrumentId,
        Instant startTime,
        Instant endTime,
        List<LevelPairsSnapshot> levelPairsSnapshots
    ) {
        List<Candle> candles = candleRepository.getPeriod(instrumentId, startTime, endTime);

        OrderSeriesProvider orderSeriesProvider = new OrderSeriesProvider(ordersOperations)
            .setBuyPointsSize(4)
            .setSellPointsSize(4)
            .setIncludeOutOfRangeOrders(true);

        PriceChart priceChart = new PriceChart(
            candleRepository,
            instrumentId,
            Candle::getCloseAsDouble
        );
        priceChart.addSeriesProvider(orderSeriesProvider);
        // priceChart.addSeriesProvider(createVwapSeries(candles));
        priceChart.addSeriesProvider(createSmaSeries(candles, 70, "#FFA500"));
        // priceChart.addSeriesProvider(createSmaSeries(candles, 200, "#AAAAAA"));
        List<List<Level<Double>>> selectedSupportLevels = levelPairsSnapshots.stream()
            .map(snapshot -> snapshot.levelPairs().stream().map(LevelPair::support).toList())
            .toList();
        List<List<Level<Double>>> selectedResistanceLevels = levelPairsSnapshots.stream()
            .map(snapshot -> snapshot.levelPairs().stream().map(LevelPair::resistance).toList())
            .toList();

        addLevelsToChart(
            priceChart,
            "Support",
            supportLevelsSnapshots,
            "#00FFFA",
            selectedSupportLevels,
            "#008B8B"
        );
        addLevelsToChart(
            priceChart,
            "Resistance",
            resistanceLevelsSnapshots,
            "#FFBB00",
            selectedResistanceLevels,
            "#CC8400"
        );
        priceChart.setStepInterval(1);
        priceChart.setInterval(CANDLE_INTERVAL);
        priceChart.render(candles);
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
        Toolkit.getDefaultToolkit().beep();
    }

    /**
     * VWAP at every candle of the chart, from the first one or - with {@link #VWAP_RESET_DAILY} - from
     * the start of each day. The chart addresses candles by their own index, not by their place in the
     * list, so the function is keyed by that and read at the index of each bar's first candle: a bar
     * shows the VWAP as it stood when the bar opened.
     */
    private static FunctionSeriesProvider createVwapSeries(List<Candle> candles) {
        return createLineSeries(
            "VWAP",
            "#FF00FF",
            candles.stream().mapToLong(Candle::getIndex).toArray(),
            Vwap.seriesOf(candles, Candle::getCloseAsDouble, VWAP_RESET_DAILY)
        );
    }

    /**
     * A simple moving average of the closes of the chart's own bars, so SMA(50) is fifty bars as drawn
     * and not fifty minutes. Read at the index of each bar's first candle, which is where the chart
     * looks.
     */
    private static FunctionSeriesProvider createSmaSeries(List<Candle> candles, int period, String color) {
        BarAxis axis = BarAxis.of(candles, CANDLE_INTERVAL);
        long[] indices = new long[axis.size()];

        for (int row = 0; row < axis.size(); row++) {
            indices[row] = axis.indexAt(row);
        }

        return createLineSeries(
            "SMA(" + period + ")",
            color,
            indices,
            Sma.seriesOf(axis.bars(), period, Candle::getCloseAsDouble)
        );
    }

    /**
     * A line through {@code values}, one per index; a {@link Double#NaN} leaves a gap. The chart
     * addresses candles by their own index, not by their place in a list, so the function is keyed by it.
     */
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

    private static LevelDetectorWindowTracker createLevelDetector(double multiplier, ExtremeLocator baseLocator) {
        StatelessClusterLevelDetector levelDetector = StatelessClusterLevelDetector.createDefault(multiplier, baseLocator);

        return new LevelDetectorWindowTracker(
//            LinearLevelDetector.createSupport(
//                tradePeriodCandles, 0.003
//            )
            levelDetector
        );
    }

    private static void addLevelsToChart(
        PriceChart chart,
        String name,
        List<SnapshotLevelGroup> levelsSnapshots,
        String color,
        List<List<Level<Double>>> selectedLevels,
        String selectedColor
    ) {
        FunctionGroupSeriesProvider levelsProvider = new FunctionGroupSeriesProvider(name);
        FunctionGroupSeriesProvider selectedLevelsProvider = new FunctionGroupSeriesProvider(name + " Selected");

        Iterator<Map<String, Level<Double>>> iterator = selectedLevels.stream()
            .map(
                levels -> levels.stream().collect(
                    Collectors.toMap(Level::id, level -> level, (existing, replacement) -> existing)
                )
            )
            .iterator();

        List<SnapshotLevelGroup> unselectedSnapshots = new ArrayList<>();
        List<SnapshotLevelGroup> selectedSnapshots = new ArrayList<>();

        for (SnapshotLevelGroup snapshot : levelsSnapshots) {
            Map<String, Level<Double>> currentSelectedLevels = iterator.hasNext()
                ? iterator.next()
                : Collections.emptyMap();

            List<Level<Double>> snapshotSelectedLevels = new ArrayList<>();
            List<Level<Double>> snapshotUnselectedLevels = new ArrayList<>();

            for (Level<Double> level : snapshot.levels()) {
                if (currentSelectedLevels.containsKey(level.id())) {
                    snapshotSelectedLevels.add(level);
                } else {
                    snapshotUnselectedLevels.add(level);
                }
            }

            if (!snapshotUnselectedLevels.isEmpty()) {
                unselectedSnapshots.add(
                    new SnapshotLevelGroup(
                        snapshot.fromPoint(),
                        snapshot.toPoint(),
                        snapshotUnselectedLevels
                    )
                );
            }

            if (!snapshotSelectedLevels.isEmpty()) {
                selectedSnapshots.add(
                    new SnapshotLevelGroup(
                        snapshot.fromPoint(),
                        snapshot.toPoint(),
                        snapshotSelectedLevels
                    )
                );
            }
        }

        LevelTracer levelTracer = new LevelTracer(0.002);
        flushLevelsToSeriesProvider(levelTracer.trace(unselectedSnapshots), levelsProvider);
        flushLevelsToSeriesProvider(levelTracer.trace(selectedSnapshots), selectedLevelsProvider);

        levelsProvider.setColor(color);
        selectedLevelsProvider.setColor(selectedColor);
        chart.addSeriesProvider(levelsProvider);
        chart.addSeriesProvider(selectedLevelsProvider);
    }

    private static void flushLevelsToSeriesProvider(
        LevelTraceGroup levelTraceGroup,
        FunctionGroupSeriesProvider seriesProvider
    ) {
        for (LevelTrace levelTrace : levelTraceGroup.levelTraces()) {
            seriesProvider.addFunction(
                levelTrace.fromPoint().index(),
                levelTrace.toPoint().index(),
                levelTrace.function()
            );
        }
    }
}
