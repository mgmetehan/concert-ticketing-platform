package com.concertticketing.reporting.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "sales_by_minute")
public class SalesByMinute {

    @EmbeddedId
    private SalesByMinuteId id;

    @Column(name = "orders_count", nullable = false)
    private Integer ordersCount;

    @Column(name = "seats_count", nullable = false)
    private Integer seatsCount;

    @Column(name = "revenue_cents", nullable = false)
    private Long revenueCents;
}
