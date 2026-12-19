package tech.bprr.iam.risk.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RiskLevelTest {

    @Test
    void thresholdsAreDocumentedBoundaries() {
        assertThat(RiskEngine.level(0)).isEqualTo("LOW");
        assertThat(RiskEngine.level(24)).isEqualTo("LOW");
        assertThat(RiskEngine.level(25)).isEqualTo("MEDIUM");
        assertThat(RiskEngine.level(50)).isEqualTo("HIGH");
        assertThat(RiskEngine.level(75)).isEqualTo("CRITICAL");
        assertThat(RiskEngine.level(100)).isEqualTo("CRITICAL");
    }
}
