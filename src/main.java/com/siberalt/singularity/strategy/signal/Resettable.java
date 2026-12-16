package com.siberalt.singularity.strategy.signal;

/** Компонент, который можно вернуть в начальное состояние. */
@FunctionalInterface
public interface Resettable {
    void reset();
}
