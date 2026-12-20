package com.concertticketing.booking.repository;

import com.concertticketing.booking.entity.Ticket;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface TicketRepository extends JpaRepository<Ticket, Long> {

    /** Siparişin SOLD koltukları için benzersiz QR'lı biletleri tek INSERT ile üretir. @return üretilen bilet sayısı */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            insert into tickets (order_id, event_id, seat_id, user_id, qr_code)
            select order_id, event_id, seat_id, :userId, replace(gen_random_uuid()::text, '-', '')
              from event_seats where order_id = :orderId and status = 'SOLD'""", nativeQuery = true)
    int issueForOrder(@Param("orderId") long orderId, @Param("userId") String userId);

    long countByOrderId(Long orderId);
}
