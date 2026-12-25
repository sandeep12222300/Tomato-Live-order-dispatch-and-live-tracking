package com.tomatolive.order.domain.model;

/**
 * Payment confirmation status tracked independently from restaurant acceptance.
 */
public enum OrderPaymentStatus {
    AWAITING_PAYMENT,
    PAID,
    FAILED,
    REFUNDED
}
