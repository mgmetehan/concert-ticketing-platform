package com.concertticketing.catalog.repository;

import com.concertticketing.catalog.entity.Event;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface EventRepository extends JpaRepository<Event, Long> {

    /** Etkinliğin statik koltuk geometrisi (fiyat kademesi dahil, doluluk değil). */
    @Query(value = """
            select s.id as id, s.section as section, s.row_no as rowNo, s.seat_no as seatNo,
                   es.price_tier as tier
            from event_seats es join seats s on s.id = es.seat_id
            where es.event_id = :eventId
            order by s.id""", nativeQuery = true)
    List<SeatGeometryView> findSeatGeometry(@Param("eventId") Long eventId);

    /** Snapshot indeksleri seatmap ile aynı sırada olmalı (seat id artan). */
    @Query(value = "select seat_id from event_seats where event_id = :eventId order by seat_id", nativeQuery = true)
    List<Long> findSeatIds(@Param("eventId") Long eventId);
}
