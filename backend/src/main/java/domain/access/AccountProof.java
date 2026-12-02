package domain.access;

import java.time.Instant;
import java.util.Set;

/**
 * What one successful proof of a transient GW2 key established: the account's persistent GUID plus
 * the effective limits of the key
 * that proved it. Deliberately carries no key and no key identifier - only the GUID is identity, and
 * nothing here may become a credential. The display name from the same {@code /v2/account} answer
 * rides along only to be echoed to the session's own browser; it is never stored or an identity.
 *
 * @param accountId            the {@code /v2/account} {@code id} GUID, the sole account identity
 * @param grants               the key's modelled {@code /v2/tokeninfo} permissions
 * @param endpointRestrictions the key's {@code urls} restriction, empty when unrestricted
 * @param credentialExpiresAt  the key's own expiry, or {@code null} when it does not expire
 * @param accountName          the {@code /v2/account} {@code name}, or {@code null} when it was absent
 */
public record AccountProof(String accountId,
                           Set<AccountGrant> grants,
                           Set<String> endpointRestrictions,
                           Instant credentialExpiresAt,
                           String accountName) {

    /** A proof without a display name. */
    public AccountProof(String accountId, Set<AccountGrant> grants, Set<String> endpointRestrictions,
                        Instant credentialExpiresAt) {
        this(accountId, grants, endpointRestrictions, credentialExpiresAt, null);
    }

    public AccountProof {
        grants = Set.copyOf(grants);
        endpointRestrictions = Set.copyOf(endpointRestrictions);
    }
}
