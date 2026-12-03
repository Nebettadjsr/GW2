package web;

import application.ItemOrderBookService;
import domain.tp.OrderBook;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP contract of the account-free order-book read and its non-blocking refresh demand. */
class ItemOrderBookApiControllerTest {

    private static OrderBook.Stored stored(int id, boolean fresh, boolean empty) {
        OrderBook book = empty ? OrderBook.none(id)
                : new OrderBook(id, List.of(40L, 100L), List.of(90, 80), List.of(300L, 500L), List.of(100, 110), false);
        return new OrderBook.Stored(book, Instant.parse("2026-12-03T10:00:00Z"), fresh);
    }

    private MockMvc mvc(Map<Integer, OrderBook.Stored> store, List<Integer> demanded) {
        ItemOrderBookService service = new ItemOrderBookService((ids, now) -> store, demanded::addAll);
        return MockMvcBuilders.standaloneSetup(new ItemOrderBookApiController(service))
                .setControllerAdvice(new ItemReadApiExceptionHandler()).build();
    }

    @Test
    void returnsBothSidesInApiOrderAndDemandsNothingForFreshBooks() throws Exception {
        List<Integer> demanded = new ArrayList<>();
        mvc(Map.of(19721, stored(19721, true, false)), demanded)
                .perform(get("/api/items/order-books").param("ids", "19721"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.books[0].itemId").value(19721))
                .andExpect(jsonPath("$.books[0].state").value("READY"))
                .andExpect(jsonPath("$.books[0].fresh").value(true))
                .andExpect(jsonPath("$.books[0].sells[0].unitPrice").value(100))
                .andExpect(jsonPath("$.books[0].sells[0].cumulativeQuantity").value(300))
                .andExpect(jsonPath("$.books[0].sells[1].unitPrice").value(110))
                .andExpect(jsonPath("$.books[0].buys[0].unitPrice").value(90))
                .andExpect(jsonPath("$.books[0].buys[1].cumulativeQuantity").value(100));
        assertEquals(List.of(), demanded);
    }

    @Test
    void marksMissingAndEmptyBooksAndDemandsMissingAndStaleOnes() throws Exception {
        List<Integer> demanded = new ArrayList<>();
        mvc(Map.of(24277, stored(24277, false, false), 5, stored(5, true, true)), demanded)
                .perform(get("/api/items/order-books").param("ids", "19721,24277,5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.books[0].state").value("MISSING"))
                .andExpect(jsonPath("$.books[0].sells").isEmpty())
                .andExpect(jsonPath("$.books[1].state").value("READY"))
                .andExpect(jsonPath("$.books[1].fresh").value(false))
                .andExpect(jsonPath("$.books[2].state").value("EMPTY"));
        assertEquals(List.of(19721, 24277), demanded);
    }

    @Test
    void aFailingRefreshDemandNeverBlocksTheAnswer() throws Exception {
        ItemOrderBookService service = new ItemOrderBookService((ids, now) -> Map.of(),
                ids -> { throw new IllegalStateException("busy"); });
        MockMvcBuilders.standaloneSetup(new ItemOrderBookApiController(service))
                .setControllerAdvice(new ItemReadApiExceptionHandler()).build()
                .perform(get("/api/items/order-books").param("ids", "19721"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.books[0].state").value("MISSING"));
    }

    @Test
    void rejectsBadIdsAndReportsAnUnreadableStoreAsUnavailable() throws Exception {
        MockMvc ok = mvc(Map.of(), new ArrayList<>());
        for (String bad : new String[] {"", "abc", "0", "1,1", "99999999999", "1,2,3,4,5,6,7,8,9,10,11"}) {
            ok.perform(get("/api/items/order-books").param("ids", bad)).andExpect(status().isBadRequest());
        }
        ItemOrderBookService broken = new ItemOrderBookService((ids, now) -> { throw new java.sql.SQLException("down"); },
                ids -> { });
        MockMvcBuilders.standaloneSetup(new ItemOrderBookApiController(broken))
                .setControllerAdvice(new ItemReadApiExceptionHandler()).build()
                .perform(get("/api/items/order-books").param("ids", "19721"))
                .andExpect(status().isServiceUnavailable());
    }
}
