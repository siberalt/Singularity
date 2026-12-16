package com.siberalt.singularity.broker.impl.mock;

import com.siberalt.singularity.entity.transaction.Transaction;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Проведённые начисления, выставленные заявки и момент дополнительного тика. */
public record SettlementResult(List<Transaction> transactions, List<String> orderIds, Optional<Instant> next) {
    public SettlementResult {
        transactions = List.copyOf(transactions);
        orderIds = List.copyOf(orderIds);
        Objects.requireNonNull(next);
    }
}
