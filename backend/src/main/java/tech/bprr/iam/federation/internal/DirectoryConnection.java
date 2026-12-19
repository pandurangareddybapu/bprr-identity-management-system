package tech.bprr.iam.federation.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** LDAP user federation configured as a Keycloak user-storage component. The bind credential stays in Keycloak. */
@Entity
@Table(schema = "federation", name = "directory_connection")
public class DirectoryConnection extends TenantScopedEntity {

    public enum Vendor { FREEIPA, OPENLDAP, ACTIVE_DIRECTORY }
    public enum EditMode { READ_ONLY, WRITABLE, UNSYNCED }

    @Column(nullable = false)
    private String name;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Vendor vendor;
    @Column(name = "connection_url", nullable = false)
    private String connectionUrl;
    @Column(name = "users_dn", nullable = false)
    private String usersDn;
    @Column(name = "groups_dn")
    private String groupsDn;
    @Column(name = "bind_dn", nullable = false)
    private String bindDn;
    @Enumerated(EnumType.STRING)
    @Column(name = "edit_mode", nullable = false)
    private EditMode editMode;
    @Column(name = "keycloak_component_id", nullable = false)
    private String keycloakComponentId;
    @Column(name = "group_mapper_id")
    private String groupMapperId;
    @Column(name = "full_sync_period_s")
    private int fullSyncPeriodSeconds;
    @Column(name = "changed_sync_period_s")
    private int changedSyncPeriodSeconds;
    @Column(name = "last_sync_at")
    private Instant lastSyncAt;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "last_sync_result", columnDefinition = "jsonb")
    private Map<String, Object> lastSyncResult;

    protected DirectoryConnection() {
    }

    DirectoryConnection(String name, Vendor vendor, String connectionUrl, String usersDn, String groupsDn,
                        String bindDn, EditMode editMode, String componentId, String groupMapperId, int fullSync,
                        int changedSync) {
        this.name = name;
        this.vendor = vendor;
        this.connectionUrl = connectionUrl;
        this.usersDn = usersDn;
        this.groupsDn = groupsDn;
        this.bindDn = bindDn;
        this.editMode = editMode;
        this.keycloakComponentId = componentId;
        this.groupMapperId = groupMapperId;
        this.fullSyncPeriodSeconds = fullSync;
        this.changedSyncPeriodSeconds = changedSync;
    }

    void synced(Map<String, Object> result) {
        lastSyncAt = Instant.now();
        lastSyncResult = result;
    }

    public String getName() { return name; }
    public Vendor getVendor() { return vendor; }
    public String getConnectionUrl() { return connectionUrl; }
    public String getUsersDn() { return usersDn; }
    public String getGroupsDn() { return groupsDn; }
    public String getBindDn() { return bindDn; }
    public EditMode getEditMode() { return editMode; }
    public String getKeycloakComponentId() { return keycloakComponentId; }
    public String getGroupMapperId() { return groupMapperId; }
    public int getFullSyncPeriodSeconds() { return fullSyncPeriodSeconds; }
    public int getChangedSyncPeriodSeconds() { return changedSyncPeriodSeconds; }
    public Instant getLastSyncAt() { return lastSyncAt; }
    public Map<String, Object> getLastSyncResult() { return lastSyncResult; }
}
