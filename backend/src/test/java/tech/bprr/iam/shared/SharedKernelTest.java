package tech.bprr.iam.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.HashSet;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tech.bprr.iam.shared.persistence.Normalizer;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.web.Csv;

class SharedKernelTest {

    @Test
    void idsAreVersion7UniqueAndTimeOrdered() throws Exception {
        UUID a = Ids.newId();
        Thread.sleep(2);
        UUID b = Ids.newId();
        assertThat(a.version()).isEqualTo(7);
        assertThat(a.variant()).isEqualTo(2);
        assertThat(a.compareTo(b)).isNegative();
        HashSet<UUID> many = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            many.add(Ids.newId());
        }
        assertThat(many).hasSize(10_000);
    }

    @Test
    void csvNeutralisesFormulaInjection() {
        assertThat(Csv.cell("=HYPERLINK(\"x\")")).isEqualTo("\"'=HYPERLINK(\"\"x\"\")\"");
        assertThat(Csv.cell("+1")).isEqualTo("'+1");
        assertThat(Csv.row(Arrays.asList("a,b", null, 3))).isEqualTo("\"a,b\",,3\r\n");
    }

    @Test
    void normalisesIdentifiers() {
        assertThat(Normalizer.email("  John.Doe@Example.COM ")).isEqualTo("john.doe@example.com");
        assertThat(Normalizer.phone("0044 (20) 7946-0000")).isEqualTo("+442079460000");
        assertThat(Normalizer.text("  José   ÁLVAREZ ")).isEqualTo("jose alvarez");
    }

    @Test
    void tenantContextRestoresPreviousBinding() {
        UUID outer = UUID.randomUUID();
        UUID inner = UUID.randomUUID();
        TenantContext.set(outer);
        try {
            TenantContext.runAs(inner, () -> assertThat(TenantContext.require()).isEqualTo(inner));
            assertThat(TenantContext.require()).isEqualTo(outer);
        } finally {
            TenantContext.clear();
        }
        assertThat(TenantContext.current()).isEmpty();
    }
}
