package com.concertticketing.catalog.service;

import com.concertticketing.catalog.dto.EventDto;
import com.concertticketing.catalog.dto.SeatMapDto;
import com.concertticketing.catalog.dto.SeatMapPayload;
import com.concertticketing.catalog.entity.Event;
import com.concertticketing.catalog.repository.EventRepository;
import com.concertticketing.common.exception.NotFoundException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
public class CatalogServiceImpl implements CatalogService {

    private final EventRepository eventRepository;
    private final JsonMapper jsonMapper;
    // (eventId:version) sabit içerik olduğu için süresiz tutulur; etkinlik sayısı sınırlıdır
    private final Map<String, SeatMapPayload> seatMapCache = new ConcurrentHashMap<>();

    @Override
    @Transactional(readOnly = true)
    public EventDto getEvent(Long eventId) {
        return new EventDto(findEvent(eventId));
    }

    @Override
    @Transactional(readOnly = true)
    public SeatMapPayload getSeatMap(Long eventId, Integer version) {
        Event event = findEvent(eventId);
        if (!event.getMapVersion().equals(version)) {
            throw new NotFoundException("Seat map version not found: " + version);
        }
        return seatMapCache.computeIfAbsent(eventId + ":" + version, key -> build(event));
    }

    private SeatMapPayload build(Event event) {
        SeatMapDto map = new SeatMapDto(event.getId(), event.getMapVersion(),
                eventRepository.findSeatGeometry(event.getId()));
        byte[] json = jsonMapper.writeValueAsBytes(map);
        return new SeatMapPayload(json, "\"" + sha256Hex(json) + "\"");
    }

    private Event findEvent(Long eventId) {
        return eventRepository.findById(eventId)
                .orElseThrow(() -> new NotFoundException("Event not found: " + eventId));
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).substring(0, 32);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
