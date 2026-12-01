package craft;

/** Which candidate plan a simulation selected when own materials and buying are both allowed (DOMAIN_SPEC.md section 22). */
public enum SimulationRoute {
    /** Each craft takes the route with the lowest effective cost. */
    PER_CRAFT,
    /** Owned materials are used first (a no-buy pass), then the requested policy. */
    OWNED_FIRST
}
