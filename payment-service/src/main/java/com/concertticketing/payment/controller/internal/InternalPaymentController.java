package com.concertticketing.payment.controller.internal;

import com.concertticketing.common.api.ApiResponse;
import com.concertticketing.payment.service.PaymentReconciliationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Servisler arası çağrılar; gateway'den geçmez, X-Internal-Token ister. */
@RestController
@RequestMapping("/internal/payments")
@RequiredArgsConstructor
public class InternalPaymentController {

    private final PaymentReconciliationService reconciliationService;

    @PostMapping("/by-order/{orderId}/check")
    public ResponseEntity<ApiResponse<?>> check(@PathVariable Long orderId) {
        return ResponseEntity.ok(ApiResponse.ok(reconciliationService.checkOrder(orderId)));
    }
}
