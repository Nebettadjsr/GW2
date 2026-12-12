package web.dto;

import application.access.AccountContext;
import domain.access.AccountGrant;

import java.time.Instant;
import java.util.List;

/**
 * Transport response body for {@code POST /api/session} and {@code POST /api/session/renew}
 * (STORY-API-010, ARCHITECTURE.md "Account access, credentials and deletion").
 *
 * <p>Carries nothing secret. The session identifier stays in the HttpOnly cookie and the GW2 key is
 * not echoed. The backend-verified account GUID is exposed only as a browser preference namespace
 * (STORY-MAT-004); it is neither authentication nor authorization evidence.
 *
 * @param accountId     the backend-verified stable account GUID, never derived from the raw key
 * @param accessContext the non-secret identifier bound to this exact session, to be sent back in
 *                      {@code X-Account-Context}; a consistency assertion, never a credential
 * @param expiresAt     the session's absolute expiry, so the browser can renew rather than guess
 * @param grants        the effective grants of the key that proved this session
 * @param accountName   the proving account's display name from {@code /v2/account}, or null; never stored
 * @param visitor       {@code NEW}, {@code RETURNING_FRESH} or {@code RETURNING_STALE} for a session start;
 *                      null for a renewal (not a visit) or when the saved state could not be read
 * @param refreshTaskId the account refresh started or joined at session start, or null
 */
public record SessionAccessResponse(String accountId, String accessContext, Instant expiresAt, List<String> grants,
                                    String accountName, String visitor, String refreshTaskId) {

    /** A context with no visit information, as in a renewal or a fixture session. */
    public static SessionAccessResponse of(AccountContext context) {
        return of(context, null, null);
    }

    /** The one mapping from a resolved context to its body, with grants sorted for a stable shape. */
    public static SessionAccessResponse of(AccountContext context, String visitor, String refreshTaskId) {
        return new SessionAccessResponse(context.accountId(), context.accessContext(), context.expiresAt(),
                context.grants().stream().map(AccountGrant::apiName).sorted().toList(), context.accountName(),
                visitor, refreshTaskId);
    }
}
