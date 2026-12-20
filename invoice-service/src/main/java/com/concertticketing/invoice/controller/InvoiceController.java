package com.concertticketing.invoice.controller;

import com.concertticketing.common.api.ApiResponse;
import com.concertticketing.invoice.dto.InvoiceDto;
import com.concertticketing.invoice.service.InvoiceService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/invoices")
@RequiredArgsConstructor
public class InvoiceController {

    private final InvoiceService invoiceService;

    @GetMapping("/by-order/{orderId}")
    public ResponseEntity<ApiResponse<InvoiceDto>> byOrder(@PathVariable Long orderId) {
        return ResponseEntity.ok(ApiResponse.ok(invoiceService.getByOrder(orderId)));
    }
}
