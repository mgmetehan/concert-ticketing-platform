package com.concertticketing.reporting.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@Embeddable
public class SalesByMinuteId implements Serializable {

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "minute", nullable = false)
    private Instant minute;

    @Override
    public boolean equals(Object o) {
        return o instanceof SalesByMinuteId other && Objects.equals(eventId, other.eventId)
                && Objects.equals(minute, other.minute);
    }

    @Override
    public int hashCode() {
        return Objects.hash(eventId, minute);
    }
}
