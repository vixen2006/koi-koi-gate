package dev.koikoi.demoapi.bookings;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BookingService {

    private final JdbcTemplate jdbcTemplate;

    public BookingService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public BookingResponse book(String trainId, int seats) {
        int reserved = jdbcTemplate.update(
                """
                UPDATE trains
                SET available_seats = available_seats - ?
                WHERE train_id = ? AND available_seats >= ?
                """,
                seats,
                trainId,
                seats);

        if (reserved == 0) {
            boolean trainExists = Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                    "SELECT EXISTS (SELECT 1 FROM trains WHERE train_id = ?)",
                    Boolean.class,
                    trainId));
            if (!trainExists) {
                throw new TrainNotFoundException(trainId);
            }
            throw new InsufficientSeatsException(trainId);
        }

        UUID bookingId = UUID.randomUUID();
        jdbcTemplate.update(
                """
                INSERT INTO bookings (booking_id, train_id, seats)
                VALUES (?, ?, ?)
                """,
                bookingId,
                trainId,
                seats);

        return new BookingResponse(bookingId.toString(), trainId, seats, "CONFIRMED");
    }
}
