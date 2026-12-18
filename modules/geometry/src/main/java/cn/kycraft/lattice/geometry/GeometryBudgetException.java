package cn.kycraft.lattice.geometry;

/** A geometry operation exceeded one of its predeclared limits. */
public final class GeometryBudgetException extends GeometryException {
    private final GeometryBudget.Limit limit;
    private final long requested;
    private final long maximum;

    GeometryBudgetException(GeometryBudget.Limit limit, long requested, long maximum, String operation) {
        super(operation + " exceeded " + limit.name().toLowerCase() + " budget: requested "
                + requested + ", maximum " + maximum);
        this.limit = limit;
        this.requested = requested;
        this.maximum = maximum;
    }

    /**
     * @return the kind of limit that was exceeded
     */
    public GeometryBudget.Limit limit() {
        return limit;
    }

    /**
     * @return the observed or estimated amount required, in units of {@link #limit()}
     */
    public long requested() {
        return requested;
    }

    /**
     * @return the configured inclusive bound, in the same units as {@link #requested()}
     */
    public long maximum() {
        return maximum;
    }
}
