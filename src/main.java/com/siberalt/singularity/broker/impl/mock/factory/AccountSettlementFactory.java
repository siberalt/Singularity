package com.siberalt.singularity.broker.impl.mock.factory;

import com.siberalt.singularity.broker.impl.mock.AccountSettlement;
import com.siberalt.singularity.broker.impl.mock.MockInstrumentService;
import com.siberalt.singularity.broker.impl.mock.MockOperationsService;
import com.siberalt.singularity.broker.impl.mock.MockOrderService;

@FunctionalInterface
public interface AccountSettlementFactory {
    AccountSettlement create(MockOperationsService operations, MockInstrumentService instruments, MockOrderService orders);
}
