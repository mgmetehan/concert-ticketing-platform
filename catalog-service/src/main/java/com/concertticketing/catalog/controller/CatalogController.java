package com.concertticketing.catalog.controller;

import com.concertticketing.catalog.dto.SeatMapPayload;
import com.concertticketing.catalog.service.CatalogService;
import com.concertticketing.catalog.snapshot.AvailabilitySnapshot;
import com.concertticketing.catalog.snapshot.AvailabilitySnapshotService;
import com.concertticketing.common.api.ApiResponse;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/events")
@RequiredArgsConstructor
public class CatalogController {

    private static final CacheControl IMMUTABLE = CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable();

    private final CatalogService catalogService;
    private final AvailabilitySnapshotService snapshotService;

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<?>> getEvent(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(catalogService.getEvent(id)));
    }

    /** CDN'e uygun statik içerik: zarf yok, ham JSON; ETag + immutable. */
    @GetMapping("/{id}/seatmap")
    public ResponseEntity<byte[]> getSeatMap(@PathVariable Long id, @RequestParam("v") Integer version,
                                             @RequestHeader(value = "If-None-Match", required = false) String ifNoneMatch) {
        SeatMapPayload payload = catalogService.getSeatMap(id, version);
        if (payload.getEtag().equals(ifNoneMatch)) {
            return ResponseEntity.status(304).eTag(payload.getEtag()).cacheControl(IMMUTABLE).build();
        }
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                .eTag(payload.getEtag()).cacheControl(IMMUTABLE).body(payload.getJson());
    }

    /** Doluluk bitmap'i (2 bit/koltuk), gzip'li; 1 sn'lik snapshot'tan bellekten döner, edge 2 sn micro-cache yapar. */
    @GetMapping("/{id}/availability")
    public ResponseEntity<byte[]> getAvailability(@PathVariable Long id) {
        AvailabilitySnapshot snapshot = snapshotService.get(id);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header("Content-Encoding", "gzip")
                .header("X-Snapshot-Version", String.valueOf(snapshot.getVersion()))
                .header("X-Generated-At", snapshot.getGeneratedAt().toString())
                .cacheControl(CacheControl.maxAge(Duration.ofSeconds(2)).cachePublic())
                .body(snapshot.getGzipBitmap());
    }
}
