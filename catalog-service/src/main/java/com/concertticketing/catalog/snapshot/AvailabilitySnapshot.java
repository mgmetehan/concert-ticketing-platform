package com.concertticketing.catalog.snapshot;

import java.time.Instant;
import lombok.Getter;

@Getter
public class AvailabilitySnapshot {

    private final long version;
    private final Instant generatedAt;
    private final byte[] gzipBitmap;

    public AvailabilitySnapshot(long version, Instant generatedAt, byte[] gzipBitmap) {
        this.version = version;
        this.generatedAt = generatedAt;
        this.gzipBitmap = gzipBitmap;
    }
}
