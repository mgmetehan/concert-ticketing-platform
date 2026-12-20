package com.concertticketing.reporting.dto;

import com.concertticketing.reporting.entity.SalesByMinute;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import lombok.Getter;

@Getter
public class SalesReportDto {

    private final Long eventId;
    private final long ordersCount;
    private final long seatsCount;
    private final long revenueCents;
    private final List<Minute> byMinute;

    @JsonCreator
    public SalesReportDto(@JsonProperty("eventId") Long eventId, @JsonProperty("ordersCount") long ordersCount,
                          @JsonProperty("seatsCount") long seatsCount, @JsonProperty("revenueCents") long revenueCents,
                          @JsonProperty("byMinute") List<Minute> byMinute) {
        this.eventId = Objects.requireNonNull(eventId, "eventId");
        this.ordersCount = ordersCount;
        this.seatsCount = seatsCount;
        this.revenueCents = revenueCents;
        this.byMinute = List.copyOf(Objects.requireNonNull(byMinute, "byMinute"));
    }

    public static SalesReportDto of(Long eventId, List<SalesByMinute> rows) {
        List<Minute> minutes = rows.stream().map(r -> new Minute(r.getId().getMinute(), r.getOrdersCount(),
                r.getSeatsCount(), r.getRevenueCents())).toList();
        return new SalesReportDto(eventId, minutes.stream().mapToLong(Minute::getOrdersCount).sum(),
                minutes.stream().mapToLong(Minute::getSeatsCount).sum(),
                minutes.stream().mapToLong(Minute::getRevenueCents).sum(), minutes);
    }

    @Getter
    public static class Minute {

        private final Instant minute;
        private final int ordersCount;
        private final int seatsCount;
        private final long revenueCents;

        @JsonCreator
        public Minute(@JsonProperty("minute") Instant minute, @JsonProperty("ordersCount") int ordersCount,
                      @JsonProperty("seatsCount") int seatsCount, @JsonProperty("revenueCents") long revenueCents) {
            this.minute = Objects.requireNonNull(minute, "minute");
            this.ordersCount = ordersCount;
            this.seatsCount = seatsCount;
            this.revenueCents = revenueCents;
        }
    }
}
