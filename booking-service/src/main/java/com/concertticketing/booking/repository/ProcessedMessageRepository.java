package com.concertticketing.booking.repository;

import com.concertticketing.booking.entity.ProcessedMessage;
import com.concertticketing.booking.entity.ProcessedMessageId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public interface ProcessedMessageRepository extends JpaRepository<ProcessedMessage, ProcessedMessageId> {

    /** Tüketici dedup'ı: (consumer, message_id) PK. @return 1 ilk kez görüldü, 0 daha önce işlenmiş */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            insert into processed_messages (consumer, message_id) values (:consumer, :messageId)
            on conflict do nothing""", nativeQuery = true)
    int insertIfAbsent(@Param("consumer") String consumer, @Param("messageId") String messageId);
}
