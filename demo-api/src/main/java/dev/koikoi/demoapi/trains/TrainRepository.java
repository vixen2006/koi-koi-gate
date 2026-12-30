package dev.koikoi.demoapi.trains;

import java.util.List;
import java.time.LocalTime;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class TrainRepository {

    private final JdbcTemplate jdbcTemplate;

    public TrainRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<Train> findAvailable(String origin, String destination) {
        return jdbcTemplate.query(
                """
                SELECT train_id, train_name, origin, destination, departure_time, available_seats
                FROM trains
                WHERE lower(origin) = lower(?)
                  AND lower(destination) = lower(?)
                  AND available_seats > 0
                ORDER BY departure_time, train_id
                """,
                (resultSet, rowNumber) -> new Train(
                        resultSet.getString("train_id"),
                        resultSet.getString("train_name"),
                        resultSet.getString("origin"),
                        resultSet.getString("destination"),
                        resultSet.getObject("departure_time", LocalTime.class),
                        resultSet.getInt("available_seats")),
                origin,
                destination);
    }
}
