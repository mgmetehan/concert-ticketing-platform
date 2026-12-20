package com.concertticketing.catalog.dto;

import com.concertticketing.catalog.entity.Event;
import java.time.Instant;
import lombok.Getter;

@Getter
public class EventDto {

    private final Long id;
    private final String name;
    private final String artist;
    private final Instant startsAt;
    private final Instant saleStartsAt;
    private final Integer mapVersion;

    public EventDto(Event event) {
        this.id = event.getId();
        this.name = event.getName();
        this.artist = event.getArtist();
        this.startsAt = event.getStartsAt();
        this.saleStartsAt = event.getSaleStartsAt();
        this.mapVersion = event.getMapVersion();
    }
}
