package tech.bprr.iam.privacy.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

@Entity
@Table(schema = "privacy", name = "consent_purpose")
public class ConsentPurpose extends TenantScopedEntity {

    @Column(name = "purpose_key", nullable = false)
    private String key;
    @Column(name = "purpose_version", nullable = false)
    private int purposeVersion;
    @Column(nullable = false)
    private String title;
    @Column(nullable = false)
    private String description;
    @Column(name = "legal_basis", nullable = false)
    private String legalBasis;
    private boolean required;
    private boolean active = true;

    protected ConsentPurpose() {
    }

    ConsentPurpose(String key, int purposeVersion, String title, String description, String legalBasis,
                   boolean required) {
        this.key = key;
        this.purposeVersion = purposeVersion;
        this.title = title;
        this.description = description;
        this.legalBasis = legalBasis;
        this.required = required;
    }

    void deactivate() { active = false; }

    public String getKey() { return key; }
    public int getPurposeVersion() { return purposeVersion; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public String getLegalBasis() { return legalBasis; }
    public boolean isRequired() { return required; }
    public boolean isActive() { return active; }
}
