package com.concertticketing.catalog.snapshot;

import com.concertticketing.catalog.entity.Event;
import com.concertticketing.catalog.repository.EventRepository;
import com.concertticketing.catalog.repository.InventoryReadRepository;
import com.concertticketing.common.exception.NotFoundException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPOutputStream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AvailabilitySnapshotServiceImpl implements AvailabilitySnapshotService {

    private final EventRepository eventRepository;
    private final InventoryReadRepository inventory;
    private final Clock clock;

    private final Map<Long, AvailabilitySnapshot> snapshots = new ConcurrentHashMap<>();
    // koltuk sırası etkinlik için değişmez; bir kez yüklenir
    private final Map<Long, long[]> seatOrder = new ConcurrentHashMap<>();
    private final AtomicLong versions = new AtomicLong();

    @Override
    public void refreshAll() {
        for (Event event : eventRepository.findAll()) {
            refresh(event.getId());
        }
    }

    @Override
    public AvailabilitySnapshot get(Long eventId) {
        AvailabilitySnapshot snapshot = snapshots.get(eventId);
        if (snapshot != null) {
            return snapshot;
        }
        if (!eventRepository.existsById(eventId)) {
            throw new NotFoundException("Event not found: " + eventId);
        }
        return refresh(eventId);
    }

    private AvailabilitySnapshot refresh(Long eventId) {
        long[] seatIds = seatOrder.computeIfAbsent(eventId,
                id -> eventRepository.findSeatIds(id).stream().mapToLong(Long::longValue).toArray());
        List<String> values = inventory.readSeatValues(eventId, seatIds);
        int[] states = new int[seatIds.length];
        for (int i = 0; i < states.length; i++) {
            states[i] = AvailabilityCodec.stateOf(values.get(i));
        }
        AvailabilitySnapshot fresh = new AvailabilitySnapshot(versions.incrementAndGet(), clock.instant(),
                gzip(AvailabilityCodec.encode(states)));
        snapshots.put(eventId, fresh);
        return fresh;
    }

    private static byte[] gzip(byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(data);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }
}
