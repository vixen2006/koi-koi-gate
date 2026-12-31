package dev.koikoi.demoapi.decisions;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/dashboard-api/decision-logs")
public class DecisionLogDashboardController {

    private static final int MAX_LIMIT = 100;
    private static final int MAX_EXPORT_LIMIT = 1000;

    private final DecisionLogDashboardService dashboardService;
    private final byte[] dashboardToken;

    public DecisionLogDashboardController(
            DecisionLogDashboardService dashboardService,
            @Value("${koikoi.dashboard.api-token:}") String dashboardToken) {
        if (dashboardToken == null || dashboardToken.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("Dashboard API token must contain at least 32 bytes");
        }
        this.dashboardService = dashboardService;
        this.dashboardToken = dashboardToken.getBytes(StandardCharsets.UTF_8);
    }

    @GetMapping
    public ResponseEntity<DecisionLogDashboardResponse> getDecisionLogs(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam(defaultValue = "100") int limit,
            @RequestParam(defaultValue = "ALL_TIME") DecisionLogTimeRange range) {
        authorize(authorization);
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Limit must be between 1 and 100");
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(dashboardService.getSummary(limit, range));
    }

    @GetMapping(value = "/export.csv", produces = "text/csv")
    public ResponseEntity<String> exportDecisionLogs(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam(defaultValue = "1000") int limit,
            @RequestParam(defaultValue = "ALL_TIME") DecisionLogTimeRange range) {
        authorize(authorization);
        if (limit < 1 || limit > MAX_EXPORT_LIMIT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Limit must be between 1 and 1000");
        }
        String csv = dashboardService.exportCsv(limit, range);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .header("Content-Disposition", ContentDisposition.attachment()
                        .filename("koi-koi-decisions-" + range.name().toLowerCase() + ".csv")
                        .build().toString())
                .body(csv);
    }

    private void authorize(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Dashboard authorization required");
        }
        byte[] suppliedToken = authorization.substring("Bearer ".length()).getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(dashboardToken, suppliedToken)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid dashboard token");
        }
    }
}
