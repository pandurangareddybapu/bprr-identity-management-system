package tech.bprr.iam.identity;

public enum IdentityType {
    EMPLOYEE, CONTRACTOR, VENDOR, GUEST, CUSTOMER, PARTNER, ADMINISTRATOR, SERVICE_ACCOUNT, WORKLOAD;

    /** Whether this identity type authenticates interactively through Keycloak with a user account. */
    public boolean interactive() {
        return this != SERVICE_ACCOUNT && this != WORKLOAD;
    }

    public boolean workforce() {
        return this == EMPLOYEE || this == CONTRACTOR || this == VENDOR || this == GUEST || this == ADMINISTRATOR;
    }
}
