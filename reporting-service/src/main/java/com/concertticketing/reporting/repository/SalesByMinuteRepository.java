package com.concertticketing.reporting.repository;

import com.concertticketing.reporting.entity.SalesByMinute;
import com.concertticketing.reporting.entity.SalesByMinuteId;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface SalesByMinuteRepository extends JpaRepository<SalesByMinute, SalesByMinuteId> {

    @Query("select s from SalesByMinute s where s.id.eventId = :eventId order by s.id.minute")
    List<SalesByMinute> findByEventId(@Param("eventId") Long eventId);

    /** Tek atomik upsert: eşzamanlı olaylar toplamı kaybetmez. */
    @Modifying
    @Query(value = """
            insert into sales_by_minute (event_id, minute, orders_count, seats_count, revenue_cents)
            values (:eventId, :minute, 1, :seats, :revenue)
            on conflict (event_id, minute) do update set
                orders_count = sales_by_minute.orders_count + 1,
                seats_count = sales_by_minute.seats_count + excluded.seats_count,
                revenue_cents = sales_by_minute.revenue_cents + excluded.revenue_cents""", nativeQuery = true)
    void addSale(@Param("eventId") Long eventId, @Param("minute") Instant minute, @Param("seats") int seats,
                 @Param("revenue") long revenue);
}
