package craft;

import java.math.BigDecimal;
import java.util.List;

/**
 * Variable output of one craft. {@code mean} is the exact expected number of output units per craft
 * (a decimal, never a float); {@code min} and {@code max} are the guaranteed bounds. {@code meanSource} says where
 * the mean comes from: {@link MeanSource#WIKI} (a verified wiki mean) or {@link MeanSource#MIDPOINT} (an estimate:
 * the midpoint of min..max, marked as such), {@link MeanSource#DISCRETE} (a set of discrete amounts, see {@link Amount}) or
 * {@link MeanSource#TYPICAL} (one typical amount, shown as "about"). A recipe with no numbers at all has no {@code ExpectedYield}.
 * Only {@code min} is ever treated as guaranteed stock; the fractional expectation is for estimated economics.
 */
public record ExpectedYield(BigDecimal mean, int min, int max, MeanSource meanSource, List<Amount> amounts) {

    /** Where the mean comes from. */
    public enum MeanSource { WIKI, MIDPOINT, DISCRETE, TYPICAL }

    /** One possible amount; {@code chance} is null when the wiki gives none, {@code rare} marks a rare outcome. */
    public record Amount(int count, BigDecimal chance, boolean rare, boolean approximate) { }

    public ExpectedYield(BigDecimal mean, int min, int max) {
        this(mean, min, max, MeanSource.WIKI);
    }

    public ExpectedYield(BigDecimal mean, int min, int max, MeanSource meanSource) {
        this(mean, min, max, meanSource, List.of());
    }

    public ExpectedYield {
        amounts = List.copyOf(amounts);
        if (meanSource == null || mean == null || min <= 0 || max < min
                || mean.compareTo(BigDecimal.valueOf(min)) < 0 || mean.compareTo(BigDecimal.valueOf(max)) > 0) {
            throw new IllegalArgumentException("expected yield needs 0 < min <= mean <= max");
        }
    }

    public static ExpectedYield of(String mean, int min, int max) {
        return new ExpectedYield(new BigDecimal(mean), min, max);
    }

    public static ExpectedYield of(String mean, int min, int max, MeanSource meanSource) {
        return new ExpectedYield(new BigDecimal(mean), min, max, meanSource);
    }

    /** Whole batches for a desired expected net output; seeds reused by later batches are not new output. */
    public long estimatedBatchesForOutput(long outputUnits, int selfSeedUnits) {
        if (outputUnits <= 0 || selfSeedUnits < 0) throw new IllegalArgumentException("positive output and nonnegative seed required");
        long reusedPerBatch = Math.min(selfSeedUnits, min);
        BigDecimal required = BigDecimal.valueOf(outputUnits).subtract(BigDecimal.valueOf(reusedPerBatch));
        if (required.signum() <= 0) return 1;
        BigDecimal netPerBatch = mean.subtract(BigDecimal.valueOf(reusedPerBatch));
        if (netPerBatch.signum() <= 0) throw new IllegalArgumentException("recipe has no expected net output gain");
        return required.divide(netPerBatch, 0, java.math.RoundingMode.CEILING).longValueExact();
    }

    /**
     * Gross copper for {@code units} expected units (may be fractional) at {@code unitCopper}: the single documented
     * copper boundary, rounded down so an estimate never claims a fraction of a copper it cannot sell.
     */
    public static long floorCopper(BigDecimal units, int unitCopper) {
        if (units.signum() <= 0 || unitCopper <= 0) return 0;
        return units.multiply(BigDecimal.valueOf(unitCopper)).setScale(0, java.math.RoundingMode.FLOOR).longValueExact();
    }
}
