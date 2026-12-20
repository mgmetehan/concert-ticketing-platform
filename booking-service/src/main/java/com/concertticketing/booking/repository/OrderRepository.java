package com.concertticketing.booking.repository;

import com.concertticketing.booking.entity.Order;
import com.concertticketing.booking.entity.OrderStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface OrderRepository extends JpaRepository<Order, Long> {

    long countByStatus(OrderStatus status);

    Optional<Order> findByUserIdAndIdempotencyKey(String userId, String idempotencyKey);

    /** Kullanıcının bu etkinlikte statülerdeki order'lardaki toplam koltuğu (hesap başına sınır için). */
    @Query("select coalesce(sum(o.seatCount), 0) from Order o where o.userId = :userId and o.eventId = :eventId and o.status in :statuses")
    long sumSeatCount(@Param("userId") String userId, @Param("eventId") Long eventId,
                      @Param("statuses") Collection<OrderStatus> statuses);

    Optional<Order> findFirstByUserIdAndEventIdAndStatusIn(String userId, Long eventId, Collection<OrderStatus> statuses);

    /** State machine geçişi (CAS): yalnızca beklenen durumdaysa geçer. @return 1 geçti, 0 geçmedi */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Order o set o.status = :to, o.updatedAt = current_timestamp where o.id = :id and o.status = :from")
    int transition(@Param("id") Long id, @Param("from") OrderStatus from, @Param("to") OrderStatus to);

    /** HELD → PAYMENT_PENDING, yalnızca süre dolmadıysa (sweeper'ın expireIfStale'i ile karşılıklı dışlayıcı). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            update orders set status = 'PAYMENT_PENDING', updated_at = now()
             where id = :id and status = 'HELD' and hold_expires_at > now()""", nativeQuery = true)
    int beginPayment(@Param("id") Long id);

    /** Ödeme başarısız ve süre kaldıysa PAYMENT_PENDING → HELD (zaman otoritesi PostgreSQL now()). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            update orders set status = 'HELD', updated_at = now()
             where id = :id and status = 'PAYMENT_PENDING' and hold_expires_at > now()""", nativeQuery = true)
    int revertToHeld(@Param("id") Long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Order o set o.holdExpiresAt = :at, o.updatedAt = current_timestamp where o.id = :id")
    int updateHoldExpiresAt(@Param("id") Long id, @Param("at") Instant at);

    /** HELD ve süresi dolmuşsa EXPIRED yapar (zaman otoritesi PostgreSQL now()). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            update orders set status = 'EXPIRED', updated_at = now()
             where id = :id and status = 'HELD' and hold_expires_at < now()""", nativeQuery = true)
    int expireIfStale(@Param("id") Long id);

    @Query(value = """
            select id from orders
             where user_id = :userId and event_id = :eventId and status = 'HELD' and hold_expires_at < now()""",
            nativeQuery = true)
    List<Long> findStaleHeldIds(@Param("userId") String userId, @Param("eventId") Long eventId);

    /** Süpürülecek order'lar: yalnızca HELD (PAYMENT_PENDING hold sayacını durdurur, dokunulmaz). */
    @Query(value = """
            select id from orders where status = 'HELD' and hold_expires_at < now()
             order by hold_expires_at limit :limit""", nativeQuery = true)
    List<Long> findExpiredHeldIds(@Param("limit") int limit);
}
