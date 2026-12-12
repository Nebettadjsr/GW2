package infra.ops;

import application.ops.*;
import domain.ops.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** The service plus real sparse store under a fake clock: idle, long gaps, boundary closure and restart. */
class ActivityFlowTest {
    @TempDir Path dir;
    private Instant now = Instant.parse("2026-11-15T23:58:10Z"); // Sunday, last ISO-week minutes
    private final Clock clock = new Clock() {
        public ZoneOffset getZone() { return ZoneOffset.UTC; }
        public Clock withZone(java.time.ZoneId z) { return this; }
        public Instant instant() { return now; }
    };

    private OperationalHistoryService service() {
        var store = new SparseActivityStore(dir, clock);
        return new OperationalHistoryService(clock, new ForegroundActivityTracker(clock), store);
    }

    private long files() throws Exception { try (Stream<Path> s = Files.list(dir)) { return s.count(); } }

    @Test
    void idleProcessCrossesDayAndWeekWithNothingWritten() throws Exception {
        var svc = service();
        for (int i = 0; i < 3 * 24 * 60; i += 7) { now = now.plus(Duration.ofMinutes(7)); svc.flush(); }
        assertEquals(0, files());
        assertTrue(svc.history().minutes().isEmpty());
    }

    @Test
    void finalMinuteClosesWithoutLaterTrafficAndLongGapAddsOnlyItsOwnMinute() throws Exception {
        var svc = service();
        now = Instant.parse("2026-11-15T23:59:20Z");
        svc.observe("GET", "/api/crafting/x", Optional.empty(), 200, false, 5_000_000);
        assertEquals(0, files(), "the open minute is not persisted yet");
        now = Instant.parse("2026-11-16T00:00:30Z"); // past the UTC day boundary, no request
        svc.flush();
        assertTrue(Files.exists(dir.resolve("activity-2026-11-15.csv")));
        now = Instant.parse("2027-02-20T08:00:10Z"); // months later
        svc.observe("GET", "/api/crafting/x", Optional.empty(), 200, false, 5_000_000);
        now = now.plusSeconds(60);
        svc.flush();
        try (Stream<Path> s = Files.list(dir)) {
            assertEquals(2, s.filter(p -> p.toString().endsWith(".csv")).count(), "old day kept; one new day; nothing between");
        }
        String csv = Files.readString(dir.resolve("activity-2027-02-20.csv"));
        assertEquals(2, csv.split("\n").length, "header and the single active minute");
    }

    @Test
    void restartAfterCleanFlushDoesNotDuplicateOrBackfill() throws Exception {
        var svc = service();
        now = Instant.parse("2026-11-15T10:00:10Z");
        svc.observe("GET", "/api/crafting/x", Optional.empty(), 200, false, 1_000);
        now = now.plusSeconds(60);
        svc.flush();
        long size = Files.size(dir.resolve("activity-2026-11-15.csv"));
        now = now.plus(Duration.ofHours(5));
        var again = service();
        again.flush();
        assertEquals(size, Files.size(dir.resolve("activity-2026-11-15.csv")));
    }
}
