package com.example.aml.dashboard;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReportCenterFilterTest {
    private final ReportCenterService service = new ReportCenterService(null, null);

    @Test
    void customerRiskIsCurrentOnlyAndFiltersAreTypeSpecific() {
        var current = service.filter(ReportCenterService.Type.CUSTOMER_RISK, null, null, "HIGH", null, null);
        assertThat(current.range()).isNull();
        assertThat(current.riskLevel()).isEqualTo("HIGH");
        assertThatThrownBy(() -> service.filter(ReportCenterService.Type.CUSTOMER_RISK,
                LocalDate.of(2025, 1, 1), LocalDate.of(2025, 1, 1), null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.filter(ReportCenterService.Type.TRANSACTIONS,
                null, null, null, "LARGE_SINGLE_TRANSACTION", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.filter(ReportCenterService.Type.RULE_HITS,
                null, null, null, null, "CLOSED"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void dateRangeUsesShanghaiDaysAndExportHasBound() {
        var range = ReportRange.of(LocalDate.of(2025, 2, 2), LocalDate.of(2025, 2, 3));
        assertThat(range.startInclusive().toString()).isEqualTo("2025-02-01T16:00:00Z");
        assertThat(range.endExclusive().toString()).isEqualTo("2025-02-03T16:00:00Z");
        ReportExportService.requireWithinLimit(5000);
        assertThatThrownBy(() -> ReportExportService.requireWithinLimit(5001))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
