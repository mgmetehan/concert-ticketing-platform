package com.concertticketing.invoice.service;

import com.concertticketing.common.event.OrderPaidEvent;
import com.concertticketing.invoice.dto.InvoiceDto;

public interface InvoiceService {

    /** İdempotent: aynı mesaj ya da aynı sipariş tekrar gelirse yeni fatura üretmez. */
    void issueFor(String messageId, OrderPaidEvent event);

    InvoiceDto getByOrder(long orderId);
}
