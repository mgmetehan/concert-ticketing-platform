package com.concertticketing.booking.repository;

import com.concertticketing.booking.entity.ProcessedMessage;
import com.concertticketing.booking.entity.ProcessedMessageId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ProcessedMessageRepository extends JpaRepository<ProcessedMessage, ProcessedMessageId> {
}
