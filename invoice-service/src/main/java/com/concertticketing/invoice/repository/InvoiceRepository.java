package com.concertticketing.invoice.repository;

import com.concertticketing.invoice.entity.Invoice;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface InvoiceRepository extends JpaRepository<Invoice, Long> {

    Optional<Invoice> findByOrderId(Long orderId);

    /** Sipariş başına tek fatura (UNIQUE order_id). @return 1 yeni fatura, 0 zaten vardı */
    @Modifying
    @Query(value = """
            insert into invoices (order_id, amount_cents) values (:orderId, :amountCents)
            on conflict (order_id) do nothing""", nativeQuery = true)
    int insertIfAbsent(@Param("orderId") Long orderId, @Param("amountCents") Integer amountCents);
}
