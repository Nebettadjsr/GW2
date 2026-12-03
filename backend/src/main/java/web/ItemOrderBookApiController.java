package web;

import application.DataStoreException;
import application.ItemOrderBookService;
import domain.tp.OrderBook;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import web.dto.ItemOrderBooksResponse;
import web.dto.ItemOrderBooksResponse.Level;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Account-free read of the shared order-book store for fixed-item pages (Ecto Salvage). */
@RestController
@RequestMapping("/api/items")
public class ItemOrderBookApiController {
    private final ItemOrderBookService service;

    public ItemOrderBookApiController(ItemOrderBookService service) { this.service = service; }

    @GetMapping(path = "/order-books", produces = MediaType.APPLICATION_JSON_VALUE)
    public ItemOrderBooksResponse orderBooks(@RequestParam("ids") String ids) throws DataStoreException {
        Set<Integer> requested = parseIds(ids);
        Map<Integer, OrderBook.Stored> stored = service.books(requested);
        List<ItemOrderBooksResponse.Book> books = new ArrayList<>();
        for (int id : requested) {
            OrderBook.Stored s = stored.get(id);
            if (s == null) {
                books.add(new ItemOrderBooksResponse.Book(id, "MISSING", false, List.of(), List.of()));
                continue;
            }
            OrderBook b = s.book();
            books.add(new ItemOrderBooksResponse.Book(id, b.noListings() ? "EMPTY" : "READY", s.fresh(),
                    levels(b.sellPrices(), b.sellCumulative()), levels(b.buyPrices(), b.buyCumulative())));
        }
        return new ItemOrderBooksResponse(books);
    }

    private static List<Level> levels(List<Integer> prices, List<Long> cumulative) {
        List<Level> out = new ArrayList<>();
        for (int i = 0; i < prices.size(); i++) out.add(new Level(prices.get(i), cumulative.get(i)));
        return out;
    }

    private static Set<Integer> parseIds(String ids) {
        if (ids == null || ids.isBlank()) throw new ApiValidationException("ids is required");
        String[] values = ids.split(",", -1);
        if (values.length > 10) throw new ApiValidationException("At most 10 item IDs are accepted");
        Set<Integer> distinct = new LinkedHashSet<>();
        for (String value : values) {
            if (!value.matches("[1-9][0-9]{0,9}")) throw new ApiValidationException("ids must contain positive decimal item IDs");
            try {
                distinct.add(Integer.parseInt(value));
            } catch (NumberFormatException tooLarge) {
                throw new ApiValidationException("ids must contain positive decimal item IDs");
            }
        }
        if (distinct.size() != values.length) throw new ApiValidationException("ids must not repeat item IDs");
        return distinct;
    }
}
