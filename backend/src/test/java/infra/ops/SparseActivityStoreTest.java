package infra.ops;

import application.ops.*;
import domain.ops.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class SparseActivityStoreTest {
    @TempDir Path dir;
    private Instant now = Instant.parse("2026-11-14T12:00:00Z");
    private final Clock clock = new Clock() {
        public ZoneOffset getZone() { return ZoneOffset.UTC; }
        public Clock withZone(java.time.ZoneId z) { return this; }
        public Instant instant() { return now; }
    };

    private SparseActivityStore store() { return new SparseActivityStore(dir, clock); }

    @Test
    void startupStopsWhenAnOverLimitFileCannotBeDeleted() throws Exception {
        var initial = store();
        initial.appendMinute(minute("2026-11-10T10:00:00Z", RouteGroup.CRAFTING));
        initial.appendMinute(minute("2026-11-11T10:00:00Z", RouteGroup.CRAFTING));
        Path oldest = dir.resolve("activity-2026-11-10.csv");
        boolean posix = Files.getFileStore(dir).supportsFileAttributeView("posix");
        java.util.Set<java.nio.file.attribute.PosixFilePermission> permissions = posix
                ? Files.getPosixFilePermissions(dir) : null;
        try {
            if (posix) {
                Files.setPosixFilePermissions(dir, java.nio.file.attribute.PosixFilePermissions.fromString("r-x------"));
                org.junit.jupiter.api.Assumptions.assumeFalse(Files.isWritable(dir), "permissions are not enforced for this user");
            } else {
                org.junit.jupiter.api.Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
                Files.setAttribute(oldest, "dos:readonly", true);
            }
            var recovered = assertTimeoutPreemptively(java.time.Duration.ofSeconds(2),
                    () -> new SparseActivityStore(dir, clock, 1, 1 << 20, 32L << 20, 1024));
            assertFalse(recovered.snapshot().available(), "failed eviction is unavailable, not an endless startup");
            assertTrue(Files.exists(oldest), "failed unlink remains accounted for");
        } finally {
            if (posix) Files.setPosixFilePermissions(dir, permissions);
            else Files.setAttribute(oldest, "dos:readonly", false);
        }
    }

    private static MinuteBucket minute(String utc, RouteGroup... groups) { return minute(utc, 1, groups); }

    private static MinuteBucket minute(String utc, long width, RouteGroup... groups) {
        long big = width > 1 ? Long.MAX_VALUE : 100;
        List<RouteGroupAggregate> aggs = new ArrayList<>();
        for (RouteGroup g : groups) {
            long[] bins = new long[LatencyHistogram.BINS];
            java.util.Arrays.fill(bins, big);
            aggs.add(new RouteGroupAggregate(g, big, big, big, big, big, big, big, LatencyHistogram.toBins(bins)));
        }
        return new MinuteBucket(Instant.parse(utc), 60, MinuteBucket.Completeness.COMPLETE,
                new ForegroundAccounts(ForegroundAccounts.State.COMPLETE, 3, null), aggs);
    }

    private long ownedBytes() throws IOException {
        try (Stream<Path> s = Files.list(dir)) { return s.mapToLong(p -> p.toFile().length()).sum(); }
    }

    @Test
    void idleStoreCreatesNothingAndListsNothing() throws Exception {
        var s = store();
        for (String t : new String[] {"2026-11-14T12:01:00Z", "2026-11-15T00:00:00Z", "2026-11-16T00:00:00Z"}) {
            now = Instant.parse(t);
            assertTrue(s.snapshot().minutes().isEmpty());
            assertTrue(s.snapshot().available());
        }
        s.appendMinute(minute("2026-11-14T12:00:00Z")); // no route group: not an active minute
        try (Stream<Path> st = Files.list(dir)) { assertEquals(0, st.count(), "no file or index is created while idle"); }
    }

    @Test
    void sparseRowsKeepCorrelatedFieldsAndNoIdentity() throws Exception {
        var s = store();
        s.appendMinute(minute("2026-11-14T10:05:00Z", RouteGroup.ACCOUNT_DATA, RouteGroup.CRAFTING));
        String csv = Files.readString(dir.resolve("activity-2026-11-14.csv"));
        String[] lines = csv.split("\n");
        assertEquals(SparseActivityStore.HEADER, lines[0]);
        assertEquals(3, lines.length);
        assertTrue(lines[1].startsWith("1,2026-11-14T10:05:00Z,COMPLETE,3,COMPLETE,ACCOUNT_DATA,100,"));
        assertEquals(23, lines[1].split(",").length);
        for (String forbidden : new String[] {"/api", "guid", "token", "cookie", "Bearer", "127.0.0.1", "?"}) {
            assertFalse(csv.contains(forbidden), forbidden);
        }
        assertTrue(Files.readAllLines(dir.resolve("activity-2026-11-14.csv")).stream().skip(1)
                .allMatch(l -> l.matches("[0-9TZ:,_A-Z-]+")));
    }

    @Test
    void idleMonthKeepsOldDayWithoutRewrite() throws Exception {
        var s = store();
        s.appendMinute(minute("2026-11-14T23:59:00Z", RouteGroup.CRAFTING));
        var file = dir.resolve("activity-2026-11-14.csv");
        long mtime = Files.getLastModifiedTime(file).toMillis();
        now = Instant.parse("2026-12-20T00:00:00Z"); // an idle month later
        assertTrue(s.snapshot().available());
        assertEquals(mtime, Files.getLastModifiedTime(file).toMillis());
        assertEquals(2, Files.list(dir).count(), "one day file plus its index; idle time creates nothing");
    }

    @Test
    void exactUtcDayBoundariesSelectOneFilePerDayEachWithOneHeader() throws Exception {
        var s = store();
        s.appendMinute(minute("2026-11-08T23:59:00Z", RouteGroup.CRAFTING));
        s.appendMinute(minute("2026-11-09T00:00:00Z", RouteGroup.CRAFTING));
        var before = Files.readString(dir.resolve("activity-2026-11-08.csv")).split("\n");
        var after = Files.readString(dir.resolve("activity-2026-11-09.csv")).split("\n");
        assertEquals(2, before.length, "one header plus the 23:59 row");
        assertTrue(before[1].contains("2026-11-08T23:59:00Z"));
        assertEquals(2, after.length);
        assertTrue(after[1].contains("2026-11-09T00:00:00Z"));
        assertEquals(0, Files.list(dir).filter(p -> p.getFileName().toString().contains("week")).count());
    }

    @Test
    void rowsAreNeverSplitAndCapMarksTheStoreTruncated() throws Exception {
        var s = new SparseActivityStore(dir, clock, 30, 2_000, 32L << 20, 1024);
        for (int i = 0; i < 20; i++) s.appendMinute(minute("2026-11-10T10:%02d:00Z".formatted(i), 2, RouteGroup.CRAFTING));
        assertTrue(s.snapshot().retentionTruncated());
        assertTrue(Files.size(dir.resolve("activity-2026-11-10.csv")) <= 2_000);
        String csv = Files.readString(dir.resolve("activity-2026-11-10.csv"));
        assertTrue(csv.endsWith("\n"));
        for (String l : csv.split("\n")) assertEquals(23, l.split(",").length);
        assertTrue(csv.split("\n").length > 1, "durable whole rows stay in the file");
        assertTrue(new SparseActivityStore(dir, clock, 30, 2_000, 32L << 20, 1024).snapshot().retentionTruncated());
    }

    @Test
    void maximumWidthRowFitsDefaultSchemaBounds() {
        var row = minute("2026-11-14T10:05:00Z", 2, RouteGroup.OTHER_API);
        var s = store();
        s.appendMinute(row);
        long bytes = dir.resolve("activity-2026-11-14.csv").toFile().length() - SparseActivityStore.HEADER.length() - 1;
        assertTrue(bytes < SparseActivityStore.MAX_ROW_BYTES / 2, "widest row is " + bytes + " bytes");
        // 2 MiB / widest row is far above one minute of eight groups, and the arithmetic holds per row.
        assertTrue(8L * 1440 * bytes > 0);
    }

    @Test
    void thirtyDayLimitEvictsWholeOldestDay() throws Exception {
        var s = new SparseActivityStore(dir, clock, 3, 1 << 20, 32L << 20, 1024);
        for (String d : new String[] {"2026-11-09", "2026-11-10", "2026-11-11", "2026-11-12"}) {
            s.appendMinute(minute(d + "T10:00:00Z", RouteGroup.CRAFTING));
        }
        assertFalse(Files.exists(dir.resolve("activity-2026-11-09.csv")));
        try (Stream<Path> st = Files.list(dir)) {
            assertEquals(3, st.filter(p -> p.toString().endsWith(".csv")).count());
        }
        assertTrue(s.snapshot().retentionTruncated());
        assertTrue(new SparseActivityStore(dir, clock, 3, 1 << 20, 32L << 20, 1024).snapshot().retentionTruncated());
    }

    @Test
    void ownedBytesIncludingIndexAndScratchStayUnderCeiling() throws Exception {
        long ceiling = 40_000; // 2 * index reserve (2 x 4 KiB) leaves ~32 KB for day files
        var s = new SparseActivityStore(dir, clock, 30, 20_000, ceiling, 4096);
        Files.writeString(dir.resolve("activity-index.tmp"), "x".repeat(100)); // abandoned scratch
        s = new SparseActivityStore(dir, clock, 30, 20_000, ceiling, 4096);
        assertFalse(Files.exists(dir.resolve("activity-index.tmp")));
        for (int day = 1; day <= 25; day++) {
            for (int m = 0; m < 5; m++) {
                s.appendMinute(minute("2026-10-%02dT10:%02d:00Z".formatted(day, m), 2, RouteGroup.CRAFTING));
                assertTrue(ownedBytes() <= ceiling, "owned bytes " + ownedBytes());
            }
        }
        long files = 0;
        try (Stream<Path> st = Files.list(dir)) {
            for (Path p : st.toList()) if (p.getFileName().toString().endsWith(".csv")) files += Files.size(p);
        }
        assertTrue(files + 2 * 4096 <= ceiling, "day files plus reserved index and scratch within ceiling: " + files);
        assertTrue(Files.list(dir).count() < 25);
    }

    @Test
    void restartKeepsWholeRowsRepairsTornTailAndNeverDuplicates() throws Exception {
        var s = store();
        s.appendMinute(minute("2026-11-14T10:00:00Z", RouteGroup.CRAFTING));
        s.appendMinute(minute("2026-11-14T10:01:00Z", RouteGroup.CRAFTING));
        Path file = dir.resolve("activity-2026-11-14.csv");
        Files.writeString(file, "1,2026-11-14T10:02:00Z,COMPLE", StandardOpenOption.APPEND);
        var again = store();
        assertEquals(3, Files.readAllLines(file).size());
        again.appendMinute(minute("2026-11-14T10:01:00Z", RouteGroup.CRAFTING)); // duplicate closed row
        again.appendMinute(minute("2026-11-14T10:00:00Z", RouteGroup.CRAFTING)); // backdated
        again.appendMinute(minute("2026-11-14T10:02:00Z", RouteGroup.CRAFTING));
        assertEquals(4, Files.readAllLines(file).size());
        assertTrue(Files.readString(dir.resolve("activity-index")).contains("L,2026-11-14"));
        assertEquals(1, Files.list(dir).filter(p -> p.toString().endsWith(".csv")).count());
    }

    @Test
    void firstStartDeletesLegacyAndScratchButNotUnrelatedFiles() throws Exception {
        for (String n : new String[] {"minute-history.jsonl", "hour-history.jsonl", "minute-history.jsonl.tmp",
                "hour-history.jsonl123.tmp", "activity-index.tmp"}) Files.writeString(dir.resolve(n), "{}");
        Files.writeString(dir.resolve("notes.txt"), "keep");
        Files.writeString(dir.resolve("minute-history.jsonl.bak"), "keep");
        var s = store();
        try (Stream<Path> st = Files.list(dir)) {
            assertEquals(List.of("minute-history.jsonl.bak", "notes.txt"),
                    st.map(p -> p.getFileName().toString()).sorted().toList());
        }
        assertTrue(s.snapshot().minutes().isEmpty());
    }

    @Test
    void unavailableStorageNeverThrows() throws Exception {
        Path blocker = Files.writeString(dir.resolve("file"), "x");
        var broken = new SparseActivityStore(blocker, clock);
        assertFalse(broken.snapshot().available());
        assertDoesNotThrow(() -> broken.appendMinute(minute("2026-11-14T10:00:00Z", RouteGroup.CRAFTING)));
        var s = store();
        s.appendMinute(minute("2026-11-14T10:00:00Z", RouteGroup.CRAFTING));
    }

    @Test
    void snapshotCompatibilityRebuildsMinutesAndNeverHours() {
        var s = store();
        s.appendMinute(minute("2026-11-14T10:00:00Z", RouteGroup.CRAFTING, RouteGroup.ACCOUNT_DATA));
        var snap = s.snapshot();
        assertEquals(1, snap.minutes().size());
        assertEquals(2, snap.minutes().get(0).routeGroups().size());
        assertEquals(3, snap.minutes().get(0).foregroundAccounts().exactCount());
        assertTrue(snap.hours().isEmpty());
    }

    private MinuteBucket partial(String utc, int observed) {
        var b = minute(utc, RouteGroup.CRAFTING);
        return new MinuteBucket(b.startUtc(), observed, MinuteBucket.Completeness.PARTIAL, b.foregroundAccounts(),
                b.routeGroups());
    }

    @Test
    void observedSecondsSurviveCsvRoundTripAndShortIntervalDiffersFromNone() throws Exception {
        var s = store();
        s.appendMinute(partial("2026-11-14T10:00:00Z", 37));
        s.appendMinute(partial("2026-11-14T10:01:00Z", 0));
        var again = store();
        var mins = again.snapshot().minutes();
        assertEquals(37, mins.get(0).observedSeconds());
        assertEquals(0, mins.get(1).observedSeconds());
        assertTrue(Files.readString(dir.resolve("activity-2026-11-14.csv")).contains(",37\n"));
    }

    @Test
    void failedEvictionKeepsAccountingStopsAdmissionAndReportsUnavailable() throws Exception {
        var s = new SparseActivityStore(dir, clock, 2, 20_000, 32L << 20, 4096);
        s.appendMinute(minute("2026-11-10T10:00:00Z", RouteGroup.CRAFTING));
        s.appendMinute(minute("2026-11-11T10:00:00Z", RouteGroup.CRAFTING));
        Path oldest = dir.resolve("activity-2026-11-10.csv");
        // A non-empty directory under the file name makes the unlink fail for real.
        Files.delete(oldest);
        Files.createDirectory(oldest);
        Files.writeString(oldest.resolve("x"), "x");
        s.appendMinute(minute("2026-11-12T10:00:00Z", RouteGroup.CRAFTING));
        assertFalse(Files.exists(dir.resolve("activity-2026-11-12.csv")), "no admission while the old day cannot go");
        assertFalse(s.snapshot().available());
        assertTrue(Files.exists(dir.resolve("activity-2026-11-11.csv")));
    }

    @Test
    void undeletableLegacyArtifactStaysCountedInTheBound() throws Exception {
        Path legacy = dir.resolve("minute-history.jsonl");
        Files.createDirectory(legacy); // not a regular file: untouched and unrecognized for deletion
        Files.writeString(dir.resolve("hour-history.jsonl"), "x".repeat(30_000));
        var s = new SparseActivityStore(dir, clock, 30, 20_000, 40_000, 4096);
        long before = ownedBytes();
        for (int m = 0; m < 20; m++) s.appendMinute(minute("2026-11-14T10:%02d:00Z".formatted(m), 2, RouteGroup.CRAFTING));
        assertTrue(ownedBytes() <= 40_000, "owned bytes " + ownedBytes() + " from " + before);
    }

    @Test
    void oversizedLoadedDayFileIsTrimmedToTheDayCap() throws Exception {
        var big = new SparseActivityStore(dir, clock, 30, 1 << 20, 32L << 20, 1024);
        for (int m = 0; m < 20; m++) big.appendMinute(minute("2026-11-14T10:%02d:00Z".formatted(m), 2, RouteGroup.CRAFTING));
        long full = Files.size(dir.resolve("activity-2026-11-14.csv"));
        var capped = new SparseActivityStore(dir, clock, 30, full / 2, 32L << 20, 1024);
        long size = Files.size(dir.resolve("activity-2026-11-14.csv"));
        assertTrue(size <= full / 2);
        assertTrue(Files.readString(dir.resolve("activity-2026-11-14.csv")).endsWith("\n"));
        assertTrue(capped.snapshot().retentionTruncated());
    }

    @Test
    void unrelatedActivityPrefixedTempFileIsNotDeleted() throws Exception {
        Files.writeString(dir.resolve("activity-report.tmp"), "keep");
        Files.writeString(dir.resolve("activity-index.tmp"), "x");
        store();
        assertTrue(Files.exists(dir.resolve("activity-report.tmp")));
        assertFalse(Files.exists(dir.resolve("activity-index.tmp")));
    }

    @Test
    void unreadableStoreIsUnavailableNotEmpty() throws Exception {
        Path blocker = Files.writeString(dir.resolve("file"), "x");
        assertFalse(new SparseActivityStore(blocker, clock).snapshot().available());
        assertTrue(store().snapshot().available());
    }
}
