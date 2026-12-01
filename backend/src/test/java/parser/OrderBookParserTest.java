package parser;

import com.fasterxml.jackson.databind.ObjectMapper;
import domain.tp.OrderBook;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Parsing of a recorded {@code /v2/commerce/listings} response: two items present, a third requested but absent. */
class OrderBookParserTest {

    static String fixture() throws Exception {
        try (InputStream in = OrderBookParserTest.class.getResourceAsStream("/fixtures/commerce-listings-two-items.json")) {
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    @Test
    void convertsLevelsToCumulativeQuantitiesInApiOrder() throws Exception {
        Map<Integer, OrderBook> books = OrderBookParser.parseBatch(new ObjectMapper().readTree(fixture()),
                List.of(19700, 19721, 5));

        OrderBook a = books.get(19721);
        assertEquals(List.of(90, 80, 70), a.buyPrices());
        assertEquals(List.of(120L, 150L, 155L), a.buyCumulative());
        assertEquals(List.of(100, 110), a.sellPrices());
        assertEquals(List.of(10L, 260L), a.sellCumulative());
        assertFalse(a.noListings());

        OrderBook b = books.get(19700);
        assertTrue(b.buyPrices().isEmpty());
        assertEquals(List.of(7L), b.sellCumulative());
        assertFalse(b.noListings());
    }

    @Test
    void itemAbsentFromTheResponseIsStoredAsNoListings() throws Exception {
        Map<Integer, OrderBook> books = OrderBookParser.parseBatch(new ObjectMapper().readTree(fixture()),
                List.of(19721, 19700, 5));
        OrderBook absent = books.get(5);
        assertTrue(absent.noListings());
        assertTrue(absent.buyPrices().isEmpty() && absent.sellPrices().isEmpty());
        assertEquals(3, books.size());
    }
}
