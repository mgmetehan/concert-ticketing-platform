package com.concertticketing.booking.controller.internal;

import com.concertticketing.booking.dto.BeginPaymentRequest;
import com.concertticketing.booking.service.PaymentTransitionService;
import com.concertticketing.common.api.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Servisler arası çağrılar; gateway'den geçmez, X-Internal-Token ister. */
@RestController
@RequestMapping("/internal/orders")
@RequiredArgsConstructor
public class InternalOrderController {

    private final PaymentTransitionService paymentTransitionService;

    @PostMapping("/{orderId}/begin-payment")
    public ResponseEntity<ApiResponse<?>> beginPayment(@PathVariable Long orderId,
                                                       @RequestBody BeginPaymentRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(paymentTransitionService.beginPayment(orderId, request.getUserId())));
    }
}
