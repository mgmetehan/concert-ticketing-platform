package com.concertticketing.common.event;

public final class EventTypes {

    public static final String ORDER_PAID = "OrderPaid";
    public static final String HOLD_EXPIRED = "HoldExpired";
    public static final String HOLD_RELEASED = "HoldReleased";
    public static final String REFUND_REQUESTED = "RefundRequested";
    public static final String PAYMENT_SUCCEEDED = "PaymentSucceeded";
    public static final String PAYMENT_FAILED = "PaymentFailed";

    public static final String TOPIC_ORDER_EVENTS = "order-events";
    public static final String TOPIC_PAYMENT_EVENTS = "payment-events";

    private EventTypes() {
    }
}
