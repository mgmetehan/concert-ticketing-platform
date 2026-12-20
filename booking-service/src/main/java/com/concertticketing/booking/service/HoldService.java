package com.concertticketing.booking.service;

import com.concertticketing.booking.dto.CreateHoldRequest;
import com.concertticketing.booking.dto.HoldOutcomeDto;

public interface HoldService {

    HoldOutcomeDto createHold(long eventId, String userId, String idempotencyKey, CreateHoldRequest request);
}
