package application;

import domain.ops.ForegroundAccounts;
import repo.SharedDataSummaryRepository;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.function.Supplier;

/**
 * Owner-only shared-data and account-usage aggregates. Each dataset is read independently; a failed
 * query yields an explicit UNAVAILABLE state, never zero, and never a fabricated timestamp. It makes no
 * upstream call and writes nothing. Callers must authorize before invoking it.
 */
public class OwnerCatalogSummaryService {
    @FunctionalInterface
    public interface ConnectionSource { Connection open() throws SQLException; }

    /** AVAILABLE rows carry the figures; UNAVAILABLE rows carry only the state. */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS)
    public record Dataset(String state, Long storedRows, Long timestampedRows, Long unknownTimestampRows,
                          Instant oldestFetchedAt, Instant newestFetchedAt) {
        static Dataset of(SharedDataSummaryRepository.Coverage c) {
            return new Dataset("AVAILABLE", c.storedRows(), c.timestampedRows(), c.unknownTimestampRows(),
                    c.oldestFetchedAt(), c.newestFetchedAt());
        }
        static Dataset unavailable() { return new Dataset("UNAVAILABLE", null, null, null, null, null); }
    }

    /** {@code activeNow} is the in-memory five-minute estimate; it never depends on the database state. */
    public record Accounts(String state, Long totalAccounts, Long activeLast60Minutes,
                           ForegroundAccounts activeNow) {}

    public record Summary(Dataset items, Dataset recipes, Dataset tradingPostPrices, Accounts accounts) {}

    private interface Query<T> { T run(Connection con) throws SQLException; }

    private final ConnectionSource source;
    private final SharedDataSummaryRepository repository;
    private final Clock clock;
    private final Supplier<ForegroundAccounts> activeNow;

    /** Without an activity tracker the five-minute estimate is UNAVAILABLE, never zero. */
    public OwnerCatalogSummaryService(ConnectionSource source, SharedDataSummaryRepository repository, Clock clock) {
        this(source, repository, clock, ForegroundAccounts::unavailable);
    }

    public OwnerCatalogSummaryService(ConnectionSource source, SharedDataSummaryRepository repository, Clock clock,
                                      Supplier<ForegroundAccounts> activeNow) {
        this.source = source;
        this.repository = repository;
        this.clock = clock;
        this.activeNow = activeNow;
    }

    public Summary read() {
        Instant evaluatedAt = clock.instant();
        return new Summary(
                dataset(repository::items),
                dataset(repository::recipes),
                dataset(repository::tradingPostPrices),
                accounts(evaluatedAt));
    }

    private Dataset dataset(Query<SharedDataSummaryRepository.Coverage> q) {
        try (Connection con = source.open()) {
            return Dataset.of(q.run(con));
        } catch (SQLException | RuntimeException e) {
            return Dataset.unavailable();
        }
    }

    private Accounts accounts(Instant evaluatedAt) {
        ForegroundAccounts now = currentActivity();
        try (Connection con = source.open()) {
            var usage = repository.accounts(con, evaluatedAt);
            return new Accounts("AVAILABLE", usage.totalAccounts(), usage.activeLast60Minutes(), now);
        } catch (SQLException | RuntimeException e) {
            return new Accounts("UNAVAILABLE", null, null, now);
        }
    }

    private ForegroundAccounts currentActivity() {
        try {
            return activeNow.get();
        } catch (RuntimeException e) {
            return ForegroundAccounts.unavailable();
        }
    }
}
