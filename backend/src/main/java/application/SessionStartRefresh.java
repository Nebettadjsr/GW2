package application;

import application.access.AccountAccessService;
import application.access.AccountContext;
import application.access.AccountLifecycleGate;
import application.access.AccountOperation;
import application.access.AccountSessions;
import model.AccountScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import repo.AccountSourceStateRepository.SourceState;
import repo.AccountSyncStateRepository;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Decides at session start whether the player is new or returning and starts the one account refresh
 * that gets their data loading (STORY-CRAFT-461).
 *
 * <p>The refresh is the same {@code ACCOUNT_SYNC} the manual refresh submits, through
 * {@link ScopedAccountRefreshCoordinator}, limited to the sources the key's context permits. A
 * returning player with stale data gets it only when this account had no session start within the
 * freshness max-age, so lease lapses and extra tabs do not each trigger a fetch. Nothing here may
 * fail the session: every failure yields no task and is logged without the key.
 */
public class SessionStartRefresh {

    private static final Logger LOG = LoggerFactory.getLogger(SessionStartRefresh.class);
    private static final int REMEMBERED_ACCOUNTS = 10_000;
    private static final List<String> REFRESHED_SOURCES = List.of(AccountSyncStateRepository.BANK,
            AccountSyncStateRepository.MATERIALS, AccountSyncStateRepository.RECIPES,
            AccountSyncStateRepository.LUCK, AccountSyncStateRepository.CHARACTERS,
            AccountSyncStateRepository.WALLET);
    private static final Set<String> ALL_SOURCES = Set.of(AccountSyncStateRepository.BANK,
            AccountSyncStateRepository.MATERIALS, AccountSyncStateRepository.RECIPES,
            AccountSyncStateRepository.LUCK, AccountSyncStateRepository.CHARACTERS,
            AccountSyncStateRepository.WALLET, AccountSyncStateRepository.CHARACTER_EQUIPMENT_TABS,
            AccountSyncStateRepository.CHARACTER_BUILD_TABS);

    public enum Visitor { NEW, RETURNING_FRESH, RETURNING_STALE }

    /** Reads one account's saved source markers; a seam so the decision is testable and the web layer holds no connection and this class no JDBC. */
    @FunctionalInterface
    public interface StateReader {
        Map<String, SourceState> read(AccountScope scope, Set<String> sources) throws DataStoreException;
    }

    /** The visitor state and the refresh task to follow, or {@code null} for either. */
    public record Start(Visitor visitor, String refreshTaskId) {
        public static final Start NONE = new Start(null, null);
    }

    private final ScopedAccountRefreshCoordinator coordinator;
    private final StateReader states;
    private final Duration maxAge;
    private final Clock clock;

    /** Account to its last session start; access-ordered and bounded, in memory only. */
    private final Map<UUID, Instant> lastStart = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Instant> eldest) {
            return size() > REMEMBERED_ACCOUNTS;
        }
    };

    public SessionStartRefresh(ScopedAccountRefreshCoordinator coordinator, StateReader states,
                               Duration maxAge, Clock clock) {
        this.coordinator = coordinator;
        this.states = states;
        this.maxAge = maxAge;
        this.clock = clock;
    }

    /** Call after the session is installed and outside the lifecycle gate; never throws. */
    public Start start(AccountSessions.Issued issued, String apiKey) {
        AccountContext context = issued.context();
        Set<String> permitted = new LinkedHashSet<>();
        for (String source : REFRESHED_SOURCES) {
            AccountOperation operation = ScopedAccountRefreshCoordinator.operationFor(source);
            if (operation != null && context.permits(operation)) permitted.add(source);
        }
        UUID account = UUID.fromString(context.accountId());
        Visitor visitor;
        try {
            visitor = visitor(states.read(AccountScope.of(account), ALL_SOURCES), permitted);
        } catch (DataStoreException | RuntimeException e) {
            LOG.warn("Session start: saved account state unavailable ({})", e.getClass().getSimpleName());
            return Start.NONE;
        }
        boolean due = recordStart(account, visitor);
        if (visitor == Visitor.RETURNING_FRESH || permitted.isEmpty()) return new Start(visitor, null);
        if (!due) {
            // Throttled: start nothing, but let this session follow a refresh that is already running.
            return new Start(visitor, observable(context,
                    coordinator.activeTaskId(AccountScope.of(account)).orElse(null)));
        }
        return new Start(visitor, observable(context, submit(issued, apiKey, permitted)));
    }

    /** The task id only when this session may follow it (as the status route checks); otherwise null. */
    private String observable(AccountContext context, String taskId) {
        return taskId != null && coordinator.observe(context, taskId).isPresent() ? taskId : null;
    }

    private Visitor visitor(Map<String, SourceState> saved, Set<String> permitted) {
        if (saved.isEmpty()) return Visitor.NEW;
        Instant now = clock.instant();
        for (String source : permitted) {
            SourceState state = saved.get(source);
            if (AccountDataFreshnessPolicy.isStale(
                    Optional.ofNullable(state).map(SourceState::completedAt), now, maxAge)) {
                return Visitor.RETURNING_STALE;
            }
        }
        return Visitor.RETURNING_FRESH;
    }

    /** Records this session start; true when a refresh is due: a new player always, a stale one only when no session started for the account within max-age. */
    private synchronized boolean recordStart(UUID account, Visitor visitor) {
        Instant now = clock.instant();
        Instant previous = lastStart.put(account, now);
        return visitor == Visitor.NEW || previous == null || Duration.between(previous, now).compareTo(maxAge) > 0;
    }

    private String submit(AccountSessions.Issued issued, String apiKey, Set<String> sources) {
        try {
            return coordinator.require(issued.context(), issued.sessionId(), apiKey, sources,
                    new AccountAccessService.KeyedProof(issued.context())).taskId();
        } catch (ScopedAccountRefreshCoordinator.Rejected e) {
            LOG.warn("Session start: refresh not admitted ({})", e.reason());
        } catch (AccountLifecycleGate.Unavailable e) {
            LOG.warn("Session start: refresh not admitted (account busy)");
        } catch (RuntimeException e) {
            LOG.warn("Session start: refresh not submitted ({})", e.getClass().getSimpleName());
        }
        return null;
    }
}
