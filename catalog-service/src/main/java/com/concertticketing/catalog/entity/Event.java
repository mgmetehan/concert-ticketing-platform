package com.concertticketing.catalog.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/** booking_db.events salt-okunur görünümü (catalog_ro yalnızca SELECT yapabilir). */
@Entity
@Immutable
@Table(name = "events")
@Getter
@NoArgsConstructor
public class Event {

    @Id
    private Long id;

    private String name;

    private String artist;

    @Column(name = "starts_at")
    private Instant startsAt;

    @Column(name = "sale_starts_at")
    private Instant saleStartsAt;

    @Column(name = "map_version")
    private Integer mapVersion;
}
