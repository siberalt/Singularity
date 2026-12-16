package com.siberalt.singularity.broker.impl.mock;

import com.siberalt.singularity.broker.contract.service.exception.AbstractException;
import com.siberalt.singularity.broker.contract.service.user.AccountStatus;
import com.siberalt.singularity.broker.contract.service.user.GetAccountsRequest;
import com.siberalt.singularity.broker.contract.service.user.UserService;
import com.siberalt.singularity.simulation.*;
import com.siberalt.singularity.strategy.context.Clock;

import java.time.Instant;
import java.util.Objects;

/** Проводит расчёт для счетов брокера по расписанию и на конец окна симуляции. */
final class ScheduledAccountSettlement implements EventInvoker, TimeDependentUnit, Initializable {
    private final UserService users;
    private final AccountSettlement settlement;
    private Clock clock;
    private EventObserver observer;
    private Event wakeup;
    private Instant end;

    ScheduledAccountSettlement(UserService users, AccountSettlement settlement) {
        this.users = Objects.requireNonNull(users);
        this.settlement = Objects.requireNonNull(settlement);
    }

    @Override public void applyClock(Clock clock) { this.clock = clock; }
    @Override public void observeEventsBy(EventObserver observer) { this.observer = observer; }

    @Override
    public void init(Instant start, Instant end) {
        this.end = end;
        this.wakeup = null;
    }

    @Override
    public void tick() {
        Instant now = clock.currentTime();
        boolean finished = now.equals(end);
        Instant next = end;
        try {
            for (var account : users.getAccounts(new GetAccountsRequest()).getAccounts()) {
                if (account.getStatus() == AccountStatus.OPEN) {
                    SettlementResult result = settlement.settle(account, now,
                        finished ? AccountSettlement.Trigger.WINDOW_END : AccountSettlement.Trigger.TICK);
                    if (!finished && result.next().isPresent()) {
                        Instant requested = result.next().orElseThrow();
                        if (requested.toEpochMilli() <= now.toEpochMilli()) {
                            throw new IllegalStateException("Следующий расчёт должен продвигать часы симуляции");
                        }
                        if (requested.isBefore(next)) next = requested;
                    }
                }
            }
        } catch (AbstractException e) {
            throw new IllegalStateException("Ошибка расчёта по счёту", e);
        }
        if (finished || wakeup != null && wakeup.getTimePoint().equals(next)) {
            return;
        }
        if (wakeup != null && wakeup.getTimePoint().isAfter(now)) {
            observer.cancelEvent(wakeup);
        }
        wakeup = Event.create(next, this);
        observer.scheduleEvent(wakeup);
    }
}
