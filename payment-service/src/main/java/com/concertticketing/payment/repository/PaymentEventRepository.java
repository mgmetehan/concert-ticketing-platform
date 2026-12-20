package com.concertticketing.payment.repository;

import com.concertticketing.payment.entity.PaymentEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public interface PaymentEventRepository extends JpaRepository<PaymentEvent, Long> {

    /** provider_event_id UNIQUE ile tekilleştirir. @return 1 yeni olay, 0 daha önce işlenmiş */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            insert into payment_events (payment_id, provider_event_id, type, payload)
            values (:paymentId, :eventId, :type, cast(:payload as jsonb))
            on conflict (provider_event_id) do nothing""", nativeQuery = true)
    int insertIfAbsent(@Param("paymentId") Long paymentId, @Param("eventId") String providerEventId,
                       @Param("type") String type, @Param("payload") String payload);

    /** Reconciliation denemesini kayıt altına alır (deneme sayısı ve zamanı buradan türer). */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            insert into payment_events (payment_id, provider_event_id, type)
            values (:paymentId, 'recon-' || :paymentId || '-' || gen_random_uuid(), 'RECONCILE_CHECK')""",
            nativeQuery = true)
    int recordCheck(@Param("paymentId") Long paymentId);
}
