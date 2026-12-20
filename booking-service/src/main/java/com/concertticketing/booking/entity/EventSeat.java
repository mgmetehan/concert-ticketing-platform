package com.concertticketing.booking.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "event_seats")
@Getter
@Setter
@NoArgsConstructor
public class EventSeat {

    @EmbeddedId
    private EventSeatId id;

    @Column(name = "price_tier")
    private Short priceTier;

    @NotNull
    @Column(name = "price_cents")
    private Integer priceCents;

    @NotNull
    @Enumerated(EnumType.STRING)
    private SeatStatus status;

    @Column(name = "hold_expires_at")
    private Instant holdExpiresAt;

    @Column(name = "order_id")
    private Long orderId;
}
