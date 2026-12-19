package api;

import domain.ops.Gw2ApiMinute;
import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;

/**
 * In-memory counter of outbound GW2 API requests per UTC minute and endpoint group (STORY-WEB-492). A static
 * holder because several senders own static HTTP clients. Every attempt counts, whatever the base URL.
 * Counting never throws and never changes the result of the call it wraps.
 */
public final class Gw2ApiRequestRecorder {
    public static final String ICONS = "icons";
    public static final String OTHER = "other";
    private static final Pattern GROUP = Pattern.compile("[a-z][a-z0-9_]{0,31}");

    /** One outbound call; may throw what the HTTP client throws. */
    @FunctionalInterface
    public interface Send<T> {
        T send() throws IOException, InterruptedException;
    }

    private record Key(Instant minute, String endpoint) implements Comparable<Key> {
        @Override public int compareTo(Key o) {
            int c = minute.compareTo(o.minute);
            return c != 0 ? c : endpoint.compareTo(o.endpoint);
        }
    }

    private static final class Counts {
        long requests;
        long ok;
        long rateLimited;
        long errors;
        long notFound;
        long elapsedMsMax;
    }

    private static final Map<Key, Counts> COUNTS = new TreeMap<>();
    private static volatile Clock clock = Clock.systemUTC();

    private Gw2ApiRequestRecorder() {}

    /** Endpoint group from the URL path only: the first segment after {@code /v2/}, {@code icons}, else {@code other}. */
    public static String endpointOf(String url) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            if (host != null && host.startsWith("render.")) return ICONS;
            String path = uri.getPath();
            if (path == null || !path.startsWith("/v2/")) return OTHER;
            String rest = path.substring(4);
            int slash = rest.indexOf('/');
            String group = slash < 0 ? rest : rest.substring(0, slash);
            return GROUP.matcher(group).matches() ? group : OTHER;
        } catch (RuntimeException e) {
            return OTHER;
        }
    }

    /** Runs the call, counts it with its status ({@code status} of the result) or as an error, and returns it unchanged. */
    public static <T> T timed(String endpoint, Send<T> call, ToIntFunction<T> status)
            throws IOException, InterruptedException {
        long start = System.nanoTime();
        T result;
        try {
            result = call.send();
        } catch (IOException | InterruptedException | RuntimeException | Error e) {
            record(endpoint, 0, System.nanoTime() - start);
            throw e;
        }
        int code;
        try {
            code = status.applyAsInt(result);
        } catch (RuntimeException e) {
            code = 0;
        }
        record(endpoint, code, System.nanoTime() - start);
        return result;
    }

    /** {@code status} 0 means no HTTP response (timeout or I/O failure). Never throws. */
    static void record(String endpoint, int status, long elapsedNanos) {
        try {
            Instant minute = clock.instant().truncatedTo(ChronoUnit.MINUTES);
            synchronized (COUNTS) {
                Counts c = COUNTS.computeIfAbsent(new Key(minute, endpoint), k -> new Counts());
                c.requests++;
                if (status >= 200 && status < 300) c.ok++;
                else if (status == 429) c.rateLimited++;
                else if (status == 404) c.notFound++;
                else c.errors++;
                c.elapsedMsMax = Math.max(c.elapsedMsMax, elapsedNanos / 1_000_000);
            }
        } catch (RuntimeException telemetryFailure) {
            // Telemetry must never fail the call.
        }
    }

    /** Removes and returns every minute before the current one, oldest first. */
    public static List<Gw2ApiMinute> drainClosed() {
        List<Gw2ApiMinute> out = new ArrayList<>();
        Instant current = clock.instant().truncatedTo(ChronoUnit.MINUTES);
        synchronized (COUNTS) {
            var it = COUNTS.entrySet().iterator();
            while (it.hasNext()) {
                var e = it.next();
                if (!e.getKey().minute().isBefore(current)) break;
                Counts c = e.getValue();
                out.add(new Gw2ApiMinute(e.getKey().minute(), e.getKey().endpoint(), c.requests, c.ok,
                        c.rateLimited, c.errors, c.elapsedMsMax, c.notFound));
                it.remove();
            }
        }
        return out;
    }

    /** Tests only: swaps the clock and clears all counts. */
    public static void resetForTest(Clock testClock) {
        synchronized (COUNTS) {
            COUNTS.clear();
            clock = testClock;
        }
    }
}
