package com.siberalt.singularity.broker.impl.mock;

import com.siberalt.singularity.broker.contract.execution.EventSubscriptionBroker;
import com.siberalt.singularity.broker.contract.simulation.SimulationBroker;
import com.siberalt.singularity.broker.contract.service.order.CommissionTransactionSpecProvider;
import com.siberalt.singularity.broker.contract.service.order.commission.CommissionPolicy;
import com.siberalt.singularity.broker.contract.service.margin.FundingPolicy;
import com.siberalt.singularity.broker.impl.mock.factory.DefaultEventOrderServiceFactory;
import com.siberalt.singularity.broker.impl.mock.factory.AccountSettlementFactory;
import com.siberalt.singularity.broker.impl.mock.factory.MockServicesFactory;
import com.siberalt.singularity.entity.candle.ReadCandleRepository;
import com.siberalt.singularity.entity.instrument.InstrumentIdResolver;
import com.siberalt.singularity.entity.instrument.Instrument;
import com.siberalt.singularity.entity.instrument.ReadInstrumentRepository;
import com.siberalt.singularity.entity.operation.OperationRepository;
import com.siberalt.singularity.entity.order.OrderRepository;
import com.siberalt.singularity.simulation.SimulationUnit;
import com.siberalt.singularity.strategy.context.Clock;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

public class EventMockBroker extends MockBroker implements EventSubscriptionBroker, SimulationBroker {
    /**
     * One bar, so an order placed in reaction to a bar cannot trade inside that bar.
     * <p>
     * Zero is what {@link MockOrderService} defaults to, and it has to: a broker that does not
     * advance time cannot honour a delay. This one always advances time, and there zero is not a
     * convenience but a look-ahead - a strategy reads a bar to its close, decides, and fills at
     * that same bar's open, at a price that came before everything it just looked at. On minute
     * data of TMOS that alone turned a strategy losing half its capital into one apparently
     * doubling it, which is not a small distortion but the whole of the result.
     * <p>
     * A minute because that is the bar this project stores. Coarser data needs a coarser delay -
     * the delay has to clear the bar the decision was made on, whatever that bar is - so raise it
     * with {@link Builder#setExecutionLatency} when the candles are not minutes.
     */
    public static final Duration DEFAULT_EXECUTION_LATENCY = Duration.ofMinutes(1);

    private final NewCandleSubscriptionManager subscriptionManager;
    private final ScheduledAccountSettlement scheduledSettlement;

    public EventMockBroker(
        ReadCandleRepository candleRepository,
        InstrumentIdResolver instrumentIds,
        ReadInstrumentRepository instrumentRepository,
        OrderRepository orderRepository,
        OperationRepository operationRepository,
        Clock clock
    ) {
        this(
            candleRepository,
            instrumentIds,
            instrumentRepository,
            orderRepository,
            operationRepository,
            clock,
            MockBroker.DEFAULT_COMMISSION_RATIO,
            MockBroker.DEFAULT_ID
        );
    }

    public EventMockBroker(
        ReadCandleRepository candleRepository,
        InstrumentIdResolver instrumentIds,
        ReadInstrumentRepository instrumentRepository,
        OrderRepository orderRepository,
        OperationRepository operationRepository,
        Clock clock,
        Duration executionLatency
    ) {
        this(
            candleRepository,
            instrumentIds,
            instrumentRepository,
            orderRepository,
            operationRepository,
            clock,
            MockBroker.DEFAULT_COMMISSION_RATIO,
            MockBroker.DEFAULT_ID,
            new DefaultEventOrderServiceFactory(),
            executionLatency
        );
    }

    public EventMockBroker(
        ReadCandleRepository candleRepository,
        InstrumentIdResolver instrumentIds,
        ReadInstrumentRepository instrumentRepository,
        OrderRepository orderRepository,
        OperationRepository operationRepository,
        Clock clock,
        double commissionRatio,
        String id
    ) {
        this(
            candleRepository,
            instrumentIds,
            instrumentRepository,
            orderRepository,
            operationRepository,
            clock,
            commissionRatio,
            id,
            new DefaultEventOrderServiceFactory(),
            DEFAULT_EXECUTION_LATENCY
        );
    }

    /**
     * Lets the caller plug in its own {@link DefaultEventOrderServiceFactory} - e.g. one built with
     * custom commission/order transaction spec providers - instead of the defaulted one the other
     * constructors use. Kept specific to {@link DefaultEventOrderServiceFactory} (rather than accepting
     * any {@link com.siberalt.singularity.broker.impl.mock.factory.OrderServiceFactory}) because
     * {@link #getPendingOrderHandler()} relies on that factory's pending-order handler.
     */
    public EventMockBroker(
        ReadCandleRepository candleRepository,
        InstrumentIdResolver instrumentIds,
        ReadInstrumentRepository instrumentRepository,
        OrderRepository orderRepository,
        OperationRepository operationRepository,
        Clock clock,
        double commissionRatio,
        String id,
        DefaultEventOrderServiceFactory orderServiceFactory,
        Duration executionLatency
    ) {
        this(candleRepository, instrumentIds, instrumentRepository, orderRepository, operationRepository, clock,
            commissionRatio, id, orderServiceFactory, executionLatency, null);
    }

