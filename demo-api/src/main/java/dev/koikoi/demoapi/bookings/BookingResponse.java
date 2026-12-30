package dev.koikoi.demoapi.bookings;

public record BookingResponse(
        String bookingId,
        String trainId,
        int seats,
        String status) {
}
