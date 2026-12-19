package tech.bprr.iam.integration;

import java.util.function.Predicate;
import tech.bprr.iam.shared.error.ApiException;

/** Circuit breakers count only infrastructure failures, not business 4xx answers from upstream systems. */
public class UpstreamFailurePredicate implements Predicate<Throwable> {

    @Override
    public boolean test(Throwable t) {
        if (t instanceof ApiException e) {
            return e.status().is5xxServerError();
        }
        return true;
    }
}
