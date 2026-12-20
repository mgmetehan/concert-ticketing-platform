package com.concertticketing.payment.controller;

import com.concertticketing.common.api.ApiHeaders;
import com.concertticketing.common.api.ApiResponse;
import com.concertticketing.common.api.IdempotencyHeaders;
import com.concertticketing.payment.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/orders/{orderId}/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    @PostMapping
    public ResponseEntity<ApiResponse<?>> initiate(
            @PathVariable Long orderId,
            @RequestHeader(value = ApiHeaders.USER_ID, required = false) String userId,
            @RequestHeader(value = IdempotencyHeaders.IDEMPOTENCY_KEY, required = false) String idempotencyKey) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.ok(paymentService.initiate(orderId, userId, idempotencyKey)));
    }
}
