package tech.bprr.iam.shared.tenant;

import java.util.UUID;

/** SPI (implemented by the risk module): current effective risk level of an identity, for policy decisions. */
public interface RiskLevelProvider {

    /** One of LOW, MEDIUM, HIGH, CRITICAL. */
    String levelOf(UUID identityId);
}
