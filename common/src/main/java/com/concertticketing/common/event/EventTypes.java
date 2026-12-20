package com.concertticketing.common.event;

public final class EventTypes {

    public static final String ORDER_PAID = "OrderPaid";
    public static final String HOLD_EXPIRED = "HoldExpired";
    public static final String HOLD_RELEASED = "HoldReleased";
    public static final String EVENT_SOLD_OUT = "EventSoldOut";
    public static final String REFUND_REQUESTED = "RefundRequested";
    public static final String PAYMENT_SUCCEEDED = "PaymentSucceeded";
    public static final String PAYMENT_FAILED = "PaymentFailed";

    public static final String TOPIC_ORDER_EVENTS = "order-events";
    public static final String TOPIC_PAYMENT_EVENTS = "payment-events";

    /** Olay tipinin yayınlanacağı topic. */
    public static String topicOf(String eventType) {
        return switch (eventType) {
            case PAYMENT_SUCCEEDED, PAYMENT_FAILED -> TOPIC_PAYMENT_EVENTS;
            case ORDER_PAID, HOLD_EXPIRED, HOLD_RELEASED, REFUND_REQUESTED, EVENT_SOLD_OUT -> TOPIC_ORDER_EVENTS;
            default -> throw new IllegalArgumentException("Unknown event type: " + eventType);
        };
    }

    private EventTypes() {
    }
}
