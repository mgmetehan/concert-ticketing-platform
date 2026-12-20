package com.concertticketing.booking.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** event_seats bileşik anahtarı (IDENTITY kuralının tek istisnası). */
@Embeddable
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode
public class EventSeatId implements Serializable {

    @Column(name = "event_id")
    private Long eventId;

    @Column(name = "seat_id")
    private Long seatId;

    public EventSeatId(Long eventId, Long seatId) {
        this.eventId = eventId;
        this.seatId = seatId;
    }
}
