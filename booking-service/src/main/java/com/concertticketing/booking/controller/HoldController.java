package com.concertticketing.booking.controller;

import com.concertticketing.booking.dto.CreateHoldRequest;
import com.concertticketing.booking.dto.HoldOutcomeDto;
import com.concertticketing.booking.service.HoldService;
import com.concertticketing.common.api.ApiHeaders;
import com.concertticketing.common.api.ApiResponse;
import com.concertticketing.common.api.IdempotencyHeaders;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/events/{eventId}/holds")
@RequiredArgsConstructor
public class HoldController {

    private final HoldService holdService;

    @PostMapping
    public ResponseEntity<ApiResponse<?>> createHold(
            @PathVariable Long eventId,
            @RequestHeader(value = ApiHeaders.USER_ID, required = false) String userId,
            @RequestHeader(value = IdempotencyHeaders.IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody CreateHoldRequest request) {
        HoldOutcomeDto outcome = holdService.createHold(eventId, userId, idempotencyKey, request);
        HttpStatus status = outcome.isCreated() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(ApiResponse.ok(outcome.getOrder()));
    }
}
