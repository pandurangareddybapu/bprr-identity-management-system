package tech.bprr.iam.risk.internal;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.shared.error.ApiException;

@Service
@Transactional
public class RiskAlertQueries {

    private final RiskAlertRepository alerts;

    RiskAlertQueries(RiskAlertRepository alerts) {
        this.alerts = alerts;
    }

    @Transactional(readOnly = true)
    public Page<RiskAlert> list(RiskAlert.Status status, Pageable pageable) {
        return status == null ? alerts.findAll(pageable) : alerts.findByStatus(status, pageable);
    }

    public RiskAlert update(UUID id, RiskAlert.Status status, UUID assignee, String note, UUID by) {
        RiskAlert a = alerts.findById(id).orElseThrow(() -> ApiException.notFound("Alert", id));
        a.update(status, assignee, note, by);
        return a;
    }
}
