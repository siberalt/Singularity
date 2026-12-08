package com.siberalt.singularity.strategy.impl.quantity;

import com.siberalt.singularity.broker.contract.service.order.request.OrderDirection;

/** После прохождения порога покупает на весь доступный остаток или продаёт весь лонг. */
public final class FullLongQuantity implements TradeQuantity {
    @Override
    public long toTrade(TradeMoment moment, TradeCapacity capacity, OrderDirection direction) {
        return switch (direction) {
            case BUY -> Math.max(0, capacity.affordableLots());
            case SELL -> Math.max(0, capacity.positionLots());
            case UNSPECIFIED -> 0;
        };
    }
}
