package com.siberalt.singularity.strategy.impl.quantity;

import com.siberalt.singularity.broker.contract.service.order.request.OrderDirection;

import java.util.Objects;

/** Allows explicit position entries and exits to be sized by the delegate. */
public final class PositionSignalQuantity implements TradeQuantity {
    private final TradeQuantity delegate;

    public PositionSignalQuantity(TradeQuantity delegate) {
        this.delegate = Objects.requireNonNull(delegate, "Требуется расчёт размера заявки");
    }

    @Override
    public long toTrade(TradeMoment moment, TradeCapacity capacity, OrderDirection direction) {
        return switch (moment.signal().type()) {
            case POSITION_ENTRY, POSITION_EXIT, POSITION_EXIT_ANY -> delegate.toTrade(moment, capacity, direction);
            default -> 0;
        };
    }
}
