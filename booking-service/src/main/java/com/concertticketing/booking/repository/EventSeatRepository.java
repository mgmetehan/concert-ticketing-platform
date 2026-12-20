package com.concertticketing.booking.repository;

import com.concertticketing.booking.entity.EventSeat;
import com.concertticketing.booking.entity.EventSeatId;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * PostgreSQL CAS katmanı: son söz sahibi. Zaman otoritesi veritabanı {@code now()}'dır, bu yüzden güncellemeler
 * native SQL'dir (uygulama saati kullanılmaz).
 */
@Repository
public interface EventSeatRepository extends JpaRepository<EventSeat, EventSeatId> {

    /** AVAILABLE veya süresi dolmuş HELD koltukları siparişe bağlar. @return güncellenen satır sayısı */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            update event_seats
               set status = 'HELD', order_id = :orderId,
                   hold_expires_at = now() + make_interval(secs => :ttlSeconds)
             where event_id = :eventId and seat_id in (:seatIds)
               and (status = 'AVAILABLE' or (status = 'HELD' and hold_expires_at < now()))""",
            nativeQuery = true)
    int holdSeats(@Param("eventId") long eventId, @Param("seatIds") Collection<Long> seatIds,
                  @Param("orderId") long orderId, @Param("ttlSeconds") int ttlSeconds);

    /** Siparişin HELD koltuklarını SOLD yapar. @return güncellenen satır sayısı */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            update event_seats set status = 'SOLD', hold_expires_at = null
             where order_id = :orderId and status = 'HELD'""", nativeQuery = true)
    int markSold(@Param("orderId") long orderId);

    /** Siparişin HELD koltuklarını serbest bırakır (başka siparişe geçmiş koltuklara dokunmaz). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            update event_seats set status = 'AVAILABLE', order_id = null, hold_expires_at = null
             where order_id = :orderId and status = 'HELD'""", nativeQuery = true)
    int releaseByOrder(@Param("orderId") long orderId);

    /**
     * İstenen koltuklardan başka siparişe ait olanlar (409 gövdesi için). Aynı transaction'da holdSeats'ten sonra
     * çağrıldığında kendi siparişimizin az önce aldığı koltuklar hariç tutulur.
     */
    @Query(value = """
            select seat_id from event_seats
             where event_id = :eventId and seat_id in (:seatIds)
               and not (status = 'AVAILABLE' or (status = 'HELD' and hold_expires_at < now()))
               and (order_id is null or order_id <> :orderId)
             order by seat_id""", nativeQuery = true)
    List<Long> findUnavailableSeatIds(@Param("eventId") long eventId, @Param("seatIds") Collection<Long> seatIds,
                                      @Param("orderId") long orderId);

    @Query("select es.id.seatId from EventSeat es where es.orderId = :orderId order by es.id.seatId")
    List<Long> findSeatIdsByOrderId(@Param("orderId") Long orderId);

    @Query("select es.priceCents from EventSeat es where es.id.eventId = :eventId and es.id.seatId in :seatIds")
    List<Integer> findPrices(@Param("eventId") Long eventId, @Param("seatIds") Collection<Long> seatIds);

    @Query("select max(es.holdExpiresAt) from EventSeat es where es.orderId = :orderId")
    Instant findMaxHoldExpiry(@Param("orderId") Long orderId);
}
