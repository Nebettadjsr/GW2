package application.ops;

import api.Gw2ApiRequestRecorder;
import domain.ops.ForegroundAccounts;
import domain.ops.Gw2ApiHistoryStore;
import domain.ops.HistoryStore;
import domain.ops.MinuteBucket;
import domain.ops.RouteGroup;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * The collection facade of STORY-OPS-001: request observation, foreground activity and the once-per-minute
 * flush into bounded history. Telemetry never throws to the caller, so a business request cannot fail on it.
 */
public final class OperationalHistoryService {
    private final ForegroundActivityTracker activity;
    private final RequestAggregator aggregator;
    private final HistoryStore store;
    private final Gw2ApiHistoryStore gw2ApiStore;

    public OperationalHistoryService(Clock clock, ForegroundActivityTracker activity, HistoryStore store) {
        this(clock, activity, store, null);
    }

    /** With a non-null {@code gw2ApiStore}, each flush also drains the closed outbound GW2 API minutes into it. */
    public OperationalHistoryService(Clock clock, ForegroundActivityTracker activity, HistoryStore store,
                                     Gw2ApiHistoryStore gw2ApiStore) {
        this.activity = activity;
        this.aggregator = new RequestAggregator(clock, activity::snapshotAt);
        this.store = store;
        this.gw2ApiStore = gw2ApiStore;
    }

    /** In-memory only: bumps fixed counters and, for an eligible verified account, its activity timestamp. */
    public void observe(String method, String path, Optional<String> verifiedAccountId, int status,
                        boolean failedResponse, long elapsedNanos) {
        try {
            Optional<RouteGroup> group = RouteClassifier.classify(method, path);
            if (group.isEmpty()) return;
            aggregator.record(group.get(), status, failedResponse, elapsedNanos / 1_000);
            if (group.get().foreground() && verifiedAccountId.isPresent()) {
                try {
                    activity.record(UUID.fromString(verifiedAccountId.get().trim()));
                } catch (IllegalArgumentException notAGuid) {
                    // Not a verified GUID: not countable.
                }
            }
        } catch (RuntimeException telemetryFailure) {
            // Telemetry must never fail the request.
        }
    }

    public ForegroundAccounts currentActivity() { return activity.snapshot(); }

    /** The scheduled once-a-minute step: closes elapsed minutes (also without later traffic) and persists them. */
    public synchronized void flush() {
        try {
            for (MinuteBucket bucket : aggregator.drainClosed()) store.appendMinute(bucket);
        } catch (RuntimeException telemetryFailure) {
            // Persistence problems surface as an unavailable history state, never as a failed request.
        }
        if (gw2ApiStore == null) return;
        try {
            gw2ApiStore.append(Gw2ApiRequestRecorder.drainClosed());
        } catch (RuntimeException telemetryFailure) {
            // Telemetry must never fail the flush.
        }
    }

    public HistoryStore.Snapshot history() { return store.snapshot(); }
}
