package com.aicafe.orders;

import java.util.EnumSet;
import java.util.Set;

public enum OrderStatus {
    RECEIVED(EnumSet.of(ACCEPTED, CANCELLED)),
    ACCEPTED(EnumSet.of(PREPARING, CANCELLED)),
    PREPARING(EnumSet.of(READY)),
    READY(EnumSet.of(COMPLETED)),
    COMPLETED(EnumSet.noneOf(OrderStatus.class)),
    CANCELLED(EnumSet.noneOf(OrderStatus.class));

    private final Set<OrderStatus> allowedNext;

    OrderStatus(Set<OrderStatus> allowedNext) {
        this.allowedNext = allowedNext;
    }

    public boolean canTransitionTo(OrderStatus next) {
        return next != null && allowedNext.contains(next);
    }
}
