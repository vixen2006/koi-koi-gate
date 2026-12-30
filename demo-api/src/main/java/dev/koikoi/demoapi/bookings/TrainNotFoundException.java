package dev.koikoi.demoapi.bookings;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.NOT_FOUND)
public class TrainNotFoundException extends RuntimeException {

    public TrainNotFoundException(String trainId) {
        super("Train not found: " + trainId);
    }
}
