package com.concertticketing.invoice.service;

import com.concertticketing.common.event.OrderPaidEvent;
import com.concertticketing.common.exception.NotFoundException;
import com.concertticketing.common.messaging.JdbcProcessedMessages;
import com.concertticketing.invoice.dto.InvoiceDto;
import com.concertticketing.invoice.repository.InvoiceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class InvoiceServiceImpl implements InvoiceService {

    static final String CONSUMER = "invoice-service";

    private final InvoiceRepository invoices;
    private final JdbcProcessedMessages processed;

    @Override
    @Transactional
    public void issueFor(String messageId, OrderPaidEvent event) {
        if (!processed.markIfNew(CONSUMER, messageId)) {
            return;
        }
        // farklı messageId ile gelen aynı sipariş yine tek fatura üretir (UNIQUE order_id)
        invoices.insertIfAbsent(event.getOrderId(), event.getTotalCents());
    }

    @Override
    @Transactional(readOnly = true)
    public InvoiceDto getByOrder(long orderId) {
        return invoices.findByOrderId(orderId).map(InvoiceDto::of)
                .orElseThrow(() -> new NotFoundException("Invoice not found for order " + orderId));
    }
}
