package application;

import domain.tp.OrderBook;
import repo.tp.OrderBookRepository;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Account-free read of the shared order-book store (DOMAIN_SPEC.md 20.1) for pages that price a fixed item
 * along the book, such as Ecto Salvage. Missing or stale books are demanded through the ordinary ten-minute
 * refresh and never awaited: the answer is whatever is stored now.
 */
public class ItemOrderBookService {

    @FunctionalInterface
    public interface BookReader { Map<Integer, OrderBook.Stored> read(Set<Integer> itemIds, Instant now) throws Exception; }

    @FunctionalInterface
    public interface RefreshDemand { void require(Collection<Integer> itemIds); }

    private final BookReader reader;
    private final RefreshDemand demand;

    public ItemOrderBookService(TradingPostRefreshCoordinator coordinator) {
        this(OrderBookRepository::loadStandalone, coordinator::requireOrderBooks);
    }

    public ItemOrderBookService(BookReader reader, RefreshDemand demand) {
        this.reader = reader;
        this.demand = demand;
    }

    /** The stored books of {@code itemIds}; an id never stored is absent from the result. */
    public Map<Integer, OrderBook.Stored> books(Set<Integer> itemIds) throws DataStoreException {
        Map<Integer, OrderBook.Stored> stored = DataStoreException.translate(() -> reader.read(itemIds, Instant.now()));
        Set<Integer> due = new TreeSet<>();
        for (Integer id : itemIds) {
            OrderBook.Stored s = stored.get(id);
            if (s == null || !s.fresh()) due.add(id);
        }
        if (!due.isEmpty()) {
            try {
                demand.require(due);
            } catch (RuntimeException admissionFailure) {
                // The refresh is a background help; the stored answer is still correct to return.
            }
        }
        return stored;
    }
}
