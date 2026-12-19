package infra.ops;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import api.Gw2ApiRequestRecorder;
import api.MutableClock;
import application.ops.ForegroundActivityTracker;
import application.ops.OperationalHistoryService;
import domain.ops.Gw2ApiMinute;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class Gw2ApiHistoryFilesTest {
    @TempDir Path dir;

    @AfterEach
    void restoreClock() { Gw2ApiRequestRecorder.resetForTest(Clock.systemUTC()); }

    private static Gw2ApiMinute minute(String start, String endpoint) {
        return new Gw2ApiMinute(Instant.parse(start), endpoint, 3, 2, 1, 0, 42, 5);
    }

    private List<String> names() throws Exception {
        try (Stream<Path> s = Files.list(dir)) { return s.map(p -> p.getFileName().toString()).sorted().toList(); }
    }

    @Test
    void fileNameHeaderAndRowsAndNoQueryOrId() throws Exception {
        new Gw2ApiHistoryFiles(dir).append(List.of(minute("2026-12-15T10:05:00Z", "commerce"),
                minute("2026-12-15T10:05:00Z", "items")));
        assertEquals(List.of("gw2api-2026-12-15.csv"), names());
        assertEquals(List.of(
                "schema_version,minute_start_utc,endpoint,requests,ok,rate_limited,errors,elapsed_ms_max,not_found",
                "2,2026-12-15T10:05:00Z,commerce,3,2,1,0,42,5",
                "2,2026-12-15T10:05:00Z,items,3,2,1,0,42,5"),
                Files.readAllLines(dir.resolve("gw2api-2026-12-15.csv")));
    }

    @Test
    void secondAppendAddsRowsWithoutAnotherHeader() throws Exception {
        var files = new Gw2ApiHistoryFiles(dir);
        files.append(List.of(minute("2026-12-15T10:05:00Z", "commerce")));
        files.append(List.of(minute("2026-12-15T10:06:00Z", "commerce")));
        assertEquals(3, Files.readAllLines(dir.resolve("gw2api-2026-12-15.csv")).size());
    }

    @Test
    void appendingToAFileWithTheOldHeaderAddsNoSecondHeaderAndWritesNineFieldRows() throws Exception {
        Path file = dir.resolve("gw2api-2026-12-15.csv");
        String oldHeader = "schema_version,minute_start_utc,endpoint,requests,ok,rate_limited,errors,elapsed_ms_max";
        Files.writeString(file, oldHeader + "\n1,2026-12-15T09:00:00Z,items,3,2,1,0,42\n");
        new Gw2ApiHistoryFiles(dir).append(List.of(minute("2026-12-15T10:05:00Z", "items")));
        List<String> lines = Files.readAllLines(file);
        assertEquals(3, lines.size());
        assertEquals(1, lines.stream().filter(l -> l.startsWith("schema_version,")).count());
        assertTrue(lines.get(2).startsWith("2,"));
        assertEquals(9, lines.get(2).split(",").length);
    }

    @Test
    void keepsOnlyTheNewest30DayFiles() throws Exception {
        var files = new Gw2ApiHistoryFiles(dir);
        for (int d = 0; d < 32; d++) {
            files.append(List.of(new Gw2ApiMinute(Instant.parse("2026-11-01T10:00:00Z").plus(Duration.ofDays(d)),
                    "items", 1, 1, 0, 0, 1, 0)));
        }
        List<String> names = names();
        assertEquals(30, names.size());
        assertEquals("gw2api-2026-11-03.csv", names.get(0));
        assertEquals("gw2api-2026-12-02.csv", names.get(29));
    }

    @Test
    void ceilingDeletesOldestDaysFirstAndNeverExceedsIt() throws Exception {
        var files = new Gw2ApiHistoryFiles(dir, 30, 600);
        for (int d = 0; d < 10; d++) {
            files.append(List.of(new Gw2ApiMinute(Instant.parse("2026-12-01T10:00:00Z").plus(Duration.ofDays(d)),
                    "items", 1, 1, 0, 0, 1, 0)));
        }
        long total = 0;
        for (String n : names()) total += Files.size(dir.resolve(n));
        assertTrue(total <= 600, "total " + total);
        assertTrue(names().contains("gw2api-2026-12-10.csv"));
        assertFalse(names().contains("gw2api-2026-12-01.csv"));
    }

    @Test
    void activityFilesAndIndexAreLeftAlone() throws Exception {
        Files.writeString(dir.resolve("activity-2020-01-01.csv"), "x");
        Files.writeString(dir.resolve("activity-index"), "y");
        var files = new Gw2ApiHistoryFiles(dir, 1, 600);
        files.append(List.of(minute("2026-12-14T10:00:00Z", "items")));
        files.append(List.of(minute("2026-12-15T10:00:00Z", "items")));
        assertEquals(List.of("activity-2020-01-01.csv", "activity-index", "gw2api-2026-12-15.csv"), names());
    }

    @Test
    void flushWritesClosedMinutesOnlyAndActivityFilesKeepTheirSchema() throws Exception {
        var clock = new MutableClock(Instant.parse("2026-12-15T10:00:10Z"));
        Gw2ApiRequestRecorder.resetForTest(clock);
        var service = new OperationalHistoryService(clock, new ForegroundActivityTracker(clock),
                new SparseActivityStore(dir, clock), new Gw2ApiHistoryFiles(dir));
        Gw2ApiRequestRecorder.timed("items", () -> 200, Integer::intValue);
        service.flush();
        assertEquals(List.of(), names(), "the open minute is not written");
        clock.advance(Duration.ofMinutes(1));
        service.flush();
        assertEquals(List.of("gw2api-2026-12-15.csv"), names());
        assertTrue(Files.readAllLines(dir.resolve("gw2api-2026-12-15.csv")).get(1)
                .matches("2,2026-12-15T10:00:00Z,items,1,1,0,0,\\d+,0"));
    }
}
