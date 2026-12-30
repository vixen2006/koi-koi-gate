package dev.koikoi.demoapi.trains;

import java.time.LocalTime;

public record Train(
        String trainId,
        String trainName,
        String origin,
        String destination,
        LocalTime departureTime,
        int seatsAvailable) {
}
