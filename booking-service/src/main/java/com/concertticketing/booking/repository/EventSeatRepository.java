package com.concertticketing.booking.repository;

import com.concertticketing.booking.entity.EventSeat;
import com.concertticketing.booking.entity.EventSeatId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface EventSeatRepository extends JpaRepository<EventSeat, EventSeatId> {
}
