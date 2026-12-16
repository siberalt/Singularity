package com.siberalt.singularity.broker.contract.service.sandbox;

public interface SandboxService {
    String openAccount(String name);

    /** Передаёт валюту счёта брокерам, которые позволяют выбрать её при открытии. */
    default String openAccount(String name, String currencyIso) {
        return openAccount(name);
    }

    void closeAccount(String accountId);
}
