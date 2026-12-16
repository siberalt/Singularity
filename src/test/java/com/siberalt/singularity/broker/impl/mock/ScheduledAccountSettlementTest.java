package com.siberalt.singularity.broker.impl.mock;

import com.siberalt.singularity.broker.contract.service.user.AccessLevel;
import com.siberalt.singularity.broker.contract.service.user.AccountType;
import com.siberalt.singularity.simulation.EventObserver;
import com.siberalt.singularity.simulation.time.SimpleSimulationClock;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ScheduledAccountSettlementTest {
    @Test
    void settlesTheAccountsOpenAtEachTick() throws Exception {
        var clock = new SimpleSimulationClock();
        Instant start = Instant.parse("2021-10-11T12:00:00Z");
        Instant midnight = Instant.parse("2021-10-12T00:00:00Z");
        Instant end = midnight.plusSeconds(3600);
        clock.syncCurrentTime(start);
        var users = new MockUserService(clock);
        var first = users.openAccount("first", AccountType.ORDINARY, AccessLevel.FULL_ACCESS);
        var calls = new ArrayList<String>();
        var unit = new ScheduledAccountSettlement(users, (account, now, trigger) -> {
            calls.add(account.getId() + ":" + account.getCurrencyIso());
            return new SettlementResult(List.of(), List.of(),
                now.isBefore(midnight) ? Optional.of(midnight) : Optional.empty());
        });
        unit.applyClock(clock);
        unit.observeEventsBy(new EventObserver());
        unit.init(start, end);
        unit.tick();
        assertEquals(List.of(first.getId() + ":RUB"), calls);

        clock.syncCurrentTime(start.plusSeconds(60));
        calls.clear();
        unit.tick();
        assertEquals(List.of(first.getId() + ":RUB"), calls);

        var second = users.openAccount("second", AccountType.ORDINARY, AccessLevel.FULL_ACCESS, "USD");
        clock.syncCurrentTime(midnight);
        calls.clear();
        unit.tick();
        assertEquals(List.of(first.getId() + ":RUB", second.getId() + ":USD").stream().sorted().toList(),
            calls.stream().sorted().toList());

        users.closeAccount(first.getId());
        clock.syncCurrentTime(end);
        calls.clear();
        unit.tick();
        assertEquals(List.of(second.getId() + ":USD"), calls);
    }
}
