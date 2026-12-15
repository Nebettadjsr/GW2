package domain.ops;

import java.util.List;

/** Port for the sparse outbound GW2 API history; implementations never throw to the caller. */
public interface Gw2ApiHistoryStore {
    void append(List<Gw2ApiMinute> minutes);
}
