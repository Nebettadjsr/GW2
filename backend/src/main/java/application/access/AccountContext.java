package application.access;

import domain.access.AccountGrant;
import java.time.Instant;
import java.util.Set;

/**
 * The trusted immutable account scope a live session resolves to.
 *
 * <p>Session issuance creates it from verified proof; the HTTP boundary resolves it through an
 * authenticated session. No caller-supplied account field, header or query parameter can produce or
 * widen it. Application use cases receive it
 * explicitly rather than reading process-wide or thread-inherited state, so an admitted operation
 * keeps the scope it was admitted with even after its session ends.
 *
 * @param accountId            the verified account GUID
 * @param grants              the proving key's effective grants
 * @param endpointRestrictions the proving key's URL restriction, empty when unrestricted
 * @param accessContext        the non-secret identifier bound to this exact session
 * @param expiresAt            the session's absolute expiry; never extended by use
 * @param accountName          the proving account's display name, or null; echoed only to this
 *                             session's own browser, never stored or used for authorization
 */
public record AccountContext(String accountId,
                             Set<AccountGrant> grants,
                             Set<String> endpointRestrictions,
                             String accessContext,
                             Instant expiresAt,
                             String accountName) {

    /** A context without a display name. */
    public AccountContext(String accountId, Set<AccountGrant> grants, Set<String> endpointRestrictions,
                          String accessContext, Instant expiresAt) {
        this(accountId, grants, endpointRestrictions, accessContext, expiresAt, null);
    }

    public AccountContext {
        grants = Set.copyOf(grants);
        endpointRestrictions = Set.copyOf(endpointRestrictions);
    }

    /** True only when every grant and endpoint the operation consumes is covered by this scope. */
    public boolean permits(AccountOperation operation) {
        if (!grants.containsAll(operation.requiredGrants())) return false;
        return endpointRestrictions.isEmpty()
                || endpointRestrictions.containsAll(operation.upstreamEndpoints());
    }

    /** True when the key lacks a grant the operation's sources require. */
    public boolean lacksGrantFor(AccountOperation operation) {
        return !grants.containsAll(operation.requiredGrants());
    }

    /** True when the key's URL restriction excludes an endpoint the operation's sources come from. */
    public boolean restrictsEndpointOf(AccountOperation operation) {
        return !endpointRestrictions.isEmpty() && !endpointRestrictions.containsAll(operation.upstreamEndpoints());
    }

    /**
     * A caller-supplied account identifier is a consistency assertion only: it may agree with the
     * resolved scope, and it never selects one. Absent or blank asserts nothing.
     */
    public boolean assertsSameAccount(String assertedAccountId) {
        return assertedAccountId == null || assertedAccountId.isBlank()
                || assertedAccountId.equalsIgnoreCase(accountId);
    }
}
