package com.bridgelabz.payledger.security;

/**
 * Represents the trusted Keycloak realms in PayLedger and their corresponding
 * Spring Security realm authorities used to enforce cross-realm isolation.
 */
public enum KeycloakRealm {
    CUSTOMER("REALM_CUSTOMER"),
    STAFF("REALM_STAFF");

    public static final String REALM_CUSTOMER_AUTHORITY = "REALM_CUSTOMER";
    public static final String REALM_STAFF_AUTHORITY = "REALM_STAFF";

    private final String authority;

    KeycloakRealm(String authority) {
        this.authority = authority;
    }

    public String authority() {
        return authority;
    }
}
