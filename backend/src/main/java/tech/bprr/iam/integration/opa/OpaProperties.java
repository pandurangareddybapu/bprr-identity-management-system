package tech.bprr.iam.integration.opa;

import jakarta.validation.constraints.NotBlank;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("iam.opa")
public record OpaProperties(@NotBlank String url, @NotBlank String decisionPath, Duration timeout) {
}
