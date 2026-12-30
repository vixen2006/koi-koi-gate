package dev.koikoi.demoapi.bookings;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public record BookingRequest(
        @NotBlank String trainId,
        @Min(1) @Max(6) int seats) {
}
