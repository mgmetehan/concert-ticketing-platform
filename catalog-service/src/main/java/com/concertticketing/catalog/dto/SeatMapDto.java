package com.concertticketing.catalog.dto;

import com.concertticketing.catalog.repository.SeatGeometryView;
import java.util.List;
import lombok.Getter;

/** Statik geometri: id, bölüm (s), sıra (r), koltuk (n), fiyat kademesi (t). Yalnızca serileştirilir. */
@Getter
public class SeatMapDto {

    private final Long eventId;
    private final Integer mapVersion;
    private final List<Seat> seats;

    public SeatMapDto(Long eventId, Integer mapVersion, List<SeatGeometryView> geometry) {
        this.eventId = eventId;
        this.mapVersion = mapVersion;
        this.seats = geometry.stream().map(g -> new Seat(g.getId(), g.getSection(), g.getRowNo(), g.getSeatNo(),
                g.getTier())).toList();
    }

    @Getter
    public static class Seat {
        private final Long id;
        private final String s;
        private final Integer r;
        private final Integer n;
        private final Integer t;

        public Seat(Long id, String s, Integer r, Integer n, Integer t) {
            this.id = id;
            this.s = s;
            this.r = r;
            this.n = n;
            this.t = t;
        }
    }
}
