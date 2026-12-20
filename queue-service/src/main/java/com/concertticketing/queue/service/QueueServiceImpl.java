package com.concertticketing.queue.service;

import com.concertticketing.common.exception.NotFoundException;
import com.concertticketing.common.exception.TooEarlyException;
import com.concertticketing.common.exception.UnauthorizedException;
import com.concertticketing.common.security.TokenSigner;
import com.concertticketing.queue.config.QueueProperties;
import com.concertticketing.queue.dto.QueueStatus;
import com.concertticketing.queue.dto.QueueTicketDto;
import com.concertticketing.queue.repository.RedisQueueRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.random.RandomGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class QueueServiceImpl implements QueueService {

    static final String CLAIM_USER = "sub";
    static final String CLAIM_EVENT = "eid";
    static final String CLAIM_RANK = "rank";
    private static final int MIN_RETRY_SECONDS = 2;
    private static final int RETRY_JITTER_SECONDS = 4;

    private final RedisQueueRepository repository;
    private final ServedCounter served;
    private final TokenSigner signer;
    private final QueueProperties properties;
    private final Clock clock;
    private final RandomGenerator random;

    @Override
    public QueueTicketDto join(long eventId, String userId) {
        Instant saleStart = requireSaleStart(eventId);
        Instant now = clock.instant();
        long windowMs = windowMs();
        String mode = now.isBefore(saleStart.plusMillis(windowMs)) ? RedisQueueRepository.LOTTERY
                : RedisQueueRepository.FIFO;
        repository.join(eventId, userId, mode, random.nextDouble() * windowMs, windowMs);
        return ticketWithoutRank(eventId, userId, saleStart, now);
    }

    @Override
    public QueueTicketDto status(long eventId, String userId, String queueToken) {
        Map<String, Object> claims = verify(queueToken, eventId, userId);
        Object rank = claims.get(CLAIM_RANK);
        if (rank instanceof Number n) {
            return waitingOrAdmitted(eventId, userId, n.longValue(), queueToken);
        }
        Instant saleStart = requireSaleStart(eventId);
        Instant now = clock.instant();
        if (now.isBefore(saleStart.plusMillis(windowMs()))) {
            return ticketWithoutRank(eventId, userId, saleStart, now);
        }
        // pencere kapandı: bu kullanıcının tek ZRANK'ı; sonuç token'a gömülür
        Long zrank = repository.rank(eventId, userId);
        if (zrank == null) {
            throw new NotFoundException("Not in queue, join again");
        }
        long rank1 = zrank + 1; // 1 tabanlı: rank <= served ise sıra gelmiştir
        return waitingOrAdmitted(eventId, userId, rank1, newToken(eventId, userId, rank1));
    }

    @Override
    public void scheduleSale(long eventId, Instant saleStartsAt) {
        repository.setSaleStart(eventId, saleStartsAt);
    }

    private QueueTicketDto waitingOrAdmitted(long eventId, String userId, long rank1, String token) {
        long position = rank1 - served.get(eventId);
        if (position <= 0) {
            return new QueueTicketDto(QueueStatus.ADMITTED, token, null, 0, null);
        }
        return new QueueTicketDto(QueueStatus.WAITING, token, position, jitteredRetry(), null);
    }

    /** Sırası henüz dondurulmamış kullanıcı: pencere sürerken LOTTERY, kapandıysa ilk poll'u beklesin diye WAITING. */
    private QueueTicketDto ticketWithoutRank(long eventId, String userId, Instant saleStart, Instant now) {
        String token = newToken(eventId, userId, null);
        Instant windowEnd = saleStart.plusMillis(windowMs());
        if (now.isBefore(windowEnd)) {
            long untilEnd = Math.max(1, Duration.between(now, windowEnd).toSeconds() + 1);
            return new QueueTicketDto(QueueStatus.LOTTERY, token, null, (int) untilEnd + jitterSeconds(), null);
        }
        return new QueueTicketDto(QueueStatus.WAITING, token, null, jitteredRetry(), null);
    }

    private Instant requireSaleStart(long eventId) {
        Instant saleStart = repository.getSaleStart(eventId);
        if (saleStart == null || clock.instant().isBefore(saleStart)) {
            throw new TooEarlyException("Sale has not started yet");
        }
        return saleStart;
    }

    private Map<String, Object> verify(String token, long eventId, String userId) {
        Map<String, Object> claims = signer.verify(token);
        if (!userId.equals(claims.get(CLAIM_USER)) || !Long.valueOf(eventId).equals(toLong(claims.get(CLAIM_EVENT)))) {
            throw new UnauthorizedException("Queue token does not belong to this user or event");
        }
        return claims;
    }

    private String newToken(long eventId, String userId, Long rank1) {
        Map<String, Object> claims = new HashMap<>();
        claims.put(CLAIM_USER, userId);
        claims.put(CLAIM_EVENT, eventId);
        if (rank1 != null) {
            claims.put(CLAIM_RANK, rank1);
        }
        return signer.sign(claims, Duration.ofMinutes(properties.getQueueTokenMinutes()));
    }

    private long windowMs() {
        return properties.getLotteryWindowSeconds() * 1000L;
    }

    private int jitteredRetry() {
        return MIN_RETRY_SECONDS + jitterSeconds();
    }

    private int jitterSeconds() {
        return random.nextInt(RETRY_JITTER_SECONDS);
    }

    private static Long toLong(Object value) {
        return value instanceof Number n ? n.longValue() : null;
    }
}
