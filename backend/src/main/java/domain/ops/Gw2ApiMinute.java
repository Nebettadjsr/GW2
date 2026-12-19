package domain.ops;

import java.time.Instant;

/** Outbound GW2 API requests of one closed UTC minute and one endpoint group (never a path, id, key or account). */
public record Gw2ApiMinute(Instant minuteStartUtc, String endpoint, long requests, long ok, long rateLimited,
                           long errors, long elapsedMsMax, long notFound) {}
