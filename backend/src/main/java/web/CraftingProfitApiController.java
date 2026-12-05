package web;

import application.CachedCraftingProfitService;
import application.CraftingResolutionDetail;
import craft.CraftingSettings;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import repo.DiscChoice;
import web.access.RequestAccountContext;
import web.dto.CraftingProfitRequest;
import web.dto.CraftingProfitResolutionRequest;
import web.dto.CraftingProfitResolutionResponse;
import web.dto.CraftingProfitResponse;

/**
 * HTTP boundary for the Crafting Profit calculation and for one
 * selected recipe's resolution detail.
 *
 * <p>Thin by construction: it validates and defaults the request, hands the resulting
 * {@link DiscChoice}/{@link CraftingSettings} to the existing
 * {@link CachedCraftingProfitService} use case, and maps what comes back. No crafting rule,
 * orchestration step, total, resolution choice, cost or freshness decision is implemented or
 * re-derived here - in particular the detail route builds no second resolver, and nothing on this
 * boundary decides whether a result is provisional.
 *
 * <p><b>Cached-result contract (STORY-APP-014).</b> Neither route waits for account synchronization
 * or a Trading Post fetch any more. The use case calculates from the last successfully published
 * inputs and admits the refresh work itself, so:
 *
 * <ul>
 *   <li><b>200</b> with the ordinary authoritative result whenever usable cached inputs existed -
 *       including when they had expired, which the response reports as
 *       {@code freshness.provisional} rather than refusing. Expiry alone is never a rejection.</li>
 *   <li><b>202</b> with the freshness envelope and task references and <em>no</em> rows when no
 *       source has ever synchronized, so a client is never handed an empty result that reads as
 *       "nothing is craftable".</li>
 *   <li><b>400</b> for a malformed or invalid request (no calculation is started), <b>404</b>
 *       {@code RECIPE_NOT_IN_CALCULATION} on the detail route, <b>503</b> when the database is
 *       unavailable, <b>500</b> when the calculation itself fails. See
 *       {@link ApiExceptionHandler}.</li>
 * </ul>
 *
 * <p><b>Request isolation.</b> The application service builds one calculation service per call and
 * reads only what that call returned, so nothing request-specific is held in a field here and
 * successive or concurrent requests cannot observe each other's calculation or each other's
 * freshness envelope.
 */
@RestController
@RequestMapping("/api/crafting")
public class CraftingProfitApiController {

    private final CachedCraftingProfitService profitService;

    private final web.access.AccountAccessHttp accessHttp;

    public CraftingProfitApiController(CachedCraftingProfitService profitService,
                                       web.access.AccountAccessHttp accessHttp) {
        this.profitService = profitService;
        this.accessHttp = accessHttp;
    }

