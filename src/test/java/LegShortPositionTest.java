import com.siberalt.singularity.strategy.impl.quantity.TradeCapacity;
import com.siberalt.singularity.strategy.impl.quantity.TradeMoment;
import com.siberalt.singularity.strategy.signal.Signal;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LegShortPositionTest {
    @Test
    void sizesEachTransitionFromTheCurrentPositionAndCapacity() {
        var quantity = new LegShortPosition((trade, capacity, direction) -> 12, 0.5);
        var moment = new TradeMoment(7, Instant.EPOCH, Signal.SHORT_ENTRY);
        assertEquals(180, quantity.toSell(moment, TradeCapacity.of(60, 100)));
        assertEquals(25, quantity.toSell(moment, TradeCapacity.of(50, 0)));

        var coverMoment = new TradeMoment(7, Instant.EPOCH, Signal.SHORT_EXIT);
        assertEquals(80, quantity.toBuy(coverMoment, TradeCapacity.of(235, -80)));
        assertEquals(0, quantity.toBuy(coverMoment, TradeCapacity.of(155, 0)));

        Signal buy = new Signal(1, 1);
        assertEquals(12, quantity.toBuy(new TradeMoment(7, Instant.EPOCH, buy), TradeCapacity.of(155, 0)));
    }
}
