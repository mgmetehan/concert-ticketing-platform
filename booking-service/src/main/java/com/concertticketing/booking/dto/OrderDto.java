package com.concertticketing.booking.dto;

import com.concertticketing.booking.entity.Order;
import com.concertticketing.booking.entity.OrderStatus;
import java.time.Instant;
import java.util.List;
import lombok.Getter;

@Getter
public class OrderDto {

    private final Long orderId;
    private final Long eventId;
    private final OrderStatus status;
    private final List<Long> seatIds;
    private final int seatCount;
    private final int totalCents;
    private final Instant holdExpiresAt;
    private final String contactEmail;

    public OrderDto(Order order, List<Long> seatIds) {
        this.orderId = order.getId();
        this.eventId = order.getEventId();
        this.status = order.getStatus();
        this.seatIds = List.copyOf(seatIds);
        this.seatCount = order.getSeatCount();
        this.totalCents = order.getTotalCents();
        this.holdExpiresAt = order.getHoldExpiresAt();
        this.contactEmail = order.getContactEmail();
    }
}
