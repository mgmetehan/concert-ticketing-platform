package com.concertticketing.catalog.repository;

public interface SeatGeometryView {

    Long getId();

    String getSection();

    Integer getRowNo();

    Integer getSeatNo();

    Integer getTier();
}
