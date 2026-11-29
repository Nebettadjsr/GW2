package web;

import application.CachedCraftingProfitService;
import application.CraftingProfitService;
import application.ScopedAccountRefreshCoordinator;
import craft.ForgeSettings;
import craft.Ingredient;
import craft.MysticForgeCatalog;
import craft.PriceQuote;
import craft.Recipe;
import craft.RecipeSource;
import jakarta.servlet.http.Cookie;
import model.AccountScope;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import repo.ItemRepository;
import repo.tp.TpPriceRepository;
import web.dto.MysticForgeDtos.Project;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * STORY-COV-015: decision branches and HTTP statuses of the Mystic Forge endpoints. Expected values are specified
 * from the documented contract (class Javadoc, ApiExceptionHandler contract, DOMAIN_SPEC price modes) and hand
 * computed in the comments, not taken from a run.
 */
class MysticForgeApiControllerBranchTest {

    // ---- POST /project over HTTP: statuses and bodies ----

    private interface Behaviour {
        CachedCraftingProfitService.ForgeProjectOutcome run(long target, ForgeSettings settings,
                CachedCraftingProfitService.KeyedAdmission keyed) throws Exception;
    }

    private static MockMvc mvc(Behaviour behaviour) {
        CachedCraftingProfitService service = new CachedCraftingProfitService(null, null, null, null, null, null, null, null) {
            @Override
            public ForgeProjectOutcome forgeProject(AccountScope scope, int recipeId, long target, ForgeSettings settings,
                                                    KeyedAdmission keyed, application.access.AccountContext readContext) throws Exception {
                return behaviour.run(target, settings, keyed);
            }
        };
        return MockMvcBuilders
                .standaloneSetup(new MysticForgeApiController(service, new web.access.AccountAccessHttp(""), null))
                .defaultRequest(AuthorizedRequests.defaultRequest())
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    private static MockHttpServletRequestBuilder req(String body) {
        return post("/api/mystic-forge/project").contentType("application/json").content(body);
    }

    private static CachedCraftingProfitService.ForgeProjectOutcome noResult() {
        return new CachedCraftingProfitService.ForgeProjectOutcome(null, false, null);
    }

    /** No source ever synchronized: 202 with an explicit "not yet available" plan, never an empty plan reading as "nothing needed". */
    @Test
    void noSynchronizedAccountDataIs202WithAnIncompleteNotYetAvailableBodyAndTheEchoedRequest() throws Exception {
        AtomicReference<Long> seenTarget = new AtomicReference<>();
        var m = mvc((t, s, k) -> { seenTarget.set(t); return noResult(); });
        // target omitted -> 1 (documented default); settings omitted -> DEFAULT (instant buy, own off, craft dailies, no promotions, reduce NO)
        m.perform(req("{\"recipeId\":-12}")).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.recipeId").value(-12))
                .andExpect(jsonPath("$.requestedTarget").value(1))
                .andExpect(jsonPath("$.complete").value(false))
                .andExpect(jsonPath("$.incompleteReason").value("account data not yet available"))
                .andExpect(jsonPath("$.guaranteedOutput").doesNotExist())
                .andExpect(jsonPath("$.shopping").isEmpty())
                .andExpect(jsonPath("$.settings.priceMode").value("INSTANT_BUY"))
                .andExpect(jsonPath("$.settings.useOwn").value(false))
                .andExpect(jsonPath("$.settings.daily").value("CRAFT"))
                .andExpect(jsonPath("$.settings.reduce").value("NO"));
        assertEquals(1L, seenTarget.get());
    }

    @Test
    void explicitMenuSettingsReachTheServiceAndAreEchoedExactly() throws Exception {
        AtomicReference<ForgeSettings> seen = new AtomicReference<>();
        var m = mvc((t, s, k) -> { seen.set(s); return noResult(); });
        m.perform(req("{\"recipeId\":-1,\"target\":5,\"priceMode\":\"BUY_ORDER\",\"useOwn\":true,\"valueOwn\":true,"
                        + "\"daily\":\"BUY\",\"promotions\":true,\"reduce\":\"TRADABLE\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.requestedTarget").value(5))
                .andExpect(jsonPath("$.settings.priceMode").value("BUY_ORDER"))
                .andExpect(jsonPath("$.settings.valueOwn").value(true))
                .andExpect(jsonPath("$.settings.daily").value("BUY"))
                .andExpect(jsonPath("$.settings.promotions").value(true))
                .andExpect(jsonPath("$.settings.reduce").value("TRADABLE"));
        assertEquals(new ForgeSettings(ForgeSettings.PriceMode.BUY_ORDER, true, true, ForgeSettings.DailyMode.BUY, true,
                ForgeSettings.ReduceMode.TRADABLE), seen.get());
    }

    /** Target range is 1..1_000_000_000 inclusive; the message names the range and nothing internal. */
    @Test
    void targetRangeBoundariesAreInclusiveAndTheRejectionNamesTheRange() throws Exception {
        AtomicReference<Long> seenTarget = new AtomicReference<>();
        var m = mvc((t, s, k) -> { seenTarget.set(t); return noResult(); });
        m.perform(req("{\"recipeId\":-1,\"target\":1000000000}")).andExpect(status().isAccepted());
        assertEquals(1_000_000_000L, seenTarget.get());
        seenTarget.set(null);
        m.perform(req("{\"recipeId\":-1,\"target\":1000000001}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("target must be between 1 and 1000000000"));
        m.perform(req("{\"recipeId\":-1,\"target\":-5}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("target must be between 1 and 1000000000"));
        assertNull(seenTarget.get(), "a rejected target never reaches the account work");
    }

    @Test
    void rejectedInputsCarryExactMessagesAndNoInternalDetail() throws Exception {
        var m = mvc((t, s, k) -> { throw new AssertionError("must not be reached"); });
        record Case(String body, String message) { }
        for (var c : List.of(
                new Case("{\"target\":1}", "recipeId is required"),
                new Case("{\"recipeId\":0}", "recipeId must identify a Mystic Forge recipe"),
                new Case("{\"recipeId\":7}", "recipeId must identify a Mystic Forge recipe"),
                new Case("{\"recipeId\":-1,\"priceMode\":\"WAIT\"}", "priceMode is not a supported value"),
                new Case("{\"recipeId\":-1,\"daily\":\"x\"}", "daily is not a supported value"),
                new Case("{\"recipeId\":-1,\"reduce\":\"ALL\"}", "reduce is not a supported value"))) {
            String body = m.perform(req(c.body())).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("INVALID_REQUEST"))
                    .andExpect(jsonPath("$.message").value(c.message()))
                    .andReturn().getResponse().getContentAsString();
            assertFalse(body.contains("Exception") || body.contains("\tat ") || body.contains("stackTrace"), body);
        }
    }

    @Test
    void unknownForgeRecipeIs400WithItsOwnMessage() throws Exception {
        mvc((t, s, k) -> new CachedCraftingProfitService.ForgeProjectOutcome(null, true, null))
                .perform(req("{\"recipeId\":-424242}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("unknown Mystic Forge recipe"));
    }

    /** A presented key from the app's own origin is forwarded with the session id so the service can prove the account. */
    @Test
    void sameOriginKeyedRequestForwardsTheKeyAndSessionToTheService() throws Exception {
        AtomicReference<CachedCraftingProfitService.KeyedAdmission> seen = new AtomicReference<>();
        var m = mvc((t, s, k) -> { seen.set(k); return noResult(); });
        m.perform(req("{\"recipeId\":-1}").header("X-GW2-API-Key", "key-1").cookie(new Cookie("GW2_SESSION", "s-9"))
                .header("Origin", "http://localhost")).andExpect(status().isAccepted());
        assertNotNull(seen.get());
        assertEquals("key-1", seen.get().apiKey());
        assertEquals("s-9", seen.get().sessionId());
        seen.set(null);
        m.perform(req("{\"recipeId\":-1}")).andExpect(status().isAccepted());
        assertNull(seen.get(), "a keyless request is a pure cached read");
    }

    /** Failures of the work behind the endpoint: fixed message, status per contract, no internal detail or stack trace. */
    @Test
    void serviceFailuresMapToTheContractStatusesWithoutLeakingInternalDetail() throws Exception {
        record Case(Exception failure, int status, String code, String message) { }
        for (var c : List.of(
                new Case(new IllegalStateException("jdbc:postgresql://secret-host/db password=hunter2"), 500, "CALCULATION_FAILED",
                        "The crafting calculation could not be completed"),
                new Case(new SQLException("connection to secret-host refused"), 503, "DATA_STORE_UNAVAILABLE",
                        "The crafting data store is currently unavailable"),
                new Case(new application.DataStoreException("secret-host", new SQLException("x")), 503, "DATA_STORE_UNAVAILABLE",
                        "The crafting data store is currently unavailable"),
                new Case(new ScopedAccountRefreshCoordinator.Rejected(ScopedAccountRefreshCoordinator.Reason.SESSION), 401,
                        "SESSION_REQUIRED", "Prove a GW2 API key to continue"),
                new Case(new ScopedAccountRefreshCoordinator.Rejected(ScopedAccountRefreshCoordinator.Reason.INVALID_CREDENTIAL), 401,
                        "INVALID_CREDENTIAL", "The GW2 API key could not be validated"),
                new Case(new ScopedAccountRefreshCoordinator.Rejected(ScopedAccountRefreshCoordinator.Reason.MALFORMED_PROOF), 401,
                        "INVALID_CREDENTIAL", "The GW2 API key could not be validated"),
                new Case(new ScopedAccountRefreshCoordinator.Rejected(ScopedAccountRefreshCoordinator.Reason.INSUFFICIENT_GRANTS), 403,
                        "ACCOUNT_ACCESS_DENIED", "This session is not authorized for this account operation"),
                new Case(new ScopedAccountRefreshCoordinator.Rejected(ScopedAccountRefreshCoordinator.Reason.UPSTREAM_UNAVAILABLE), 503,
                        "PROOF_UNAVAILABLE", "GW2 could not validate the key right now; retry shortly"))) {
            MvcResult r = mvc((t, s, k) -> { throw c.failure(); }).perform(req("{\"recipeId\":-1}"))
                    .andExpect(status().is(c.status()))
                    .andExpect(jsonPath("$.error").value(c.code()))
                    .andExpect(jsonPath("$.message").value(c.message())).andReturn();
            String body = r.getResponse().getContentAsString();
            assertFalse(body.contains("secret-host") || body.contains("hunter2") || body.contains("Exception")
                    || body.contains("\tat ") || body.contains("stackTrace"), body);
            if (c.status() == 503 && "PROOF_UNAVAILABLE".equals(c.code())) {
                assertEquals("30", r.getResponse().getHeader("Retry-After"));
            }
        }
    }

    // ---- toProject: price mode, unpriced, owned value, vendor, wallet branches (hand-computed) ----

    private static ForgeSettings mode(ForgeSettings.PriceMode priceMode, boolean useOwn, boolean valueOwn) {
        return new ForgeSettings(priceMode, useOwn, valueOwn, ForgeSettings.DailyMode.CRAFT, false, ForgeSettings.ReduceMode.NO);
    }

    private static Project fixedProject(Recipe t, long target, Map<Integer, PriceQuote> tp, Map<Integer, Integer> owned,
                                        ForgeSettings s) {
        var project = new craft.ForgeProjectPlanner(List.of(t)).plan(t, target, false,
                new craft.ForgeProjectPlanner.Inventory(owned, Map.of(), Map.of()),
                craft.ForgeProjectPlanner.Context.NONE, Map.of(), tp, s);
        return MysticForgeApiController.toProject(new CraftingProfitService.ForgeProjectData(
                project, false, false, target, new HashMap<>(), tp, true), null);
    }

    /**
     * Output 900 = 1 x Ore 5001; target 3. Ore: bid 1, ask 100. Output: bid 1000, ask 2000.
     * Instant buy: ingredients at the ask 3 x 100 = 300; buying the output costs the ask 2000, total 6000, savings 6000 - 300 = 5700.
     * Buy order: ingredients at the bid 3 x 1 = 3; output at the bid 1000, total 3000, savings 3000 - 3 = 2997.
     */
    @Test
    void outputComparisonFollowsThePriceMode() {
        Recipe t = new Recipe(-2, 900, 1, 0, "", List.of(new Ingredient(5001, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        Map<Integer, PriceQuote> tp = Map.of(5001, new PriceQuote(1, 100), 900, new PriceQuote(1000, 2000));
        var instant = fixedProject(t, 3, tp, Map.of(), mode(ForgeSettings.PriceMode.INSTANT_BUY, false, false));
        assertEquals(300L, instant.knownGoldCopper());
        assertEquals(2000L, instant.comparison().unitBuyCopper());
        assertEquals(1000L, instant.comparison().unitSellCopper());
        assertEquals(6000L, instant.comparison().outputBuyTotalCopper());
        assertEquals(5700L, instant.comparison().savingsCopper());
        assertFalse(instant.comparison().conditional());
        assertTrue(instant.comparison().excludesOwnValue());
        var order = fixedProject(t, 3, tp, Map.of(), mode(ForgeSettings.PriceMode.BUY_ORDER, false, false));
        assertEquals(3L, order.knownGoldCopper());
        assertEquals(1000L, order.comparison().unitBuyCopper());
        assertEquals(3000L, order.comparison().outputBuyTotalCopper());
        assertEquals(2997L, order.comparison().savingsCopper());
        assertEquals("BUY_ORDER", order.settings().priceMode());
    }

    /** No quote for the output: nothing to compare against, so unit/total/savings are unavailable (null), never 0. */
    @Test
    void unquotedOrZeroQuotedOutputHasNoComparisonFiguresNeverZero() {
        Recipe t = new Recipe(-2, 900, 1, 0, "", List.of(new Ingredient(5001, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        var noQuote = fixedProject(t, 2, Map.of(5001, new PriceQuote(1, 100)), Map.of(), ForgeSettings.DEFAULT);
        assertNull(noQuote.comparison().unitBuyCopper());
        assertNull(noQuote.comparison().unitSellCopper());
        assertNull(noQuote.comparison().outputBuyTotalCopper());
        assertNull(noQuote.comparison().savingsCopper());
        var zero = fixedProject(t, 2, Map.of(5001, new PriceQuote(1, 100), 900, new PriceQuote(0, 0)), Map.of(), ForgeSettings.DEFAULT);
        assertNull(zero.comparison().unitBuyCopper(), "a zero ask is unpriced");
        assertNull(zero.comparison().unitSellCopper(), "a zero bid is unpriced");
        assertNull(zero.comparison().savingsCopper());
    }

    /** Ore 5002 has no quote: it is listed unpriced, the gold cost is partial and the project stays incomplete/conditional. */
    @Test
    void unpricedIngredientMakesTheProjectPartialAndConditionalWithoutAFakeCost() {
        Recipe t = new Recipe(-2, 900, 1, 0, "", List.of(new Ingredient(5001, 2), new Ingredient(5002, 1)), List.of(),
                RecipeSource.MYSTIC_FORGE);
        Map<Integer, PriceQuote> tp = Map.of(5001, new PriceQuote(1, 100), 900, new PriceQuote(1000, 2000));
        var dto = fixedProject(t, 1, tp, Map.of(), ForgeSettings.DEFAULT);
        assertEquals(200L, dto.knownGoldCopper(), "2 x ask 100; the unpriced ore adds nothing known");
        assertTrue(dto.goldCostPartial());
        assertEquals(List.of(5002), dto.unpricedItems().stream().map(i -> i.itemId()).toList());
        var line = dto.shopping().stream().filter(l -> l.item().itemId() == 5002).findFirst().orElseThrow();
        assertNull(line.unitCopper());
        assertNull(line.knownCopper());
        assertTrue(dto.comparison().conditional());
        assertNull(dto.comparison().savingsCopper(), "no savings without a complete deduction");
    }

    /**
     * Owned stock valued at the bid: owns 1 Ore 5001 (bid 1, ask 100) and the unquoted Ore 5002 (x1); output needs both.
     * With "value own" on, the unquoted owned ore is an own-value gap: it is listed, the margin is unavailable and the result conditional.
     */
    @Test
    void ownedStockWithoutAQuoteIsAnOwnValueGapAndTheMarginIsUnavailable() {
        Recipe t = new Recipe(-2, 900, 1, 0, "", List.of(new Ingredient(5001, 1), new Ingredient(5002, 1)), List.of(),
                RecipeSource.MYSTIC_FORGE);
        Map<Integer, PriceQuote> tp = Map.of(5001, new PriceQuote(1, 100), 900, new PriceQuote(1000, 2000));
        var dto = fixedProject(t, 1, tp, Map.of(5001, 1, 5002, 1), mode(ForgeSettings.PriceMode.INSTANT_BUY, true, true));
        assertEquals(1L, dto.ownValue().knownCopper(), "owned ore 5001 at the bid 1");
        assertEquals(List.of(5002), dto.ownValue().unpricedItems().stream().map(i -> i.itemId()).toList());
        assertNull(dto.economics().marginCopper());
        assertTrue(dto.economics().conditional());
        assertTrue(dto.comparison().conditional());
        assertFalse(dto.comparison().excludesOwnValue());
        assertEquals(2, dto.ownedItems().size());
        var unquoted = dto.ownedItems().stream().filter(o -> o.item().itemId() == 5002).findFirst().orElseThrow();
        assertNull(unquoted.valueCopper());
    }

    /**
     * Vendor offer of 10 Gossamer 20796 for 50 copper per batch of 10; the target needs 10: one purchase = 50 copper.
     * A currency-only offer (23 Spirit Shard) carries no gold figure.
     */
    @Test
    void vendorPurchaseWithCoinCostCarriesItsExactCopperAndACurrencyOnlyOfferDoesNot() {
        Recipe t = new Recipe(-3, 900, 1, 0, "", List.of(new Ingredient(20796, 10), new Ingredient(20797, 10)), List.of(),
                RecipeSource.MYSTIC_FORGE);
        var planner = new craft.ForgeProjectPlanner(List.of(t,
                Recipe.vendor(-1_000_000_001, 20796, 10, List.of(), 50),
                Recipe.vendor(-1_000_000_002, 20797, 10, List.of(new craft.CurrencyRequirement(23, 3)), 0)));
        var project = planner.plan(t, 1, false, craft.ForgeProjectPlanner.Inventory.shared(Map.of()),
                craft.ForgeProjectPlanner.Context.NONE, Map.of(23, 100L), Map.of(), ForgeSettings.DEFAULT);
        var dto = MysticForgeApiController.toProject(new CraftingProfitService.ForgeProjectData(
                project, false, false, 1, new HashMap<>(), Map.of(), true), null);
        var coin = dto.shopping().stream().filter(l -> l.item().itemId() == 20796).findFirst().orElseThrow();
        var currency = dto.shopping().stream().filter(l -> l.item().itemId() == 20797).findFirst().orElseThrow();
        assertEquals("VENDOR", coin.source());
        assertEquals(50L, coin.knownCopper());
        assertEquals(1L, coin.purchases());
        assertEquals("VENDOR", currency.source());
        assertNull(currency.knownCopper(), "currency-only offer: no gold figure, never a free purchase");
        assertEquals(3L, currency.currencyCosts().getFirst().count());
        assertEquals("Spirit Shards", currency.currencyCosts().getFirst().name());
        assertEquals(3L, dto.currencies().getFirst().needed());
        assertEquals(100L, dto.currencies().getFirst().owned());
    }

    @Test
    void wikiAndCurrencyWikiLinksAreNullForBlankOrPlaceholderNamesAndEncodeSpaces() {
        assertNull(MysticForgeApiController.wiki(null));
        assertNull(MysticForgeApiController.wiki(" "));
        assertEquals("https://wiki.guildwars2.com/wiki/Mystic_Coin", MysticForgeApiController.wiki("Mystic Coin"));
        assertNull(MysticForgeApiController.currencyWiki(999, "Currency 999"), "an unknown currency has no page");
        assertEquals("https://wiki.guildwars2.com/wiki/Spirit_Shard", MysticForgeApiController.currencyWiki(23, "Spirit Shards"));
        assertEquals("https://wiki.guildwars2.com/wiki/Karma", MysticForgeApiController.currencyWiki(2, "Karma"));
    }

    // ---- GET /recipes: row classification, provenance, path labels, cold-catalogue completion ----

    private static ItemRepository itemsOf(Map<Integer, ItemRepository.ItemInfo> m) {
        return new ItemRepository() {
            @Override public Map<Integer, ItemInfo> loadItems(Set<Integer> ids) { return m; }
        };
    }

    private static TpPriceRepository quotesOf(Map<Integer, PriceQuote> m) {
        return new TpPriceRepository() {
            @Override public Map<Integer, PriceQuote> loadCurrentTradeableQuotes(Set<Integer> ids) { return m; }
        };
    }

    /**
     * Category rules: Gift pages/names are OTHER; Armor ARMOR; Weapon WEAPONS; CraftingMaterial MATERIALS; no metadata OTHER.
     * A positive bid/ask is published; null or non-positive is withheld.
     */
    @Test
    void catalogueRowsAreClassifiedByTypeGiftNameAndProvenanceAndQuotesAreWithheldWhenNotPositive() throws Exception {
        Recipe gift = new Recipe(-1, 501, 1, 0, "", List.of(new Ingredient(1, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        Recipe armor = new Recipe(-2, 502, 1, 0, "", List.of(new Ingredient(1, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        Recipe material = new Recipe(-3, 503, 1, 0, "", List.of(new Ingredient(1, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        Recipe unknown = new Recipe(-4, 504, 1, 0, "", List.of(new Ingredient(1, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        Recipe pageGift = new Recipe(-5, 505, 1, 0, "", List.of(new Ingredient(1, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        var catalog = new MysticForgeCatalog(List.of(gift, armor, material, unknown, pageGift),
                Map.of(-3, new MysticForgeCatalog.Provenance("Mystic Forge/Materials", 77L),
                        -5, new MysticForgeCatalog.Provenance("Gift of Fortune", 5L)),
                new MysticForgeCatalog.Coverage(5, 5, 5, 0, Map.of()), "src", "lic", "ok");
        Map<Integer, ItemRepository.ItemInfo> info = new HashMap<>();
        info.put(501, new ItemRepository.ItemInfo(501, "Gift of Metal", null, 0, "CraftingMaterial", null));
        info.put(502, new ItemRepository.ItemInfo(502, "Zojja's Helm", null, 0, "Armor", null, "Ascended", "Heavy"));
        info.put(503, new ItemRepository.ItemInfo(503, "Mystic Coin", null, 0, "CraftingMaterial", null));
        info.put(505, new ItemRepository.ItemInfo(505, "Plain Thing", null, 0, "Weapon", "Axe"));
        var controller = new MysticForgeApiController(null, null, () -> catalog, itemsOf(info),
                quotesOf(Map.of(503, new PriceQuote(40, 60), 502, new PriceQuote(null, -1))));

        var out = controller.recipes();

        assertEquals("src", out.source());
        assertEquals("lic", out.license());
        var rows = new HashMap<Integer, web.dto.MysticForgeDtos.RecipeRow>();
        out.recipes().stream().filter(r -> r.recipeId() < 0 && r.recipeId() > -10).forEach(r -> rows.put(r.recipeId(), r));
        assertEquals("OTHER", rows.get(-1).category(), "name starts with Gift of");
        assertEquals("ARMOR", rows.get(-2).category());
        assertEquals("Heavy", rows.get(-2).weightClass());
        assertNull(rows.get(-2).buyUnitCopper(), "a null bid is withheld");
        assertNull(rows.get(-2).sellUnitCopper(), "a negative ask is withheld");
        assertEquals("MATERIALS", rows.get(-3).category());
        assertEquals("Mystic Forge/Materials", rows.get(-3).sourcePage());
        assertEquals(77L, rows.get(-3).sourceRevision());
        assertEquals(40, rows.get(-3).buyUnitCopper());
        assertEquals(60, rows.get(-3).sellUnitCopper());
        assertEquals("OTHER", rows.get(-4).category(), "no cached metadata");
        assertNull(rows.get(-4).name());
        assertNull(rows.get(-4).wikiUrl());
        assertEquals("OTHER", rows.get(-5).category(), "Gift page, even for a Weapon");
    }

    /** Alternative recipes of one output are labelled by the ingredients that differ (a count prefix for stacks, "From" for one trinket). */
    @Test
    void alternativeRecipesOfOneOutputAreLabelledByTheirDifferingIngredients() throws Exception {
        Recipe a = new Recipe(-1, 600, 1, 0, "", List.of(new Ingredient(1, 1), new Ingredient(700, 3)), List.of(), RecipeSource.MYSTIC_FORGE);
        Recipe b = new Recipe(-2, 600, 1, 0, "", List.of(new Ingredient(1, 1), new Ingredient(710, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        Map<Integer, ItemRepository.ItemInfo> info = new HashMap<>();
        info.put(600, new ItemRepository.ItemInfo(600, "Output Ring", null, 0, "Trinket", "Ring"));
        info.put(700, new ItemRepository.ItemInfo(700, "Shard", null, 0, "CraftingMaterial", null));
        info.put(710, new ItemRepository.ItemInfo(710, "Old Ring", null, 0, "Trinket", "Ring"));
        var controller = new MysticForgeApiController(null, null, () -> new MysticForgeCatalog(List.of(a, b), 0, "t"),
                itemsOf(info), quotesOf(Map.of()));
        var out = controller.recipes();
        var byId = new HashMap<Integer, web.dto.MysticForgeDtos.RecipeRow>();
        out.recipes().forEach(r -> byId.put(r.recipeId(), r));
        assertEquals("3 × Shard", byId.get(-1).pathLabel());
        assertEquals("From Old Ring", byId.get(-2).pathLabel());
    }

    private static final class Tasks implements application.BackgroundTasks {
        final List<String> submitted = new ArrayList<>();
        RuntimeException failWith;
        @Override public String submit(String op, Work w) {
            submitted.add(op);
            if (failWith != null) throw failWith;
            return "t1";
        }
        @Override public java.util.Optional<Status> find(String id) { return java.util.Optional.empty(); }
    }

    private static MysticForgeApiController withTasks(Map<Integer, ItemRepository.ItemInfo> info, List<Recipe> recipes, Tasks tasks) {
        return new MysticForgeApiController(null, null, () -> new MysticForgeCatalog(recipes, 0, "t"), itemsOf(info),
                quotesOf(Map.of()), null, tasks, List::of);
    }

    /** Armor output without a weight class, and a path Trinket without a subtype, are completed in the background; complete items are not. */
    @Test
    void incompleteArmorWeightOrPathTrinketSubtypeSubmitsOneBackgroundCompletionAndReportsCompleting() throws Exception {
        Recipe armor = new Recipe(-1, 502, 1, 0, "", List.of(new Ingredient(1, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        Map<Integer, ItemRepository.ItemInfo> noWeight = Map.of(
                502, new ItemRepository.ItemInfo(502, "Helm", null, 0, "Armor", null, "Ascended", " "));
        var tasks = new Tasks();
        assertTrue(withTasks(noWeight, List.of(armor), tasks).recipes().completing());
        assertEquals(List.of("FORGE_CATALOGUE_DETAILS"), tasks.submitted);

        Recipe a = new Recipe(-2, 600, 1, 0, "", List.of(new Ingredient(710, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        Recipe b = new Recipe(-3, 600, 1, 0, "", List.of(new Ingredient(711, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        Map<Integer, ItemRepository.ItemInfo> noSubtype = Map.of(
                710, new ItemRepository.ItemInfo(710, "Old Ring", null, 0, "Trinket", null),
                711, new ItemRepository.ItemInfo(711, "Old Amulet", null, 0, "Trinket", "Amulet"));
        var tasks2 = new Tasks();
        assertTrue(withTasks(noSubtype, List.of(a, b), tasks2).recipes().completing());
        assertEquals(1, tasks2.submitted.size());

        Map<Integer, ItemRepository.ItemInfo> complete = Map.of(
                502, new ItemRepository.ItemInfo(502, "Helm", null, 0, "Armor", null, "Ascended", "Heavy"));
        var tasks3 = new Tasks();
        assertFalse(withTasks(complete, List.of(armor), tasks3).recipes().completing());
        assertTrue(tasks3.submitted.isEmpty(), "complete metadata admits nothing");
    }

    /** An already running completion is not an error: the bounded reread picks the result up, the response still says completing. */
    @Test
    void completionAlreadyRunningStillReportsCompletingAndDoesNotFail() throws Exception {
        Recipe armor = new Recipe(-1, 502, 1, 0, "", List.of(new Ingredient(1, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        var tasks = new Tasks();
        tasks.failWith = new application.BackgroundTasks.OperationAlreadyRunning("FORGE_CATALOGUE_DETAILS", "t0");
        var out = withTasks(Map.of(502, new ItemRepository.ItemInfo(502, "Helm", null, 0, "Armor", null)), List.of(armor), tasks).recipes();
        assertTrue(out.completing());
        assertEquals(1, out.recipes().stream().filter(r -> r.recipeId() == -1).count());
    }

    /** A recipe whose Full material list is empty (no ingredients) shows the target itself. */
    @Test
    void ingredientlessRecipeListsItsOwnOutputInTheMaterialList() throws Exception {
        Recipe bare = new Recipe(-1, 500, 1, 0, "", List.of(), List.of(), RecipeSource.MYSTIC_FORGE);
        var info = Map.of(500, new ItemRepository.ItemInfo(500, "Bare Thing", null, 0, "Weapon", "Axe"));
        var out = new MysticForgeApiController(null, null, () -> new MysticForgeCatalog(List.of(bare), 0, "t"), itemsOf(info),
                quotesOf(Map.of())).recipes();
        var row = out.recipes().stream().filter(r -> r.recipeId() == -1).findFirst().orElseThrow();
        assertEquals(List.of("Bare Thing"), row.ingredientNames());
    }

    /** Refresh admission that is refused (the shared run cannot take the demand) is unknown, never complete: reported as completing. */
    @Test
    void refusedRefreshAdmissionIsReportedAsCompletingNotAsAnError() throws Exception {
        Recipe bow = new Recipe(-1, 500, 1, 0, "", List.of(new Ingredient(1, 2)), List.of(), RecipeSource.MYSTIC_FORGE);
        var tasks = new Tasks();
        tasks.failWith = new IllegalStateException("executor rejected");
        var coordinator = new application.TradingPostRefreshCoordinator(
                new application.TradingPostPriceRefreshService(new sync.TradingPostPriceRefreshGateway() {
                    @Override public void syncTpPricesForIds(Set<Integer> ids) { }
                }), tasks);
        var items = new ItemRepository() {
            @Override public Map<Integer, ItemInfo> loadItems(Set<Integer> ids) { return Map.of(); }
            @Override public Set<Integer> incompleteMetadataIds(Set<Integer> ids) { return Set.of(500); }
        };
        var tp = new TpPriceRepository() {
            @Override public Map<Integer, PriceQuote> loadCurrentTradeableQuotes(Set<Integer> ids) { return Map.of(); }
            @Override public Set<Integer> staleOrMissingTradeable(Set<Integer> ids) { return Set.of(); }
        };
        var out = new MysticForgeApiController(null, null, () -> new MysticForgeCatalog(List.of(bow), 0, "t"), items, tp,
                coordinator).recipes();
        assertTrue(out.completing());
        assertEquals(1, out.recipes().stream().filter(r -> r.recipeId() == -1).count(), "cached rows are still served");
    }

    /** The material list also names the currencies a second-level ingredient needs (Spirit Shards for a vendor-bought input). */
    @Test
    void materialListNamesTheCurrenciesOfASecondLevelIngredient() throws Exception {
        Recipe root = new Recipe(-1, 500, 1, 0, "", List.of(new Ingredient(700, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        var vendor = Recipe.vendor(-1_000_000_005, 20796, 1, List.of(new craft.CurrencyRequirement(23, 2)), 0);
        var info = Map.of(500, new ItemRepository.ItemInfo(500, "Thing", null, 0, "Weapon", "Axe"),
                700, new ItemRepository.ItemInfo(700, "Middle Thing", null, 0, "CraftingMaterial", null),
                20796, new ItemRepository.ItemInfo(20796, "Vendor Thing", null, 0, "CraftingMaterial", null));
        var out = new MysticForgeApiController(null, null, () -> new MysticForgeCatalog(List.of(root), 0, "t"), itemsOf(info),
                quotesOf(Map.of()), () -> List.of(
                new Recipe(10, 700, 1, 0, "", List.of(new Ingredient(20796, 1)), List.of(), RecipeSource.ORDINARY), vendor)).recipes();
        var row = out.recipes().stream().filter(r -> r.recipeId() == -1).findFirst().orElseThrow();
        assertTrue(row.ingredientNames().contains("Vendor Thing"), row.ingredientNames().toString());
        assertTrue(row.ingredientNames().contains(craft.KnownCurrencies.name(23)), row.ingredientNames().toString());
    }

    /** A planned project with its recipe tree, material progress and base ingredients is served as 200 with those facts. */
    @Test
    void plannedProjectIsServedAs200WithRecipeTreeProgressAndBaseIngredients() throws Exception {
        Recipe t = new Recipe(-2, 900, 1, 0, "", List.of(new Ingredient(5001, 2)), List.of(), RecipeSource.MYSTIC_FORGE);
        Map<Integer, PriceQuote> tp = Map.of(5001, new PriceQuote(1, 100), 900, new PriceQuote(1000, 2000));
        var planner = new craft.ForgeProjectPlanner(List.of(t));
        var inv = new craft.ForgeProjectPlanner.Inventory(Map.of(5001, 1), Map.of(), Map.of());
        var project = planner.plan(t, 1, false, inv, craft.ForgeProjectPlanner.Context.NONE, Map.of(), tp,
                mode(ForgeSettings.PriceMode.INSTANT_BUY, true, false));
        var tree = planner.recipeTree(t, 1, inv);
        var data = new CraftingProfitService.ForgeProjectData(project, false, false, 1, new HashMap<>(), tp, true,
                Map.of(5001, List.of("Bank")), tree, new craft.ForgeMaterialProgress.Progress(50.0, true, false),
                List.of(new Ingredient(5001, 2)));
        mvc((target, s, k) -> new CachedCraftingProfitService.ForgeProjectOutcome(data, false, null))
                .perform(req("{\"recipeId\":-2}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.recipeId").value(-2))
                .andExpect(jsonPath("$.outcome").value("FIXED"))
                .andExpect(jsonPath("$.complete").value(true))
                .andExpect(jsonPath("$.guaranteedOutput").value(1))
                .andExpect(jsonPath("$.materialProgress.percent").value(50.0))
                .andExpect(jsonPath("$.materialProgress.estimated").value(true))
                .andExpect(jsonPath("$.baseIngredients[0].quantity").value(2))
                .andExpect(jsonPath("$.recipeTree.quantity").value(1))
                .andExpect(jsonPath("$.ownedItems[0].locations[0]").value("Bank"));
    }
}
