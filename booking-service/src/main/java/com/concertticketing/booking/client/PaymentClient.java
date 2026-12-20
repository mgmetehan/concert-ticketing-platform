package com.concertticketing.booking.client;

import com.concertticketing.common.api.ApiResponse;
import java.util.Map;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

/** Eureka adıyla çözülür; statik adres yok. Connect 1 sn, read 3 sn (config-repo). */
@FeignClient(name = "payment-service", configuration = PaymentClientConfig.class)
public interface PaymentClient {

    /** PENDING ödemeyi sağlayıcıya sordurur; sonuç Kafka üzerinden asenkron döner. */
    @PostMapping("/internal/payments/by-order/{orderId}/check")
    ApiResponse<Map<String, Object>> checkByOrder(@PathVariable("orderId") Long orderId);
}
