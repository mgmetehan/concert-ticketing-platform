package com.concertticketing.booking.service;

import com.concertticketing.booking.entity.Order;
import com.concertticketing.booking.entity.OrderStatus;
import com.concertticketing.booking.outbox.OutboxWriter;
import com.concertticketing.booking.repository.EventSeatRepository;
import com.concertticketing.booking.repository.OrderRepository;
import com.concertticketing.booking.repository.ProcessedMessageRepository;
import com.concertticketing.booking.repository.TicketRepository;
import com.concertticketing.booking.repository.redis.RedisSeatInventoryRepository;
import com.concertticketing.common.event.EventEnvelope;
import com.concertticketing.common.event.EventTypes;
import com.concertticketing.common.event.HoldExpiredEvent;
import com.concertticketing.common.event.OrderPaidEvent;
import com.concertticketing.common.event.PaymentFailedEvent;
import com.concertticketing.common.event.PaymentSucceededEvent;
import com.concertticketing.common.event.RefundRequestedEvent;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentFinalizationServiceImpl implements PaymentFinalizationService {

    static final String CONSUMER = "payment-result";
    private static final String AGGREGATE = "order";
    private static final Duration MIN_REDIS_TTL = Duration.ofSeconds(5);

    private final OrderRepository orderRepository;
    private final EventSeatRepository eventSeatRepository;
    private final TicketRepository ticketRepository;
    private final ProcessedMessageRepository processedMessages;
    private final RedisSeatInventoryRepository inventory;
    private final OutboxWriter outbox;
    private final SoldOutService soldOut;
    private final JsonMapper mapper;
    private final Clock clock;

    @Override
    @Transactional
    public void handle(EventEnvelope envelope) {
        boolean succeeded = EventTypes.PAYMENT_SUCCEEDED.equals(envelope.getType());
        boolean failed = EventTypes.PAYMENT_FAILED.equals(envelope.getType());
        if (!succeeded && !failed) {
            return;
        }
        if (processedMessages.insertIfAbsent(CONSUMER, envelope.getEventId()) == 0) {
            return; // aynı Kafka mesajı ikinci kez
        }
        if (succeeded) {
            onSucceeded(envelope.payloadAs(mapper, PaymentSucceededEvent.class));
        } else {
            onFailed(envelope.payloadAs(mapper, PaymentFailedEvent.class));
        }
    }

    private void onSucceeded(PaymentSucceededEvent event) {
        long orderId = event.getOrderId();
        if (orderRepository.transition(orderId, OrderStatus.PAYMENT_PENDING, OrderStatus.PAID) == 1) {
            Order order = orderRepository.findById(orderId).orElseThrow();
            List<Long> seatIds = eventSeatRepository.findSeatIdsByOrderId(orderId);
            int sold = eventSeatRepository.markSold(orderId);
            // kısmi satış asla commit olmaz: tüm koltuklar SOLD ve her koltuk için bir bilet ya da hiçbiri
            if (sold != order.getSeatCount() || ticketRepository.issueForOrder(orderId, order.getUserId()) != sold) {
                throw new IllegalStateException("Order " + orderId + " seats/tickets mismatch, rolling back");
            }
            outbox.append(AGGREGATE, String.valueOf(orderId), EventTypes.ORDER_PAID,
                    new OrderPaidEvent(orderId, order.getEventId(), order.getUserId(), order.getContactEmail(),
                            seatIds, order.getTotalCents(), clock.instant()));
            afterCommit(() -> inventory.markSold(order.getEventId(), seatIds));
            afterCommit(() -> soldOut.announceIfSoldOut(order.getEventId()));
            return;
        }
        OrderStatus status = orderRepository.findById(orderId).map(Order::getStatus).orElse(null);
        if (status == OrderStatus.PAID) {
            return; // başka bir yoldan zaten sonuçlanmış
        }
        // süre bitmiş/iptal/HELD'e dönmüş order için para çekilmiş: koltuk satılmaz, iade istenir
        log.warn("Payment succeeded for order {} in status {}, requesting refund", orderId, status);
        outbox.append(AGGREGATE, String.valueOf(orderId), EventTypes.REFUND_REQUESTED, new RefundRequestedEvent(orderId,
                "payment succeeded but order was " + status));
    }

    private void onFailed(PaymentFailedEvent event) {
        long orderId = event.getOrderId();
        if (orderRepository.revertToHeld(orderId) == 1) {
            eventSeatRepository.restoreHold(orderId);
            Order order = orderRepository.findById(orderId).orElseThrow();
            List<Long> seatIds = eventSeatRepository.findSeatIdsByOrderId(orderId);
            Duration ttl = Duration.between(clock.instant(), order.getHoldExpiresAt()).plusSeconds(5);
            afterCommit(() -> inventory.confirmHold(order.getEventId(), seatIds,
                    HoldIds.of(order.getUserId(), order.getIdempotencyKey()),
                    ttl.compareTo(MIN_REDIS_TTL) < 0 ? MIN_REDIS_TTL : ttl));
        } else if (orderRepository.transition(orderId, OrderStatus.PAYMENT_PENDING, OrderStatus.EXPIRED) == 1) {
            Order order = orderRepository.findById(orderId).orElseThrow();
            List<Long> seatIds = eventSeatRepository.findSeatIdsByOrderId(orderId);
            eventSeatRepository.releaseByOrder(orderId);
            outbox.append(AGGREGATE, String.valueOf(orderId), EventTypes.HOLD_EXPIRED,
                    new HoldExpiredEvent(orderId, order.getEventId(), order.getUserId(), seatIds));
            afterCommit(() -> inventory.release(order.getEventId(), seatIds,
                    HoldIds.of(order.getUserId(), order.getIdempotencyKey())));
        }
        // başka durumdaki order'a gelen başarısızlık yok sayılır
    }

    /** PG commit'inden sonra çalışır, hatası veriyi bozmaz (Redis: rebuild düzeltir; sold-out: sonraki ödeme yeniden dener). */
    private void afterCommit(Runnable redisAction) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    redisAction.run();
                } catch (RuntimeException e) {
                    log.warn("Post-commit action failed: {}", e.toString());
                }
            }
        });
    }
}
