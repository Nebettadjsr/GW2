package infra.ops;

import domain.ops.Gw2ApiHistoryStore;
import domain.ops.Gw2ApiMinute;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Sparse daily {@code gw2api-YYYY-MM-DD.csv} files next to the activity files: at most {@link #MAX_DAYS} files
 * and {@link #CEILING_BYTES} in total, oldest day deleted first. It never touches {@code activity-*}.
 */
public final class Gw2ApiHistoryFiles implements Gw2ApiHistoryStore {
    public static final int MAX_DAYS = 30;
    public static final long CEILING_BYTES = 8L * 1024 * 1024;
    public static final String HEADER =
            "schema_version,minute_start_utc,endpoint,requests,ok,rate_limited,errors,elapsed_ms_max,not_found";
    private static final Pattern DAY_FILE = Pattern.compile("gw2api-(\\d{4}-\\d{2}-\\d{2})\\.csv");

    private final Path dir;
    private final int maxDays;
    private final long ceilingBytes;

    public Gw2ApiHistoryFiles(Path directory) {
        this(directory, MAX_DAYS, CEILING_BYTES);
    }

    public Gw2ApiHistoryFiles(Path directory, int maxDays, long ceilingBytes) {
        this.dir = directory;
        this.maxDays = maxDays;
        this.ceilingBytes = ceilingBytes;
    }

    @Override
    public synchronized void append(List<Gw2ApiMinute> minutes) {
        TreeMap<LocalDate, StringBuilder> byDay = new TreeMap<>();
        for (Gw2ApiMinute m : minutes) {
            if (m.requests() <= 0) continue;
            byDay.computeIfAbsent(m.minuteStartUtc().atZone(ZoneOffset.UTC).toLocalDate(), d -> new StringBuilder())
                    .append("2,").append(m.minuteStartUtc()).append(',').append(m.endpoint()).append(',')
                    .append(m.requests()).append(',').append(m.ok()).append(',').append(m.rateLimited()).append(',')
                    .append(m.errors()).append(',').append(m.elapsedMsMax()).append(',').append(m.notFound())
                    .append('\n');
        }
        for (var e : byDay.entrySet()) {
            try {
                write(e.getKey(), e.getValue().toString());
            } catch (IOException | RuntimeException failure) {
                // Telemetry persistence problems never surface to a caller.
            }
        }
    }

    private void write(LocalDate date, String rows) throws IOException {
        Files.createDirectories(dir);
        restrict(dir, "rwx------");
        Path file = dir.resolve("gw2api-" + date + ".csv");
        boolean exists = Files.exists(file);
        byte[] data = ((exists ? "" : HEADER + "\n") + rows).getBytes(StandardCharsets.US_ASCII);
        TreeMap<LocalDate, Path> files = dayFiles();
        files.remove(date);
        while (!files.isEmpty() && (files.size() + 1 > maxDays || total(files) + size(file) + data.length > ceilingBytes)) {
            Files.deleteIfExists(files.pollFirstEntry().getValue());
        }
        if (size(file) + data.length > ceilingBytes) return;
        Files.write(file, data, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        if (!exists) restrict(file, "rw-------");
    }

    private TreeMap<LocalDate, Path> dayFiles() throws IOException {
        TreeMap<LocalDate, Path> files = new TreeMap<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(dir)) {
            for (Path p : entries) {
                var m = DAY_FILE.matcher(p.getFileName().toString());
                if (m.matches() && Files.isRegularFile(p)) {
                    try { files.put(LocalDate.parse(m.group(1)), p); } catch (RuntimeException ignored) { }
                }
            }
        }
        return files;
    }

    private static long total(TreeMap<LocalDate, Path> files) throws IOException {
        long sum = 0;
        for (Path p : files.values()) sum += size(p);
        return sum;
    }

    private static long size(Path p) throws IOException { return Files.exists(p) ? Files.size(p) : 0; }

    private static void restrict(Path path, String perms) {
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(perms));
        } catch (UnsupportedOperationException | IOException ignored) { /* non-POSIX filesystem */ }
    }
}
