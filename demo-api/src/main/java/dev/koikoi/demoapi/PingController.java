package dev.koikoi.demoapi;

import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class PingController {

    private final JdbcTemplate jdbcTemplate;

    public PingController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/ping")
    public Map<String, String> ping() {
        String database = jdbcTemplate.queryForObject(
                "SELECT value FROM service_metadata WHERE key = 'database_status'",
                String.class);
        return Map.of("service", "demo-api", "status", "UP", "database", database);
    }
}
