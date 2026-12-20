package com.concertticketing.catalog.service;

import com.concertticketing.catalog.dto.EventDto;
import com.concertticketing.catalog.dto.SeatMapPayload;

public interface CatalogService {

    EventDto getEvent(Long eventId);

    /** Yalnızca etkinliğin güncel map_version'ı için; başka sürüm 404 (URL sürümlü ve immutable cache'lenir). */
    SeatMapPayload getSeatMap(Long eventId, Integer version);
}
