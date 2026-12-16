package com.siberalt.singularity.strategy.impl;

import com.siberalt.singularity.broker.contract.service.event.dispatcher.events.NewCandleEvent;
import com.siberalt.singularity.broker.contract.service.exception.AbstractException;
import com.siberalt.singularity.broker.contract.service.order.request.OrderType;
import com.siberalt.singularity.broker.shared.EventSubscriptionBrokerFacade;
import com.siberalt.singularity.entity.candle.Candle;
import com.siberalt.singularity.entity.candle.ReadCandleRepository;
import com.siberalt.singularity.event.subscription.Subscription;
import com.siberalt.singularity.strategy.impl.quantity.PositionSignalQuantity;
import com.siberalt.singularity.strategy.impl.quantity.TradeQuantity;
import com.siberalt.singularity.strategy.signal.Signal;
import com.siberalt.singularity.strategy.signal.SignalSource;
import com.siberalt.singularity.strategy.signal.SignalType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BasicTradeStrategyTest {

    @Mock
    private EventSubscriptionBrokerFacade broker;
    @Mock
    private SignalSource signalSource;
    @Mock
    private ReadCandleRepository candleRepository;
    @Mock
    private Subscription subscription;
    @Mock
    private NewCandleEvent event;

    private BasicTradeStrategy strategy;

    @BeforeEach
    void setUp() {
        strategy = new BasicTradeStrategy(
            broker,
            "instrumentId",
            "accountId",
            signalSource,
            candleRepository
        );
    }

    @Test
    void doesNotProcessCandleWithDifferentInstrumentId() {
        Candle candle = Candle.of(
            Instant.parse("2023-01-01T00:00:00Z"), 1L, 100L, 25
        );
        when(event.getInstrumentUid()).thenReturn("differentInstrumentId");

        strategy.handleNewCandle(event, subscription);

        verifyNoInteractions(candleRepository, signalSource, broker);
    }

    @Test
    void processesCandleAndExecutesBuyWhenSignalExceedsThreshold() throws AbstractException {
        Candle candle1 = Candle.of(
            Instant.parse("2023-01-01T00:00:00Z"), 2L, 100L, 25
        );
        when(event.getInstrumentUid()).thenReturn("instrumentId");
        when(event.getCandle()).thenReturn(candle1);
        when(candleRepository.findBeforeOrEqual(anyLong(), any(), anyLong())).thenReturn(List.of(candle1));
        when(signalSource.calculate(anyList())).thenReturn(new Signal(0.7, 1.0));
        when(broker.getMaxBuyQuantity("accountId", "instrumentId", OrderType.BEST_PRICE))
            .thenReturn(100L);

        strategy.setBuyThreshold(0.6);
        strategy.setStep(1);
        strategy.handleNewCandle(event, subscription);

        verify(broker).buyBestPrice("accountId", "instrumentId",70);
    }

    @Test
    void processesCandleAndExecutesSellWhenSignalFallsBelowThreshold() throws AbstractException {
        Candle candle1 = Candle.of(
            Instant.parse("2023-01-01T00:00:00Z"), 2L, 100L, 25
        );
        when(event.getInstrumentUid()).thenReturn("instrumentId");
        when(event.getCandle()).thenReturn(candle1);
        when(candleRepository.findBeforeOrEqual(anyLong(), any(), anyLong())).thenReturn(List.of(candle1));
        when(signalSource.calculate(anyList())).thenReturn(new Signal(-0.6, 1.0));
        when(broker.getPositionSize("accountId", "instrumentId")).thenReturn(100L);

        strategy.setSellThreshold(-0.5);
        strategy.setStep(1);
        strategy.handleNewCandle(event, subscription);

        verify(broker).sellBestPrice("accountId", "instrumentId", 60L);
    }

    @Test
    void doesNotExecuteTradeWhenSignalIsWithinThresholds() {
        NewCandleEvent event1 = new NewCandleEvent(
            "instrumentId",
            Candle.of(Instant.parse("2023-01-01T00:00:00Z"), 2L, 100L, 25)
        );
        NewCandleEvent event2 = new NewCandleEvent(
            "instrumentId",
            Candle.of(Instant.parse("2023-01-01T00:01:00Z"), 2L, 100L, 26)
        );
        when(signalSource.calculate(anyList())).thenReturn(new Signal(0.0, 1.0));

        strategy.setBuyThreshold(0.6);
        strategy.setSellThreshold(-0.5);
        strategy.setStep(1);
        strategy.handleNewCandle(event1, subscription);
        strategy.handleNewCandle(event2, subscription);

        verifyNoInteractions(broker);
    }

    @Test
    void ignoresUpsideOfEitherSignBeforeSizing() {
        Candle candle = Candle.of(Instant.parse("2023-01-01T00:00:00Z"), 2L, 100L, 25);
        NewCandleEvent tick = new NewCandleEvent("instrumentId", candle);
        when(candleRepository.findBeforeOrEqual(anyLong(), any(), anyLong())).thenReturn(List.of(candle));
        when(signalSource.calculate(anyList())).thenReturn(
            new Signal(-1, 1).withType(SignalType.UPSIDE), new Signal(1, 1).withType(SignalType.UPSIDE));
        strategy.setStep(1).setTradeQuantity((moment, capacity, direction) -> {
            throw new AssertionError("UPSIDE дошёл до расчёта лотов");
        });

        strategy.handleNewCandle(tick, subscription);
        strategy.handleNewCandle(tick, subscription);
        verifyNoInteractions(broker);
    }

    @Test
    void ignoresUpsideAndDoesNotBuyToCloseAnAbsentShort() throws AbstractException {
        Candle candle = Candle.of(Instant.parse("2023-01-01T00:00:00Z"), 2L, 100L, 25);
        when(event.getInstrumentUid()).thenReturn("instrumentId");
        when(event.getCandle()).thenReturn(candle);
        when(candleRepository.findBeforeOrEqual(anyLong(), any(), anyLong())).thenReturn(List.of(candle));
        when(signalSource.calculate(anyList()))
            .thenReturn(new Signal(1, 1).withType(SignalType.UPSIDE),
                new Signal(1, 1).withType(SignalType.POSITION_EXIT));
        strategy.setStep(1);

        strategy.handleNewCandle(event, subscription);
        verifyNoInteractions(broker);

        when(broker.getMaxBuyQuantity("accountId", "instrumentId", OrderType.BEST_PRICE)).thenReturn(100L);
        strategy.handleNewCandle(event, subscription);
        verify(broker, never()).buyBestPrice(any(), any(), anyLong());
    }

    @Test
    void capsTypedExitsEvenWithACustomQuantity() throws AbstractException {
        Candle candle = Candle.of(Instant.parse("2023-01-01T00:00:00Z"), 2L, 100L, 25);
        NewCandleEvent tick = new NewCandleEvent("instrumentId", candle);
        when(candleRepository.findBeforeOrEqual(anyLong(), any(), anyLong())).thenReturn(List.of(candle));
        when(signalSource.calculate(anyList())).thenReturn(
            Signal.SHORT_EXIT, Signal.SHORT_EXIT, new Signal(-1, 1).withType(SignalType.POSITION_EXIT));
        when(broker.getPositionSize("accountId", "instrumentId")).thenReturn(12L, -8L, 12L);
        strategy.setStep(1).setTradeQuantity((moment, capacity, direction) -> 100);

        strategy.handleNewCandle(tick, subscription);
        verify(broker, never()).buyBestPrice(any(), any(), anyLong());
        strategy.handleNewCandle(tick, subscription);
        strategy.handleNewCandle(tick, subscription);

        verify(broker).buyBestPrice("accountId", "instrumentId", 8L);
        verify(broker).sellBestPrice("accountId", "instrumentId", 12L);
        verify(broker, times(1)).buyBestPrice(any(), any(), anyLong());
        verify(broker, times(1)).sellBestPrice(any(), any(), anyLong());
    }

    @Test
    void closesEitherBrokerPositionThroughTheTypedQuantityFilter() throws AbstractException {
        Candle candle = Candle.of(Instant.parse("2023-01-01T00:00:00Z"), 2L, 100L, 25);
        when(event.getInstrumentUid()).thenReturn("instrumentId");
        when(event.getCandle()).thenReturn(candle);
        when(candleRepository.findBeforeOrEqual(anyLong(), any(), anyLong())).thenReturn(List.of(candle));
        when(signalSource.calculate(anyList()))
            .thenReturn(new Signal(1, 1).withType(SignalType.POSITION_EXIT_ANY));
        when(broker.getPositionSize("accountId", "instrumentId")).thenReturn(12L, -8L, 0L);
        when(broker.getMaxBuyQuantity("accountId", "instrumentId", OrderType.BEST_PRICE)).thenReturn(100L);
        strategy.setStep(1).setTradeQuantity(new PositionSignalQuantity(TradeQuantity.defaultSizing()));

        strategy.handleNewCandle(event, subscription);
        strategy.handleNewCandle(event, subscription);
        strategy.handleNewCandle(event, subscription);

        var orders = inOrder(broker);
        orders.verify(broker).sellBestPrice("accountId", "instrumentId", 12L);
        orders.verify(broker).buyBestPrice("accountId", "instrumentId", 8L);
        verify(broker, times(1)).sellBestPrice(any(), any(), anyLong());
        verify(broker, times(1)).buyBestPrice(any(), any(), anyLong());
    }

    /**
     * Тип сигнала стратегию не касается: порог спрашивается у любого сигнала, в том числе у
     * типизированного. Слабая уверенность это шум, и тип её таковой быть не перестаёт - а если позицию
     * действительно надо закрыть, силу выражает система сигналов, а не обход порога в стратегии.
     */
    @Test
    void asksTheThresholdOfATypedSignalToo() throws AbstractException {
        Candle candle = Candle.of(Instant.parse("2023-01-01T00:00:00Z"), 2L, 100L, 25);

        when(event.getInstrumentUid()).thenReturn("instrumentId");
        when(event.getCandle()).thenReturn(candle);
        when(candleRepository.findBeforeOrEqual(anyLong(), any(), anyLong())).thenReturn(List.of(candle));
        when(signalSource.calculate(anyList()))
            .thenReturn(new Signal(0.3, 1.0).withType(SignalType.POSITION_ENTRY));

        strategy.setBuyThreshold(0.6);
        strategy.setStep(1);
        strategy.handleNewCandle(event, subscription);

        verify(broker, never()).buyBestPrice(any(), any(), anyLong());
    }
}