    /**
     * Runs the Crafting Profit calculation for the requested scope and settings over the inputs
     * currently available, and reports what those inputs were.
     *
     * <p>The body is optional; an absent body, absent members and absent fields all fall back to
     * the defaults documented on {@link CraftingProfitApiMapper}, so a bare POST performs the
     * default All-scope calculation.
     */
    @PostMapping(path = "/profit", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<CraftingProfitResponse> profit(
            @RequestBody(required = false) CraftingProfitRequest request,
            HttpServletRequest http) throws Exception {

        long start = System.nanoTime();
        CraftingProfitApiMapper.Effective effective = CraftingProfitApiMapper.toEffective(request);

        requireSameOriginWhenKeyed(http);
        var keyed = keyedAdmission(http);
        CachedCraftingProfitService.ProfitOutcome outcome = profitService.profit(
                RequestAccountContext.scopeOf(http), effective.toDiscChoice(), effective.toCraftingSettings(),
                keyed, RequestAccountContext.required(http));

        if (!outcome.hasResult()) {
            long mapStart = System.nanoTime();
            var pending = CraftingProfitApiMapper.toPendingResponse(effective, outcome.freshness());
            return ResponseEntity.status(HttpStatus.ACCEPTED)
                    .header(SERVER_TIMING, serverTiming(outcome.timings(), start, mapStart, 0))
                    .body(pending);
        }

        long mapStart = System.nanoTime();
        CraftingProfitResponse body = CraftingProfitApiMapper.toResponse(effective, outcome.data(), outcome.freshness());
        int rows = outcome.data().visibleRecipes().size();
        return ResponseEntity.ok()
                .header(SERVER_TIMING, serverTiming(outcome.timings(), start, mapStart, rows))
                .body(body);
    }

    private static final String SERVER_TIMING = "Server-Timing";
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(CraftingProfitApiController.class);

    /**
     * Standard {@code Server-Timing} value (ms) per stage; also logs one INFO line with the same numbers.
     * JSON serialization after the controller returns is not included (it cannot be measured here).
     * Only durations and counts: no account, key or item data.
     */
    private static String serverTiming(CachedCraftingProfitService.Timings t, long start, long mapStart, int rows) {
        long end = System.nanoTime();
        double load = ms(t.loadNanos()), plan = ms(t.planNanos()), depth = ms(t.depthNanos());
        double map = ms(end - mapStart), total = ms(end - start);
        LOG.info("profit request load={}ms plan={}ms depth={}ms map={}ms total={}ms cache={} rows={} depthEligible={} candBWon={} candEvaluated={} sims={}/{}/{} simsTotal={} planA={}ms planB={}ms candSkip={}/{} candA={}/{}/{}/{}",
                fmt(load), fmt(plan), fmt(depth), fmt(map), fmt(total), t.cache(), rows, t.depthEligible(),
                t.candidateBWon(), t.candidatesEvaluated(), t.sims().simsA(), t.sims().simsB(), t.sims().retries(),
                t.sims().total(), fmt(ms(t.sims().nanosA())), fmt(ms(t.sims().nanosB())), t.sims().skippable(), t.sims().violations(),
                t.sims().aWon(), t.sims().aGainSum(), t.sims().aGainMax(), t.sims().aFewerCrafts());
        LOG.info(craft.PlanCapture.topGainsLogLine(t.sims().aTop()));
        return "load;dur=" + fmt(load) + ", plan;dur=" + fmt(plan) + ", depth;dur=" + fmt(depth)
                + ", map;dur=" + fmt(map) + ", total;dur=" + fmt(total) + ", cache;desc=" + t.cache()
                + ", candB;desc=\"" + t.candidateBWon() + "/" + t.candidatesEvaluated() + "\""
                + ", planA;dur=" + fmt(ms(t.sims().nanosA())) + ", planB;dur=" + fmt(ms(t.sims().nanosB()))
                + ", sims;desc=\"" + t.sims().simsA() + "/" + t.sims().simsB() + "/" + t.sims().retries() + "\""
                + ", candSkip;desc=\"" + t.sims().skippable() + "/" + t.sims().violations() + "\""
                + ", candA;desc=\"" + t.sims().aWon() + "/" + t.sims().aGainSum() + "/" + t.sims().aGainMax() + "/"
                + t.sims().aFewerCrafts() + "\"";
    }

    private static double ms(long nanos) {
        return nanos / 1_000_000.0;
    }

    private static String fmt(double ms) {
        return String.format(java.util.Locale.ROOT, "%.1f", ms);
    }

    /**
     * Explains how one selected recipe's output requirement is resolved in a Profit calculation.
     *
     * <p>The body is required and carries {@code recipeId} and the {@code calculation} it is
     * resolved in, the latter being this route's own table request contract, so scope kinds,
     * settings, defaults and validation are the established ones. Both are validated before a
     * calculation starts. The optional {@code basedOnCalculationId} is the table response's input
     * generation, which lets this response say whether it still explains that generation.
     *
     * <p>The service call is one <em>fresh</em> calculation with request-local state - never a
     * lookup of the earlier table request's result - and the response's row and tree are mapped
     * from the inputs that single operation captured, so they are compatible with each other by
     * construction.
     */
    @PostMapping(path = "/profit/resolution", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<CraftingProfitResolutionResponse> profitResolution(
            @RequestBody(required = false) CraftingProfitResolutionRequest request,
            HttpServletRequest http) throws Exception {

        requireSameOriginWhenKeyed(http);
        CraftingProfitResolutionRequest body = CraftingResolutionMapper.requireBody(request);
        int recipeId = CraftingResolutionMapper.requireProfitRecipeId(body.recipeId());
        CraftingProfitApiMapper.Effective effective = CraftingProfitApiMapper.toEffective(
                CraftingResolutionMapper.requireCalculation(body.calculation()));

        var keyed = keyedAdmission(http);
        CachedCraftingProfitService.ResolutionOutcome outcome = profitService.resolution(
                RequestAccountContext.scopeOf(http), recipeId, effective.toDiscChoice(),
                effective.toCraftingSettings(), body.basedOnCalculationId(), body.basedOnOrderBookVersion(), keyed,
                RequestAccountContext.required(http));

        CraftingProfitResolutionResponse.CalculationDto calculation =
                new CraftingProfitResolutionResponse.CalculationDto(effective.scope(), effective.settings());

        if (!outcome.hasResult()) {
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(new CraftingProfitResolutionResponse(
                    recipeId,
                    CraftingProfitResolutionResponse.STATUS_PENDING,
                    calculation,
                    outcome.consistency(),
                    CalculationFreshnessMapper.toDto(outcome.freshness()),
                    CraftingResolutionMapper.calculatedAt(),
                    null, null, null, null, null));
        }

        CraftingResolutionDetail detail = CraftingResolutionMapper.requireInCalculation(outcome.detail());

        return ResponseEntity.ok(new CraftingProfitResolutionResponse(
                detail.recipeId(),
                CraftingProfitResolutionResponse.STATUS_CALCULATED,
                calculation,
                outcome.consistency(),
                CalculationFreshnessMapper.toDto(outcome.freshness()),
                CraftingResolutionMapper.calculatedAt(),
                CraftingResolutionMapper.toRow(detail),
                CraftingResolutionMapper.treeStatus(detail),
                CraftingResolutionMapper.profitTreeBasis(detail),
                CraftingResolutionMapper.toTree(detail),
                CraftingResolutionMapper.toSellFromStock(detail)));
    }

    /**
     * A keyed calculation admits account work, so it is a state change: the established same-origin
     * check ({@link web.access.AccountAccessHttp#isSameOrigin}) runs before any proof or admission.
     * A keyless request is a pure cached read and needs no origin evidence.
     */
    private void requireSameOriginWhenKeyed(HttpServletRequest http) {
        if (web.access.AccountAccessHttp.presentedApiKey(http) != null && !accessHttp.isSameOrigin(http)) {
            throw new ForeignOriginException();
        }
    }

    /**
     * The transient proof a request carries, if any. A request without {@code X-GW2-API-Key} is a
     * pure cached read: it needs no key and admits no account refresh (STORY-API-011).
     */
    private static CachedCraftingProfitService.KeyedAdmission keyedAdmission(HttpServletRequest http) {
        String key = web.access.AccountAccessHttp.presentedApiKey(http);
        if (key == null) return null;
        return new CachedCraftingProfitService.KeyedAdmission(RequestAccountContext.required(http),
                web.access.AccountAccessHttp.presentedSessionId(http).orElseThrow(), key);
    }
}
