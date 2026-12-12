package application;

import application.access.AccountAccessService;
import application.access.AccountLifecycleGate;
import model.AccountScope;
import repo.AccountRegistryRepository;
import repo.Db;
import repo.FeedbackTicketRepository;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;

/**
 * Deletes one verified account's cached data (STORY-DELETE-001, UD-016: the database is a disposable
 * cache, so there is no backup, archive or export). The one exception is the account's feedback tickets:
 * they are user content, so they become tombstones without title, text or account link (ACCOUNT_DATA).
 *
 * <p>Order, all inside the account's exclusive lifecycle gate: refuse when refresh work is unfinished;
 * wait for already-admitted account operations to leave; one transaction takes the per-account writer
 * lock, tombstones the account's feedback tickets and deletes the registry root (everything
 * account-owned cascades); only after commit are the
 * coordinator's state cleared and every session of the GUID deletion-invalidated. On any failure the
 * gate reopens and neither sessions nor coordinator state are touched.
 */
public final class AccountDataDeletionService {

    public enum Result { DELETED, WORK_IN_PROGRESS, UNAVAILABLE, SESSION_INVALIDATED, SESSION_REQUIRED, CONTEXT_MISMATCH }

    /** The transactional deletion primitive; the default opens a real transaction. */
    @FunctionalInterface
    public interface Deleter {
        void delete(AccountScope scope) throws SQLException;
    }

    private final AccountAccessService access;
    private final ScopedAccountRefreshCoordinator coordinator;
    private final Deleter deleter;
    private java.util.function.Consumer<AccountScope> afterDelete = scope -> { };
    private java.util.function.Consumer<java.util.List<FeedbackTicketRepository.Image>> imageCleanup = images -> { };

    public AccountDataDeletionService(AccountAccessService access, ScopedAccountRefreshCoordinator coordinator) {
        this.access = access;
        this.coordinator = coordinator;
        this.deleter = this::deleteInTransaction;
    }

    public AccountDataDeletionService(AccountAccessService access, ScopedAccountRefreshCoordinator coordinator,
                                      Deleter deleter) {
        this.access = access;
        this.coordinator = coordinator;
        this.deleter = deleter;
    }

    /** Cleanup run after a committed deletion (for example dropping cached calculation results). */
    public AccountDataDeletionService withAfterDelete(java.util.function.Consumer<AccountScope> cleanup) {
        this.afterDelete = cleanup;
        return this;
    }

    /** Removes the feedback screenshot files of the deleted account's tickets once the deletion committed. */
    public AccountDataDeletionService withImageCleanup(
            java.util.function.Consumer<java.util.List<FeedbackTicketRepository.Image>> cleanup) {
        this.imageCleanup = cleanup;
        return this;
    }

    /** @param ownAdmissions shared gate admissions held by the calling request itself */
    public Result delete(AccountScope scope, int ownAdmissions) {
        return delete(scope, ownAdmissions, () -> true);
    }

    /**
     * @param stillAuthorized rechecked inside the exclusive point: a request that waited behind an
     *                        earlier deletion must not delete again on a session that deletion ended
     */
    public Result delete(AccountScope scope, int ownAdmissions, java.util.function.BooleanSupplier stillAuthorized) {
        return deleteResolving(scope, ownAdmissions,
                () -> stillAuthorized.getAsBoolean() ? application.access.AccountSessions.Outcome.AUTHENTICATED
                        : application.access.AccountSessions.Outcome.DELETION_INVALIDATED);
    }

    /**
     * Like {@link #delete(AccountScope, int, java.util.function.BooleanSupplier)} but the recheck
     * carries the real resolution, so only a committed deletion reports {@code SESSION_INVALIDATED};
     * a naturally ended session reports {@code SESSION_REQUIRED} and a context mismatch
     * {@code CONTEXT_MISMATCH}. Nothing is deleted on any denied recheck.
     */
    public Result deleteResolving(AccountScope scope, int ownAdmissions,
                                  java.util.function.Supplier<application.access.AccountSessions.Outcome> recheck) {
        AccountLifecycleGate.DeletionAttempt attempt = access.lifecycle().beginDeletion(
                scope.accountId(), () -> coordinator.hasUnfinishedWork(scope), ownAdmissions);
        switch (attempt.start()) {
            case WORK_IN_PROGRESS -> { return Result.WORK_IN_PROGRESS; }
            case TIMED_OUT -> { return Result.UNAVAILABLE; }
            case ENTERED -> { /* proceed */ }
        }
        try (var ignored = attempt.exclusive()) {
            switch (recheck.get()) {
                case AUTHENTICATED -> { /* proceed */ }
                case DELETION_INVALIDATED -> { return Result.SESSION_INVALIDATED; }
                case CONTEXT_MISMATCH -> { return Result.CONTEXT_MISMATCH; }
                case NO_SESSION, EXPIRED -> { return Result.SESSION_REQUIRED; }
            }
            try {
                deleter.delete(scope);
            } catch (SQLException | RuntimeException failure) {
                return Result.UNAVAILABLE;
            }
            coordinator.forgetAccount(scope);
            afterDelete.accept(scope);
            access.invalidateAccountSessions(scope.id());
            return Result.DELETED;
        }
    }

    private void deleteInTransaction(AccountScope scope) throws SQLException {
        java.util.List<FeedbackTicketRepository.Image> images;
        try (Connection con = Db.open()) {
            con.setAutoCommit(false);
            try {
                images = new FeedbackTicketRepository().tombstoneAccount(con, scope.accountId(), Instant.now());
                new AccountRegistryRepository().deleteAccount(con, scope);
                con.commit();
            } catch (SQLException | RuntimeException failure) {
                try { con.rollback(); } catch (SQLException suppressed) { failure.addSuppressed(suppressed); }
                throw failure;
            }
        }
        imageCleanup.accept(images);
    }
}
