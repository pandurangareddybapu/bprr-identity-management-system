package tech.bprr.iam.integration.opa;

import java.util.List;
import java.util.Map;

/** Policy decision point abstraction (policy-as-code). */
public interface PolicyEngine {

    PolicyDecision evaluate(Map<String, Object> input);

    /** Evaluate against an explicit path, used for policy tests and draft policy validation. */
    PolicyDecision evaluate(String decisionPath, Map<String, Object> input);

    boolean healthy();

    record PolicyDecision(boolean allow, List<String> reasons, List<String> obligations) {

        public static PolicyDecision deny(String reason) {
            return new PolicyDecision(false, List.of(reason), List.of());
        }
    }
}
