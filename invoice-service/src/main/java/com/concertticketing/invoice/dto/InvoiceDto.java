package com.concertticketing.invoice.dto;

import com.concertticketing.invoice.entity.Invoice;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import lombok.Getter;

@Getter
public class InvoiceDto {

    private final Long orderId;
    private final Long invoiceNo;
    private final Integer amountCents;
    private final Instant createdAt;

    @JsonCreator
    public InvoiceDto(@JsonProperty("orderId") Long orderId, @JsonProperty("invoiceNo") Long invoiceNo,
                      @JsonProperty("amountCents") Integer amountCents, @JsonProperty("createdAt") Instant createdAt) {
        this.orderId = java.util.Objects.requireNonNull(orderId, "orderId");
        this.invoiceNo = java.util.Objects.requireNonNull(invoiceNo, "invoiceNo");
        this.amountCents = java.util.Objects.requireNonNull(amountCents, "amountCents");
        this.createdAt = java.util.Objects.requireNonNull(createdAt, "createdAt");
    }

    public static InvoiceDto of(Invoice invoice) {
        return new InvoiceDto(invoice.getOrderId(), invoice.getInvoiceNo(), invoice.getAmountCents(),
                invoice.getCreatedAt());
    }
}
