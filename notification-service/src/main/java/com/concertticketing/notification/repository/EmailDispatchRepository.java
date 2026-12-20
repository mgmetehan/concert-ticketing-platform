package com.concertticketing.notification.repository;

import com.concertticketing.notification.entity.EmailDispatch;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface EmailDispatchRepository extends JpaRepository<EmailDispatch, Long> {

    Optional<EmailDispatch> findByEmailKey(String emailKey);

    /** Gönderim hakkını alır (UNIQUE email_key). @return 1 hak bizde, 0 başkası/önceki deneme almış */
    @Modifying
    @Query(value = """
            insert into email_dispatch (email_key, order_id, status) values (:emailKey, :orderId, 'SENDING')
            on conflict (email_key) do nothing""", nativeQuery = true)
    int claim(@Param("emailKey") String emailKey, @Param("orderId") Long orderId);

    @Modifying
    @Query(value = "update email_dispatch set status = 'SENT', updated_at = now() where email_key = :emailKey",
            nativeQuery = true)
    int markSent(@Param("emailKey") String emailKey);
}
