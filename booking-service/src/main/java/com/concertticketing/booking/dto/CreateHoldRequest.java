package com.concertticketing.booking.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Getter;

@Getter
public class CreateHoldRequest {

    @NotEmpty
    private final List<@NotNull Long> seatIds;

    @Size(max = 254)
    private final String contactEmail;

    @JsonCreator
    public CreateHoldRequest(@JsonProperty("seatIds") List<Long> seatIds,
                             @JsonProperty("contactEmail") String contactEmail) {
        this.seatIds = seatIds == null ? null : List.copyOf(seatIds);
        this.contactEmail = contactEmail;
    }
}
