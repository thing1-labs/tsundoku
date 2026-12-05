package org.booklore.tsundoku.integration;

/** Who is calling the integration API: a tool, never a user. */
public record IntegrationPrincipal(long id, String name) {

    public static final String ROLE = "ROLE_TSUNDOKU_INTEGRATION";
}