    private EventMockBroker(
        ReadCandleRepository candleRepository,
        InstrumentIdResolver instrumentIds,
        ReadInstrumentRepository instrumentRepository,
        OrderRepository orderRepository,
        OperationRepository operationRepository,
        Clock clock,
        double commissionRatio,
        String id,
        DefaultEventOrderServiceFactory orderServiceFactory,
        Duration executionLatency,
        AccountSettlementFactory settlementFactory
    ) {
        super(
            candleRepository,
            instrumentIds,
            instrumentRepository,
            orderRepository,
            operationRepository,
            clock,
            commissionRatio,
            id,
            new MockServicesFactory().orderServiceFactory(orderServiceFactory),
            settlementFactory
        );
        orderService.setExecutionLatency(executionLatency);
        AccountSettlement settlement = orderService.getAccountSettlement();
        scheduledSettlement = settlement == null ? null : new ScheduledAccountSettlement(getUserService(), settlement);
        // Resolved when the simulation starts, not here - instruments are often registered after
        // the broker is built.
        this.subscriptionManager = new NewCandleSubscriptionManager(
            candleRepository,
            instrumentIds,
            () -> instrumentRepository.getAll(id)
                .stream()
                .map(Instrument::getUid)
                .collect(Collectors.toSet())
        );
    }

    /**
     * The order service's pending-order handler, which is also the simulation unit that fills
     * limit orders when their market event comes due - register it with the {@code EventSimulator}
     * alongside {@link #getSubscriptionManager()}. Always a
     * {@link SimulatedPendingOrderHandler}: every constructor routes through
     * {@link DefaultEventOrderServiceFactory}, which builds exactly that.
     */
    public SimulatedPendingOrderHandler getPendingOrderHandler() {
        return (SimulatedPendingOrderHandler) orderService.getPendingOrderHandler();
    }

    @Override
    public NewCandleSubscriptionManager getSubscriptionManager() {
        return subscriptionManager;
    }

    /**
     * The candle feed and the handler that fills parked orders - both only move when the simulated
     * clock does.
     */
    @Override
    public Collection<SimulationUnit> getSimulationUnits() {
        if (scheduledSettlement != null) {
            return List.of(scheduledSettlement, getPendingOrderHandler(), subscriptionManager);
        }
        return List.of(getPendingOrderHandler(), subscriptionManager);
    }

    public static Builder builder(
        ReadCandleRepository candleRepository,
        InstrumentIdResolver instrumentIds,
        ReadInstrumentRepository instrumentRepository,
        OrderRepository orderRepository,
        OperationRepository operationRepository,
        Clock clock
    ) {
        return new Builder(
            candleRepository,
            instrumentIds,
            instrumentRepository,
            orderRepository,
            operationRepository,
            clock
        );
    }

    public static class Builder {
        protected String id = EventMockBroker.DEFAULT_ID;
        protected double commissionRatio = DEFAULT_COMMISSION_RATIO;
        protected DefaultEventOrderServiceFactory orderServiceFactory = new DefaultEventOrderServiceFactory();
        protected Duration executionLatency = DEFAULT_EXECUTION_LATENCY;
        private AccountSettlementFactory settlementFactory;
        protected final ReadCandleRepository candleRepository;
        protected final InstrumentIdResolver instrumentIds;
        protected final ReadInstrumentRepository instrumentRepository;
        protected final OrderRepository orderRepository;
        protected final OperationRepository operationRepository;
        protected final Clock clock;

        public Builder(
            ReadCandleRepository candleRepository,
            InstrumentIdResolver instrumentIds,
            ReadInstrumentRepository instrumentRepository,
            OrderRepository orderRepository,
            OperationRepository operationRepository,
            Clock clock
        ) {
            this.candleRepository = candleRepository;
            this.instrumentIds = instrumentIds;
            this.instrumentRepository = instrumentRepository;
            this.orderRepository = orderRepository;
            this.operationRepository = operationRepository;
            this.clock = clock;
        }

        public Builder setId(String id) {
            this.id = id;
            return this;
        }

        public Builder setCommissionRatio(double commissionRatio) {
            this.commissionRatio = commissionRatio;
            return this;
        }

        /**
         * The tariff, as a {@link CommissionPolicy} rather than one ratio - per-side rates, a floor per
         * fill, anything a broker actually charges.
         * <p>
         * Set this and {@link #setCommissionRatio} no longer has any effect: the policy replaces the whole
         * calculation rather than feeding it a number.
         */
        public Builder setCommissionPolicy(CommissionPolicy policy) {
            this.orderServiceFactory = new DefaultEventOrderServiceFactory(
                new CommissionTransactionSpecProvider(policy), null);

            return this;
        }

        public Builder setOrderServiceFactory(DefaultEventOrderServiceFactory orderServiceFactory) {
            this.orderServiceFactory = orderServiceFactory;
            return this;
        }

        public Builder setAccountSettlement(AccountSettlement settlement) {
            return setAccountSettlementFactory((operations, instruments, orders) -> settlement);
        }

        public Builder setAccountSettlementFactory(AccountSettlementFactory settlementFactory) {
            this.settlementFactory = settlementFactory;
            return this;
        }

        public Builder setMarginSettlement(FundingPolicy moneyFunding, FundingPolicy stockFunding, boolean callsMargin) {
            return setAccountSettlementFactory(MarginSettlement.factory(moneyFunding, stockFunding, callsMargin));
        }

        /**
         * How long an order takes to reach the market, one bar by default. Lower it only for a
         * test that needs a fill it can read straight off the response; a run that lowers it is
         * letting its strategy trade on a bar it has already read to the end.
         */
        public Builder setExecutionLatency(Duration executionLatency) {
            this.executionLatency = executionLatency;
            return this;
        }

        public EventMockBroker build() {
            return new EventMockBroker(
                candleRepository,
                instrumentIds,
                instrumentRepository,
                orderRepository,
                operationRepository,
                clock,
                commissionRatio,
                id,
                orderServiceFactory,
                executionLatency,
                settlementFactory
            );
        }
    }
}
