package com.siberalt.singularity.broker.impl.mock;

import com.siberalt.singularity.broker.contract.service.exception.AbstractException;
import com.siberalt.singularity.broker.contract.service.exception.ErrorCode;
import com.siberalt.singularity.broker.contract.service.exception.UnimplementedException;
import com.siberalt.singularity.broker.contract.service.order.request.OrderType;
import com.siberalt.singularity.broker.impl.mock.factory.AccountSettlementFactory;
import com.siberalt.singularity.broker.impl.mock.factory.MockServicesFactory;
import com.siberalt.singularity.broker.contract.value.quotation.Quotation;
import com.siberalt.singularity.entity.candle.Candle;
import com.siberalt.singularity.entity.candle.ReadCandleRepository;
import com.siberalt.singularity.entity.instrument.ReadInstrumentRepository;
import com.siberalt.singularity.entity.operation.OperationRepository;
import com.siberalt.singularity.entity.order.OrderRepository;
import com.siberalt.singularity.strategy.context.Clock;
import org.junit.jupiter.api.Test;

import java.time.Duration;


/**
 * The order service as the plain {@link MockBroker} builds it, whose clock does not advance: an
 * order the market is not ready for is refused instead of parked. Everything else is expected to
 * behave exactly as it does for {@link EventMockBroker}, which is what makes running the same suite
 * against both worth doing.
 */
public class MockBrokerOrderServiceTest extends AbstractMockOrderServiceTest {
    @Override
    MockBroker createBroker(
        ReadCandleRepository candleStorage,
        com.siberalt.singularity.entity.instrument.InstrumentIdResolver instrumentIds,
        ReadInstrumentRepository instrumentStorage,
        OrderRepository orderRepository,
        OperationRepository operationRepository,
        Clock clock,
        AccountSettlementFactory settlementFactory
    ) {
        return new MockBroker(candleStorage, instrumentIds, instrumentStorage, orderRepository, operationRepository, clock,
            MockBroker.DEFAULT_COMMISSION_RATIO, MockBroker.DEFAULT_ID, new MockServicesFactory(), settlementFactory);
    }

    @Test
    public void testBuyLimitRefusedWhenMarketIsNotReady() throws AbstractException {
        Candle validCandle = createCandle(
            currentTime, 10, 15, 5, 10, 100
        );

        addMoney(validCandle.open().multiply(100));

        assertBuyRefused(validCandle, 10, Quotation.of(9));
    }

    @Test
    public void testSellLimitRefusedWhenMarketIsNotReady() throws AbstractException {
        Candle validCandle = createCandle(
            currentTime, 10, 15, 5, 10, 100
        );

        addInstruments(80);

        assertSellRefused(validCandle, 10, Quotation.of(11));
    }

    /**
     * Latency needs a clock that moves, and this broker has none. Filling the order anyway would
     * quietly hand back a price it could not have reached, so configuring one is refused instead.
     */
    @Test
    public void testLatencyIsRefusedByABrokerWhereTimeDoesNotPass() throws AbstractException {
        Candle validCandle = createCandle(
            currentTime, 10, 15, 5, 10, 100
        );

        orderService.setExecutionLatency(Duration.ofMinutes(5));
        addMoney(Quotation.of(100000));

        assertThrowsWithErrorCode(
            UnimplementedException.class,
            ErrorCode.UNIMPLEMENTED,
            () -> postBuy(validCandle, OrderType.MARKET, 10, null)
        );
    }
}
