package com.siberalt.singularity.strategy.impl;

import com.siberalt.singularity.broker.contract.execution.EventSubscriptionBroker;
import com.siberalt.singularity.broker.contract.service.event.dispatcher.events.NewCandleEvent;
import com.siberalt.singularity.broker.contract.service.event.dispatcher.subscriptions.NewCandleSubscriptionSpec;
import com.siberalt.singularity.broker.contract.service.exception.AbstractException;
import com.siberalt.singularity.broker.contract.service.order.request.OrderType;
import com.siberalt.singularity.broker.shared.EventSubscriptionBrokerFacade;
import com.siberalt.singularity.entity.candle.Candle;
import com.siberalt.singularity.entity.candle.ReadCandleRepository;
import com.siberalt.singularity.event.subscription.Subscription;
import com.siberalt.singularity.event.subscription.SubscriptionSpec;
import com.siberalt.singularity.strategy.Strategy;
import com.siberalt.singularity.strategy.impl.quantity.TradeCapacity;
import com.siberalt.singularity.strategy.impl.quantity.TradeMoment;
import com.siberalt.singularity.strategy.impl.quantity.TradeQuantity;
import com.siberalt.singularity.strategy.observer.Observer;
import com.siberalt.singularity.strategy.signal.SignalSource;
import com.siberalt.singularity.strategy.signal.SignalType;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public class BasicTradeStrategy implements Strategy {
    private final EventSubscriptionBrokerFacade broker;
    private final String instrumentId;
    private final String accountId;
    private final SignalSource signalSource;
    private final ReadCandleRepository candleRepository;
    private long lookbackCandles = 24 * 60;
    private double buyThreshold = 0.7; // Example threshold for trading decision
    private double sellThreshold = -0.5; // Example threshold for trading decision
    private boolean isInitialized = false;
    private int step = 5; // Process every 'step' candles
    private List<Candle> lastCandles;
    private Subscription subscription;
    private TradeQuantity tradeQuantity = TradeQuantity.defaultSizing();

    public BasicTradeStrategy(
        EventSubscriptionBrokerFacade broker,
        String instrumentId,
        String accountId,
        SignalSource signalSource,
        ReadCandleRepository candleRepository
    ) {
        this.broker = broker;
        this.instrumentId = instrumentId;
        this.accountId = accountId;
        this.signalSource = signalSource;
        this.candleRepository = candleRepository;
    }

    public BasicTradeStrategy(
        EventSubscriptionBroker broker,
        String instrumentId,
        String accountId,
        SignalSource signalSource,
        ReadCandleRepository candleRepository
    ) {
        this.broker = EventSubscriptionBrokerFacade.of(broker);
        this.instrumentId = instrumentId;
        this.accountId = accountId;
        this.signalSource = signalSource;
        this.candleRepository = candleRepository;
    }

    public BasicTradeStrategy setLookbackCandles(long lookbackCandles) {
        this.lookbackCandles = lookbackCandles;
        return this;
    }

    public BasicTradeStrategy setBuyThreshold(double buyThreshold) {
        this.buyThreshold = buyThreshold;
        return this;
    }

    public BasicTradeStrategy setSellThreshold(double sellThreshold) {
        this.sellThreshold = sellThreshold;
        return this;
    }

    public BasicTradeStrategy setStep(int step) {
        this.step = step;
        return this;
    }

    /**
     * How much to ask for once the signal says to trade. As much as the account allows by default;
     * wrap it in an {@link com.siberalt.singularity.strategy.impl.quantity.AdvCappedQuantity} to
     * hold orders down to a share of what the instrument actually trades, or replace it with a
     * {@link com.siberalt.singularity.strategy.impl.quantity.TargetPositionQuantity} to have a
     * lasting signal ask for a position rather than for another purchase every bar.
     */
    public BasicTradeStrategy setTradeQuantity(TradeQuantity tradeQuantity) {
        this.tradeQuantity = Objects.requireNonNull(tradeQuantity, "Требуется расчёт размера заявки");
        return this;
    }

    @Override
    public void run(Observer observer) {
        SubscriptionSpec<NewCandleEvent> subscriptionSpec = new NewCandleSubscriptionSpec(Set.of(instrumentId));
        subscription = broker.subscribe(subscriptionSpec, this::handleNewCandle);
    }

    @Override
    public void stop() {
        if (subscription != null && subscription.isActive()) {
            subscription.stop();
        }
    }

    /**
     * What the account could do with the instrument right now: what the rest of its money would
     * buy, and what it already holds. Both are read whichever way the decision goes, because a
     * sizing that thinks in positions needs the pair - what the account is worth is what a target
     * is a share of.
     * <p>
     * Held is what is free to trade, not what is owned: lots reserved for a sell that has not
     * finished cannot be sold again. Under a liquidity limit an order can stay working for a good
     * while, so a buy decided while a sell is still out sees a smaller position than the account
     * really has, and asks for more than it needs to.
     */
    protected TradeCapacity capacity() throws AbstractException {
        return TradeCapacity.of(
            broker.getMaxBuyQuantity(accountId, instrumentId, OrderType.BEST_PRICE),
            broker.getPositionSize(accountId, instrumentId)
        );
    }

    public void handleNewCandle(NewCandleEvent event, Subscription subscription) {
        // Matched by what the broker calls the instrument, which is what this strategy trades it by;
        // history is then read by the id the candle itself carries.
        if (!instrumentId.equals(event.getInstrumentUid())) {
            return;
        }

        if (!isInitialized) {
            // Initial setup if needed
            isInitialized = true;
            lastCandles = new ArrayList<>(
                candleRepository.findBeforeOrEqual(
                    event.getCandle().instrumentId(),
                    event.getCandle().getTime(),
                    lookbackCandles
                )
            );
        } else {
            lastCandles.add(event.getCandle());
        }

        if (!lastCandles.isEmpty() && lastCandles.size() % step == 0) {
            var signal = signalSource.calculate(lastCandles);
            lastCandles.clear();

            if (signal.type() == SignalType.NONE || signal.type() == SignalType.UPSIDE) {
                return;
            }

            TradeMoment moment = new TradeMoment(
                event.getCandle().instrumentId(),
                event.getCandle().getTime(),
                signal
            );

            try {
                if (signal.confidence() >= buyThreshold) {
                    long quantityToBuy = tradeQuantity.toBuy(moment, capacity());

                    if (quantityToBuy > 0) {
                        broker.buyBestPrice(accountId, instrumentId, quantityToBuy);
                    }
                } else if (signal.confidence() <= sellThreshold) {
                    long quantityToSell = tradeQuantity.toSell(moment, capacity());

                    if (quantityToSell > 0) {
                        broker.sellBestPrice(accountId, instrumentId, quantityToSell);
                    }
                }
            } catch (AbstractException e) {
                throw new RuntimeException(e);
            }
        }
    }
}
