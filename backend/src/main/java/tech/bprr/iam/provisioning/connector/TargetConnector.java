package tech.bprr.iam.provisioning.connector;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Connector SPI to a target system. Implementations must be idempotent where the target allows it. */
public interface TargetConnector {

    /** Account state as seen in the target system. */
    record TargetAccount(String externalId, String userName, boolean active) {
    }

    Optional<TargetAccount> findByUserName(String userName);

    /** Creates the account; returns the target's identifier. */
    String create(Map<String, Object> attributes, boolean active);

    void update(String externalId, Map<String, Object> attributes);

    void setActive(String externalId, boolean active);

    void delete(String externalId);

    void addToGroup(String externalId, String groupKey);

    void removeFromGroup(String externalId, String groupKey);

    /** Pages through all accounts in the target (used for reconciliation). */
    List<TargetAccount> listAccounts(int max);

    void testConnection();
}
