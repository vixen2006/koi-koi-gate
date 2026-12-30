package dev.koikoi.demoapi.bookings;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class InsufficientSeatsException extends RuntimeException {

    public InsufficientSeatsException(String trainId) {
        super("Not enough seats available for train " + trainId);
    }
}
