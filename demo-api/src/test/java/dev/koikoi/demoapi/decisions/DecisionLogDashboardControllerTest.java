package dev.koikoi.demoapi.decisions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.Map;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class DecisionLogDashboardControllerTest {

    private static final String DASHBOARD_TOKEN =
            "dashboard-controller-test-read-token-at-least-32";

    @Test
    void requiresTheReadOnlyDashboardToken() {
        DecisionLogDashboardService service = mock(DecisionLogDashboardService.class);
        DecisionLogDashboardController controller =
                new DecisionLogDashboardController(service, DASHBOARD_TOKEN);

        assertThatThrownBy(() -> controller.getDecisionLogs(null, 100, DecisionLogTimeRange.ALL_TIME))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode())
                        .isEqualTo(HttpStatus.UNAUTHORIZED));
        assertThatThrownBy(() -> controller.getDecisionLogs(
                "Bearer incorrect-token",
                100,
                DecisionLogTimeRange.ALL_TIME))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode())
                        .isEqualTo(HttpStatus.UNAUTHORIZED));
        verifyNoInteractions(service);
    }

    @Test
    void returnsDashboardSummaryWithValidTokenAndBoundedLimit() {
        DecisionLogDashboardService service = mock(DecisionLogDashboardService.class);
        DecisionLogDashboardController controller =
                new DecisionLogDashboardController(service, DASHBOARD_TOKEN);
        DecisionLogDashboardResponse response =
                new DecisionLogDashboardResponse(0, 0, Map.of(), List.of());
        org.mockito.Mockito.when(service.getSummary(25, DecisionLogTimeRange.LAST_7_DAYS))
                .thenReturn(response);

        var result = controller.getDecisionLogs(
                "Bearer " + DASHBOARD_TOKEN,
                25,
                DecisionLogTimeRange.LAST_7_DAYS);
        assertThat(result.getBody()).isEqualTo(response);
        assertThat(result.getHeaders().getCacheControl()).isEqualTo("no-store");
        verify(service).getSummary(25, DecisionLogTimeRange.LAST_7_DAYS);
    }

    @Test
    void rejectsLimitsOutsideTheSupportedRange() {
        DecisionLogDashboardService service = mock(DecisionLogDashboardService.class);
        DecisionLogDashboardController controller =
                new DecisionLogDashboardController(service, DASHBOARD_TOKEN);

        assertThatThrownBy(() -> controller.getDecisionLogs(
                "Bearer " + DASHBOARD_TOKEN,
                101,
                DecisionLogTimeRange.ALL_TIME))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
        verifyNoInteractions(service);
    }

    @Test
    void exportsSelectedRangeAsAPrivacySafeCsvDownload() {
        DecisionLogDashboardService service = mock(DecisionLogDashboardService.class);
        DecisionLogDashboardController controller =
                new DecisionLogDashboardController(service, DASHBOARD_TOKEN);
        org.mockito.Mockito.when(service.exportCsv(1000, DecisionLogTimeRange.LAST_7_DAYS))
                .thenReturn("decision_id,timestamp,bot_score,verdict,top_reasons,decider,model_version\n");

        var result = controller.exportDecisionLogs(
                "Bearer " + DASHBOARD_TOKEN,
                1000,
                DecisionLogTimeRange.LAST_7_DAYS);

        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(result.getHeaders().getContentType().toString())
                .startsWith("text/csv");
        assertThat(result.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(result.getHeaders().getFirst("Content-Disposition"))
                .contains("koi-koi-decisions-last_7_days.csv");
        assertThat(result.getBody()).startsWith("decision_id,");
        verify(service).exportCsv(1000, DecisionLogTimeRange.LAST_7_DAYS);
    }

    @Test
    void rejectsExportLimitsOutsideTheSupportedRange() {
        DecisionLogDashboardService service = mock(DecisionLogDashboardService.class);
        DecisionLogDashboardController controller =
                new DecisionLogDashboardController(service, DASHBOARD_TOKEN);

        assertThatThrownBy(() -> controller.exportDecisionLogs(
                "Bearer " + DASHBOARD_TOKEN,
                1001,
                DecisionLogTimeRange.ALL_TIME))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
        verifyNoInteractions(service);
    }
}
