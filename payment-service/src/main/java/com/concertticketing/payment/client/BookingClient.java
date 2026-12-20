package com.concertticketing.payment.client;

import com.concertticketing.common.api.ApiResponse;
import com.concertticketing.payment.dto.BeginPaymentRequest;
import com.concertticketing.payment.dto.PaymentStartResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/** Eureka adıyla çözülür; statik adres yok. Connect 1 sn, read 3 sn (config-repo). */
@FeignClient(name = "booking-service", configuration = BookingClientConfig.class)
public interface BookingClient {

    @PostMapping("/internal/orders/{orderId}/begin-payment")
    ApiResponse<PaymentStartResponse> beginPayment(@PathVariable("orderId") Long orderId,
                                                   @RequestBody BeginPaymentRequest request);
}
