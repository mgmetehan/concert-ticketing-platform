package com.concertticketing.payment.repository;

import com.concertticketing.payment.entity.Payment;
import com.concertticketing.payment.entity.PaymentStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByIdempotencyKey(String idempotencyKey);

    @Query(value = "select * from payments where order_id = :orderId and status in ('INITIATED', 'PENDING', 'SUCCEEDED')",
            nativeQuery = true)
    Optional<Payment> findActiveByOrderId(@Param("orderId") Long orderId);

    /** Çift tıklamaya dayanıklı insert: aynı key ya da aynı order'da aktif ödeme varsa hiçbir şey yazmaz. @return 1 yazıldı, 0 çakıştı */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            insert into payments (order_id, user_id, status, idempotency_key)
            values (:orderId, :userId, 'INITIATED', :key)
            on conflict do nothing""", nativeQuery = true)
    int insertIfAbsent(@Param("orderId") Long orderId, @Param("userId") String userId, @Param("key") String key);

    /** INITIATED → PENDING ve tutarı yazar (CAS). */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            update payments set status = 'PENDING', amount_cents = :amount, updated_at = now()
             where id = :id and status = 'INITIATED'""", nativeQuery = true)
    int markPending(@Param("id") Long id, @Param("amount") int amountCents);

    /** Durum geçişi (CAS): yalnızca beklenen durumdaysa. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "update payments set status = :to, updated_at = now() where id = :id and status = :from",
            nativeQuery = true)
    int transition(@Param("id") Long id, @Param("from") String from, @Param("to") String to);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "update payments set provider_ref = :ref, updated_at = now() where id = :id", nativeQuery = true)
    int setProviderRef(@Param("id") Long id, @Param("ref") String providerRef);

    Optional<Payment> findFirstByOrderIdAndStatus(Long orderId, PaymentStatus status);

    /** Sonuç uygulaması (CAS): henüz sonuçlanmamış ödemeyi SUCCEEDED/FAILED yapar. @return 1 geçti, 0 zaten sonuçlanmış */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            update payments set status = :to, updated_at = now()
             where id = :id and status in ('INITIATED', 'PENDING', 'UNKNOWN')""", nativeQuery = true)
    int settle(@Param("id") Long id, @Param("to") String to);

    /** Timeout'ta kaydedilemeyen provider_ref'i webhook'tan tamamlar. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "update payments set provider_ref = :ref where id = :id and provider_ref is null", nativeQuery = true)
    int attachProviderRef(@Param("id") Long id, @Param("ref") String providerRef);

    /** 5 dakikadır sonuçlanmamış ödeme sayısı (metrik). */
    @Query(value = "select count(*) from payments where status in ('INITIATED', 'PENDING') "
            + "and created_at < now() - interval '5 minutes'", nativeQuery = true)
    long countPendingOlderThanFiveMinutes();

    /**
     * Kontrol zamanı gelen PENDING ödemeler. Deneme sayısı ve son deneme zamanı payment_events'teki RECONCILE_CHECK
     * kayıtlarından türer (ek kolon yok): ilk kontrol {@code g1}, ikincisi {@code g2}, sonrakiler {@code g3} sn sonra.
     */
    @Query(value = """
            select p.* from payments p
             where p.status = 'PENDING'
               and now() - coalesce((select max(e.received_at) from payment_events e
                                      where e.payment_id = p.id and e.type = 'RECONCILE_CHECK'), p.created_at)
                   >= make_interval(secs => case (select count(*) from payment_events e
                                                   where e.payment_id = p.id and e.type = 'RECONCILE_CHECK')
                                          when 0 then :g1 when 1 then :g2 else :g3 end)
             order by p.created_at limit :limit""", nativeQuery = true)
    List<Payment> findDueForReconciliation(@Param("g1") int g1, @Param("g2") int g2, @Param("g3") int g3,
                                           @Param("limit") int limit);
}
