package com.concertticketing.booking.service;

import com.concertticketing.booking.config.BookingProperties;
import com.concertticketing.booking.config.HoldMetrics;
import com.concertticketing.booking.dto.CreateHoldRequest;
import com.concertticketing.booking.dto.HoldOutcomeDto;
import com.concertticketing.booking.dto.OrderDto;
import com.concertticketing.booking.entity.Order;
import com.concertticketing.booking.entity.OrderStatus;
import com.concertticketing.booking.repository.EventRepository;
import com.concertticketing.booking.repository.EventSeatRepository;
import com.concertticketing.booking.repository.OrderRepository;
import com.concertticketing.booking.repository.redis.RedisSeatInventoryRepository;
import com.concertticketing.common.exception.ConflictException;
import com.concertticketing.common.exception.NotFoundException;
import com.concertticketing.common.exception.UnauthorizedException;
import com.concertticketing.common.exception.ValidationException;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * İki katmanlı hold: Redis Lua (hızlı filtre) → PostgreSQL CAS (son söz) → Redis TTL uzatma.
 * Bilinçli olarak transaction'sızdır: Redis çağrıları PostgreSQL transaction'ının dışında kalır.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HoldServiceImpl implements HoldService {

    private static final String IDEMPOTENCY_CONSTRAINT = "uq_orders_user_idempotency";
    private static final Set<OrderStatus> ACTIVE = Set.of(OrderStatus.HELD, OrderStatus.PAYMENT_PENDING);
    /** Hesap başına koltuk sınırına sayılan order'lar: aktif ve ödenmiş (CLAUDE.md §4.11). */
    private static final Set<OrderStatus> COUNTED = Set.of(OrderStatus.HELD, OrderStatus.PAYMENT_PENDING,
            OrderStatus.PAID);

    private final OrderRepository orderRepository;
    private final EventRepository eventRepository;
    private final EventSeatRepository eventSeatRepository;
    private final RedisSeatInventoryRepository inventory;
    private final HoldPersistenceService persistence;
    private final OrderLifecycleService lifecycle;
    private final BookingProperties properties;
    private final HoldMetrics metrics;

    @Override
    public HoldOutcomeDto createHold(long eventId, String userId, String idempotencyKey, CreateHoldRequest request) {
        validate(userId, idempotencyKey, request);
        List<Long> seatIds = request.getSeatIds();

        var replay = orderRepository.findByUserIdAndIdempotencyKey(userId, idempotencyKey);
        if (replay.isPresent()) {
            metrics.attempt("replay");
            return replayOf(replay.get());
        }
        if (!eventRepository.existsById(eventId)) {
            throw new NotFoundException("Event not found: " + eventId);
        }
        lifecycle.expireStaleHeldOrders(userId, eventId);
        long owned = orderRepository.sumSeatCount(userId, eventId, COUNTED);
        if (owned + seatIds.size() > properties.getMaxSeatsPerOrder()) {
            throw new ValidationException("At most " + properties.getMaxSeatsPerOrder()
                    + " seats per account for this event (already holding or owning " + owned + ")");
        }

        orderRepository.findFirstByUserIdAndEventIdAndStatusIn(userId, eventId, ACTIVE).ifPresent(o -> {
            throw new ConflictException("User already has an active order for this event",
                    Map.of("orderId", o.getId()));
        });

        String holdId = HoldIds.of(userId, idempotencyKey);
        List<Long> taken = metrics.timeLua(() -> inventory.tryHold(eventId, seatIds, holdId,
                Duration.ofSeconds(properties.getHold().getProvisionalTtlSeconds())));
        if (!taken.isEmpty()) {
            metrics.attempt("redis_conflict");
            throw new ConflictException("Seats not available", Map.of("unavailableSeatIds", taken));
        }

        OrderDto order;
        try {
            order = persistence.persistHold(eventId, userId, idempotencyKey, request.getContactEmail(), seatIds);
        } catch (DataIntegrityViolationException e) {
            if (violatesIdempotency(e)) {
                // aynı anahtarla yarışan istek kazandı; Redis anahtarları ona ait, dokunma
                metrics.attempt("replay");
                return replayOf(orderRepository.findByUserIdAndIdempotencyKey(userId, idempotencyKey).orElseThrow());
            }
            inventory.release(eventId, seatIds, holdId);
            throw new ConflictException("User already has an active order for this event");
        } catch (ConflictException e) {
            metrics.pgConflict(); // Redis geçirdi, PostgreSQL reddetti
            inventory.release(eventId, seatIds, holdId);
            throw e;
        } catch (RuntimeException e) {
            metrics.attempt("error");
            inventory.release(eventId, seatIds, holdId);
            throw e;
        }

        BookingProperties.Hold hold = properties.getHold();
        long confirmed = inventory.confirmHold(eventId, seatIds, holdId,
                Duration.ofSeconds((long) hold.getTtlSeconds() + hold.getRedisGraceSeconds()));
        if (confirmed != seatIds.size()) {
            // Redis anahtarı kaybolmuş olabilir; PostgreSQL gerçeği tutar, yeniden inşa onarır
            log.warn("Redis confirm_hold extended {} of {} keys for order {}", confirmed, seatIds.size(),
                    order.getOrderId());
        }
        metrics.attempt("success");
        return new HoldOutcomeDto(order, true);
    }

    private HoldOutcomeDto replayOf(Order existing) {
        return new HoldOutcomeDto(new OrderDto(existing, eventSeatRepository.findSeatIdsByOrderId(existing.getId())),
                false);
    }

    private void validate(String userId, String idempotencyKey, CreateHoldRequest request) {
        if (userId == null || userId.isBlank()) {
            throw new UnauthorizedException("Missing user identity");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 100) {
            throw new ValidationException("Idempotency-Key header is required (max 100 chars)");
        }
        List<Long> seatIds = request.getSeatIds();
        Set<Long> distinct = new HashSet<>(seatIds);
        if (distinct.size() != seatIds.size()) {
            throw new ValidationException("Duplicate seat ids");
        }
        if (seatIds.size() > properties.getMaxSeatsPerOrder()) {
            throw new ValidationException("At most " + properties.getMaxSeatsPerOrder() + " seats per order");
        }
    }

    private static boolean violatesIdempotency(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t.getMessage() != null && t.getMessage().contains(IDEMPOTENCY_CONSTRAINT)) {
                return true;
            }
        }
        return false;
    }
}
