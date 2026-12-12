package web;

import application.GlobalDataRefreshService;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

class SystemStatusApiControllerTest {
    @Test
    void priceCacheDatabaseFailureReportsPriceProblemWithoutFailingTheStatus() throws Exception {
        MockMvc mvc = standaloneSetup(new SystemStatusApiController(new GlobalDataRefreshService(),
                new application.TradingPostPriceCacheStatusService(new repo.tp.TpPriceRepository() {
                    @Override public CacheStatus cacheStatus() throws java.sql.SQLException {
                        throw new java.sql.SQLException("jdbc:postgresql://host/db password hunter2");
                    }
                }))).build();

        mvc.perform(get("/api/system/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.priceHealth").value("PROBLEM"));
    }

    @Test
    void exposesProcessLocalGlobalRefreshStatus() throws Exception {
        var service = new GlobalDataRefreshService();
        MockMvc mvc = standaloneSetup(new SystemStatusApiController(service,
                new application.TradingPostPriceCacheStatusService(
                new repo.tp.TpPriceRepository() {
                    @Override public CacheStatus cacheStatus() {
                        return new CacheStatus(0, 0, null);
                    }
                }))).build();

        mvc.perform(get("/api/system/status"))
                .andExpect(status().isOk())
                // Generic projection (STORY-STATUS-001): coarse states only; details moved to the owner route.
                .andExpect(jsonPath("$.globalHealth").value("NOT_RUN"))
                .andExpect(jsonPath("$.priceHealth").value("NOT_RUN"))
                .andExpect(jsonPath("$.running").doesNotExist())
                .andExpect(jsonPath("$.lastCheckedAt").doesNotExist())
                .andExpect(jsonPath("$.accountLastRefreshedAt").doesNotExist())
                .andExpect(jsonPath("$.cachedPriceItems").doesNotExist());
    }

    @Test
    void projectsOnlyTheAuthorizedAccountsGrantLimitedFreshnessAndRejectsBadProof() throws Exception {
        var sessions = new application.access.AccountSessions(java.time.Clock.systemUTC(), 4);
        var access = new application.access.AccountAccessService(key -> { throw new domain.access.InvalidCredentialException("no"); }, sessions);
        var issued = sessions.establish(new domain.access.AccountProof("11111111-2222-3333-4444-555555555555",
                java.util.Set.of(domain.access.AccountGrant.ACCOUNT, domain.access.AccountGrant.INVENTORIES), java.util.Set.of(), null));
        var seen = new java.util.ArrayList<java.util.Set<String>>();
        var done = java.time.Instant.parse("2026-10-25T10:00:00Z");
        var activity = new java.util.ArrayList<String>();
        var gate = new application.ScopedSourceGate((scope, source) -> java.util.Optional.empty(),
                (scope, at) -> activity.add(scope.id()), java.time.Clock.systemUTC(), java.time.Duration.ofMinutes(15));
        MockMvc mvc = standaloneSetup(new SystemStatusApiController(new GlobalDataRefreshService(),
                new application.TradingPostPriceCacheStatusService(new repo.tp.TpPriceRepository() {
                    @Override public CacheStatus cacheStatus() { return new CacheStatus(0, 0, null); }
                }), access, (scope, sources) -> {
                    seen.add(sources);
                    var states = new java.util.LinkedHashMap<String, repo.AccountSourceStateRepository.SourceState>();
                    for (String s : sources) states.put(s, new repo.AccountSourceStateRepository.SourceState(s, 1, done));
                    return states;
                }, gate)).build();

        var cookie = new jakarta.servlet.http.Cookie(web.access.AccountAccessHttp.SESSION_COOKIE, issued.sessionId());
        mvc.perform(get("/api/system/status").cookie(cookie)
                        .header(web.access.AccountAccessHttp.ACCESS_CONTEXT_HEADER, issued.context().accessContext()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountLastRefreshedAt").exists())
                .andExpect(jsonPath("$.accountRefreshScope").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("LUCK"))));
        org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of("11111111-2222-3333-4444-555555555555"), activity,
                "ordinary authorized use is recorded as activity");
        org.junit.jupiter.api.Assertions.assertFalse(seen.get(0).contains("LUCK"), "ungranted sources are not projected");

