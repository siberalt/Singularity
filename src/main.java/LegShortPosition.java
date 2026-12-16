import com.siberalt.singularity.broker.contract.service.order.request.OrderDirection;
import com.siberalt.singularity.strategy.impl.quantity.TradeCapacity;
import com.siberalt.singularity.strategy.impl.quantity.TradeMoment;
import com.siberalt.singularity.strategy.impl.quantity.TradeQuantity;
import com.siberalt.singularity.strategy.signal.Signal;

/** Размер позиции на спуске. Размер обычных сделок задаёт делегат. */
final class LegShortPosition implements TradeQuantity {
    private final TradeQuantity delegate;
    private final double fraction;

    LegShortPosition(TradeQuantity delegate, double fraction) {
        this.delegate = delegate;
        this.fraction = fraction;
    }

    @Override
    public long toTrade(TradeMoment moment, TradeCapacity capacity, OrderDirection direction) {
        return switch (moment.signal()) {
            case Signal signal when Signal.SHORT_ENTRY.equals(signal) -> {
                long shortLots = (long) (Math.max(0, capacity.totalLots()) * fraction);
                yield Math.max(0, capacity.positionLots() + shortLots);
            }
            case Signal signal when Signal.SHORT_EXIT.equals(signal) -> Math.max(0, -capacity.positionLots());
            case null, default -> delegate.toTrade(moment, capacity, direction);
        };
    }
}
