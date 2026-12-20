package com.concertticketing.booking.config;

import com.concertticketing.booking.entity.OrderStatus;
import com.concertticketing.booking.repository.OrderRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/** Durum başına order sayısı. Scrape anında okunur (15 sn'de bir, durum başına tek count sorgusu). */
@Component
public class OrderMetrics {

    public OrderMetrics(MeterRegistry registry, OrderRepository orders) {
        for (OrderStatus status : OrderStatus.values()) {
            Gauge.builder("orders.by.status", orders, o -> o.countByStatus(status))
                    .tag("status", status.name()).description("Duruma göre order sayısı").register(registry);
        }
    }
}
