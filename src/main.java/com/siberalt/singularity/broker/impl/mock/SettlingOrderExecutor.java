package com.siberalt.singularity.broker.impl.mock;

import com.siberalt.singularity.broker.contract.service.exception.AbstractException;
import com.siberalt.singularity.broker.contract.value.quotation.Quotation;
import com.siberalt.singularity.entity.order.Order;
import com.siberalt.singularity.strategy.context.Clock;

/** Начисляет финансирование до изменения позиции при каждом исполнении. */
public final class SettlingOrderExecutor implements OrderExecutor {
    private final OrderExecutor delegate;
    private final MockUserService users;
    private final Clock clock;
    private AccountSettlement settlement;

    public SettlingOrderExecutor(OrderExecutor delegate, MockUserService users, Clock clock) {
        this.delegate = delegate;
        this.users = users;
        this.clock = clock;
    }

    void setAccountSettlement(AccountSettlement settlement) {
        this.settlement = settlement;
    }

    AccountSettlement getAccountSettlement() {
        return settlement;
    }

    void settle(Order order, AccountSettlement.Trigger trigger) throws AbstractException {
        if (settlement != null) {
            var account = users.getAccountState(order.getAccountId()).getAccount();
            settlement.settle(account, clock.currentTime(), trigger);
        }
    }

    @Override
    public FillQuote quoteAt(Order order, long lots, Quotation price) {
        return delegate.quoteAt(order, lots, price);
    }

    @Override
    public void fill(Order order, long lots, FillQuote quote) throws AbstractException {
        settle(order, AccountSettlement.Trigger.BEFORE_FILL);
        delegate.fill(order, lots, quote);
    }
}
