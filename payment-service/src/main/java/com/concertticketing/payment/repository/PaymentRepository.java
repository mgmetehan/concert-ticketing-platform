package com.concertticketing.payment.repository;

import com.concertticketing.payment.entity.Payment;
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
}
