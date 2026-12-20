package com.concertticketing.catalog.dto;

import lombok.Getter;

/** Önceden serileştirilmiş seatmap JSON'u ve içerik özeti (ETag). */
@Getter
public class SeatMapPayload {

    private final byte[] json;
    private final String etag;

    public SeatMapPayload(byte[] json, String etag) {
        this.json = json;
        this.etag = etag;
    }
}
