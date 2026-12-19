package tech.bprr.iam.organization.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

@Entity
@Table(schema = "organization", name = "location")
public class Location extends TenantScopedEntity {

    @Column(nullable = false)
    private String code;
    @Column(nullable = false)
    private String name;
    @Column(nullable = false)
    private String country;
    private String region;
    private String city;
    @Column(nullable = false)
    private String timezone;
    private boolean active = true;

    protected Location() {
    }

    Location(String code, String name, String country, String region, String city, String timezone) {
        java.time.ZoneId.of(timezone);
        this.code = code;
        this.name = name;
        this.country = country;
        this.region = region;
        this.city = city;
        this.timezone = timezone;
    }

    void setActive(boolean active) { this.active = active; }

    public String getCode() { return code; }
    public String getName() { return name; }
    public String getCountry() { return country; }
    public String getRegion() { return region; }
    public String getCity() { return city; }
    public String getTimezone() { return timezone; }
    public boolean isActive() { return active; }
}