        mvc.perform(get("/api/system/status").cookie(cookie).header(
                        web.access.AccountAccessHttp.ACCESS_CONTEXT_HEADER, "stale"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/system/status").cookie(new jakarta.servlet.http.Cookie(
                        web.access.AccountAccessHttp.SESSION_COOKIE, "unknown")))
                .andExpect(status().isUnauthorized());
        org.junit.jupiter.api.Assertions.assertEquals(1, activity.size(), "rejected proof records no activity");
    }

    @Test
    void overviewIsOwnAccountLimitedByGrantsAndUrlRestrictionsAndQueriedOnlyForPermittedSources() throws Exception {
        var sessions = new application.access.AccountSessions(java.time.Clock.systemUTC(), 4);
        var access = new application.access.AccountAccessService(key -> { throw new domain.access.InvalidCredentialException("no"); }, sessions);
        var grants = java.util.Set.of(domain.access.AccountGrant.ACCOUNT, domain.access.AccountGrant.CHARACTERS,
                domain.access.AccountGrant.INVENTORIES, domain.access.AccountGrant.UNLOCKS);
        // URL restriction excludes the recipes endpoint although the grant is present.
        var restrictions = java.util.Set.of("/v2/characters", "/v2/account/materials");
        var issued = sessions.establish(new domain.access.AccountProof("11111111-2222-3333-4444-555555555555",
                grants, restrictions, null));
        var asked = new java.util.ArrayList<java.util.Set<String>>();
        var overview = new application.AccountOverviewService(() -> { throw new java.sql.SQLException("x"); },
                new repo.AccountOverviewRepository(), java.time.Clock.systemUTC(), java.time.Duration.ofMinutes(15)) {
            @Override public java.util.Map<String, SourceOverview> read(model.AccountScope scope, java.util.Set<String> sources) {
                asked.add(java.util.Set.copyOf(sources));
                var m = new java.util.LinkedHashMap<String, SourceOverview>();
                for (String s : sources) m.put(s, new SourceOverview("CURRENT", 3L, "MATERIALS".equals(s) ? 9L : null,
                        java.time.Instant.parse("2026-11-11T10:00:00Z")));
                return m;
            }
        };
        MockMvc mvc = standaloneSetup(new SystemStatusApiController(new GlobalDataRefreshService(),
                new application.TradingPostPriceCacheStatusService(new repo.tp.TpPriceRepository() {
                    @Override public CacheStatus cacheStatus() { return new CacheStatus(0, 0, null); }
                }), access, (scope, sources) -> new java.util.LinkedHashMap<>(), null, null, null, overview)).build();
        var cookie = new jakarta.servlet.http.Cookie(web.access.AccountAccessHttp.SESSION_COOKIE, issued.sessionId());
        mvc.perform(get("/api/system/status").cookie(cookie)
                        .header(web.access.AccountAccessHttp.ACCESS_CONTEXT_HEADER, issued.context().accessContext()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountOverview.characters.state").value("CURRENT"))
                .andExpect(jsonPath("$.accountOverview.characters.count").value(3))
                .andExpect(jsonPath("$.accountOverview.materials.total").value(9))
                .andExpect(jsonPath("$.accountOverview.recipes").doesNotExist());
        org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of(java.util.Set.of("CHARACTERS", "MATERIALS")), asked,
                "an unpermitted source is never queried");
        // Anonymous callers get no overview and cause no query.
        mvc.perform(get("/api/system/status")).andExpect(jsonPath("$.accountOverview").doesNotExist());
        org.junit.jupiter.api.Assertions.assertEquals(1, asked.size());
    }

    @Test
    void reducedGrantsAloneOrUrlRestrictionsAloneNeverReachTheSourceReader() throws Exception {
        record Case(java.util.Set<domain.access.AccountGrant> grants, java.util.Set<String> restrictions,
                    java.util.Set<String> expected) {}
        var account = domain.access.AccountGrant.ACCOUNT;
        var cases = java.util.List.of(
                // Grants reduced: no unlocks (recipes), no URL restriction.
                new Case(java.util.Set.of(account, domain.access.AccountGrant.CHARACTERS,
                        domain.access.AccountGrant.INVENTORIES), java.util.Set.of(),
                        java.util.Set.of("CHARACTERS", "MATERIALS")),
                // Broad grants but URLs restrict everything away.
                new Case(java.util.Set.of(account, domain.access.AccountGrant.CHARACTERS,
                        domain.access.AccountGrant.INVENTORIES, domain.access.AccountGrant.UNLOCKS),
                        java.util.Set.of("/v2/account"), java.util.Set.of()));
        for (Case c : cases) {
            var sessions = new application.access.AccountSessions(java.time.Clock.systemUTC(), 4);
            var access = new application.access.AccountAccessService(key -> { throw new domain.access.InvalidCredentialException("no"); }, sessions);
            var issued = sessions.establish(new domain.access.AccountProof("11111111-2222-3333-4444-555555555555",
                    c.grants(), c.restrictions(), null));
            var asked = new java.util.ArrayList<java.util.Set<String>>();
            var overview = new application.AccountOverviewService(() -> { throw new java.sql.SQLException("x"); },
                    new repo.AccountOverviewRepository(), java.time.Clock.systemUTC(), java.time.Duration.ofMinutes(15)) {
                @Override public java.util.Map<String, SourceOverview> read(model.AccountScope scope, java.util.Set<String> sources) {
                    asked.add(java.util.Set.copyOf(sources));
                    var m = new java.util.LinkedHashMap<String, SourceOverview>();
                    for (String s : sources) m.put(s, new SourceOverview("CURRENT", 1L, null, null));
                    return m;
                }
            };
            MockMvc mvc = standaloneSetup(new SystemStatusApiController(new GlobalDataRefreshService(),
                    new application.TradingPostPriceCacheStatusService(new repo.tp.TpPriceRepository() {
                        @Override public CacheStatus cacheStatus() { return new CacheStatus(0, 0, null); }
                    }), access, (scope, sources) -> new java.util.LinkedHashMap<>(), null, null, null, overview)).build();
            mvc.perform(get("/api/system/status")
                            .cookie(new jakarta.servlet.http.Cookie(web.access.AccountAccessHttp.SESSION_COOKIE, issued.sessionId()))
                            .header(web.access.AccountAccessHttp.ACCESS_CONTEXT_HEADER, issued.context().accessContext()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.accountOverview.recipes").doesNotExist());
            for (var sources : asked) {
                org.junit.jupiter.api.Assertions.assertEquals(c.expected(), sources, "only permitted sources are read");
            }
        }
    }

    private static final String OWNER = "aaaaaaaa-1111-2222-3333-444444444444";

    private static MockMvc ownerMvc(domain.ops.ForegroundAccounts activeNow, boolean databaseDown,
                                    application.access.AccountSessions sessions) {
        var access = new application.access.AccountAccessService(
                key -> { throw new domain.access.InvalidCredentialException("no"); }, sessions);
        var repository = new repo.SharedDataSummaryRepository() {
            @Override public Coverage items(java.sql.Connection c) { return new Coverage(0, 0, 0, null, null); }
            @Override public Coverage recipes(java.sql.Connection c) { return items(c); }
            @Override public Coverage tradingPostPrices(java.sql.Connection c) { return items(c); }
            @Override public AccountUsage accounts(java.sql.Connection c, java.time.Instant at) throws java.sql.SQLException {
                if (databaseDown) throw new java.sql.SQLException("down");
                return new AccountUsage(7, 2);
            }
        };
        var summary = new application.OwnerCatalogSummaryService(() -> null, repository,
                java.time.Clock.systemUTC(), () -> activeNow);
        return standaloneSetup(new SystemStatusApiController(new GlobalDataRefreshService(),
                new application.TradingPostPriceCacheStatusService(new repo.tp.TpPriceRepository() {
                    @Override public CacheStatus cacheStatus() { return new CacheStatus(0, 0, null); }
                }), access, (scope, sources) -> java.util.Map.of(), null,
                new web.access.OwnerAccess(access, new application.access.OwnerPolicy(OWNER)), summary)).build();
    }

    private static jakarta.servlet.http.Cookie cookie(application.access.AccountSessions sessions, String guid,
                                                      String[] context) {
        var issued = sessions.establish(new domain.access.AccountProof(guid,
                java.util.Set.of(domain.access.AccountGrant.ACCOUNT), java.util.Set.of(), null));
        context[0] = issued.context().accessContext();
        return new jakarta.servlet.http.Cookie(web.access.AccountAccessHttp.SESSION_COOKIE, issued.sessionId());
    }

    @Test
    void ownerDetailsCarryActiveNowForEveryTrackerStateEvenWhenTheDatabaseFails() throws Exception {
        var sessions = new application.access.AccountSessions(java.time.Clock.systemUTC(), 4);
        var context = new String[1];
        var cookie = cookie(sessions, OWNER, context);
        for (boolean databaseDown : new boolean[] {false, true}) {
            record Case(domain.ops.ForegroundAccounts value, String state, Integer exact, Integer lower) {}
            var cases = java.util.List.of(
                    new Case(new domain.ops.ForegroundAccounts(domain.ops.ForegroundAccounts.State.COMPLETE, 3, null),
                            "COMPLETE", 3, null),
                    new Case(new domain.ops.ForegroundAccounts(domain.ops.ForegroundAccounts.State.PARTIAL_STARTUP, null, 2),
                            "PARTIAL_STARTUP", null, 2),
                    new Case(new domain.ops.ForegroundAccounts(domain.ops.ForegroundAccounts.State.TRUNCATED, null, 5),
                            "TRUNCATED", null, 5),
                    new Case(domain.ops.ForegroundAccounts.unavailable(), "UNAVAILABLE", null, null));
            for (Case c : cases) {
                var result = ownerMvc(c.value(), databaseDown, sessions).perform(get("/api/system/status/details")
                                .cookie(cookie).header(web.access.AccountAccessHttp.ACCESS_CONTEXT_HEADER, context[0]))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.accounts.state").value(databaseDown ? "UNAVAILABLE" : "AVAILABLE"))
                        .andExpect(jsonPath("$.accounts.activeNow.state").value(c.state()))
                        .andExpect(jsonPath("$.accounts.activeNow.exactCount").value(c.exact()))
                        .andExpect(jsonPath("$.accounts.activeNow.lowerBound").value(c.lower()));
                result.andReturn();
            }
        }
    }

    @Test
    void withoutATrackerActiveNowIsUnavailableNotZero() throws Exception {
        var sessions = new application.access.AccountSessions(java.time.Clock.systemUTC(), 4);
        var context = new String[1];
        var cookie = cookie(sessions, OWNER, context);
        var access = new application.access.AccountAccessService(
                key -> { throw new domain.access.InvalidCredentialException("no"); }, sessions);
        var summary = new application.OwnerCatalogSummaryService(() -> null, new repo.SharedDataSummaryRepository(),
                java.time.Clock.systemUTC());
        MockMvc mvc = standaloneSetup(new SystemStatusApiController(new GlobalDataRefreshService(),
                new application.TradingPostPriceCacheStatusService(new repo.tp.TpPriceRepository() {
                    @Override public CacheStatus cacheStatus() { return new CacheStatus(0, 0, null); }
                }), access, (scope, sources) -> java.util.Map.of(), null,
                new web.access.OwnerAccess(access, new application.access.OwnerPolicy(OWNER)), summary)).build();
        mvc.perform(get("/api/system/status/details").cookie(cookie)
                        .header(web.access.AccountAccessHttp.ACCESS_CONTEXT_HEADER, context[0]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accounts.activeNow.state").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.accounts.activeNow.exactCount").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void nonOwnerIsForbiddenOnDetailsAndGenericStatusHasNoAccounts() throws Exception {
        var sessions = new application.access.AccountSessions(java.time.Clock.systemUTC(), 4);
        var context = new String[1];
        var cookie = cookie(sessions, "bbbbbbbb-1111-2222-3333-444444444444", context);
        var mvc = ownerMvc(new domain.ops.ForegroundAccounts(domain.ops.ForegroundAccounts.State.COMPLETE, 1, null),
                false, sessions);
        mvc.perform(get("/api/system/status/details").cookie(cookie)
                        .header(web.access.AccountAccessHttp.ACCESS_CONTEXT_HEADER, context[0]))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.accounts").doesNotExist());
        mvc.perform(get("/api/system/status").cookie(cookie)
                        .header(web.access.AccountAccessHttp.ACCESS_CONTEXT_HEADER, context[0]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accounts").doesNotExist());
    }

    @Test
    void removedOperationsRoutesAnswerNotFound() throws Exception {
        MockMvc mvc = standaloneSetup(new SystemStatusApiController(new GlobalDataRefreshService(),
                new application.TradingPostPriceCacheStatusService(new repo.tp.TpPriceRepository() {
                    @Override public CacheStatus cacheStatus() { return new CacheStatus(0, 0, null); }
                }))).build();
        for (String route : new String[] {"summary", "periods", "download"}) {
            mvc.perform(get("/api/system/operations/" + route)).andExpect(status().isNotFound());
        }
    }
}
