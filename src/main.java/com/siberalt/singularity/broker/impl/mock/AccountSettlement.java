package com.siberalt.singularity.broker.impl.mock;

import com.siberalt.singularity.broker.contract.service.exception.AbstractException;
import com.siberalt.singularity.broker.contract.service.user.Account;

import java.time.Instant;

@FunctionalInterface
public interface AccountSettlement {
    enum Trigger {
        TICK, WINDOW_END, BEFORE_ORDER, BEFORE_FILL
    }

    /** Реализация ведёт собственное состояние начислений. */
    SettlementResult settle(Account account, Instant now, Trigger trigger) throws AbstractException;
}
