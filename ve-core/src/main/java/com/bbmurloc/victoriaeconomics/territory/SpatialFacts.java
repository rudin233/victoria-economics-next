package com.bbmurloc.victoriaeconomics.territory;

/**
 * Validated facts for a single use case. Lookups must be local and non-blocking inside
 * the economic transaction. An unknown or unreliable fact must reject the operation.
 */
public interface SpatialFacts {
    /** Whether the instance is valid for new normal economic use. Unknown status must throw. */
    boolean isCurrent(SpatialInstance instance);

    boolean areaExists(SpatialReference area);

    /** Called only for areas of the same instance. */
    boolean containsHorizontally(SpatialReference outer, SpatialReference inner);

    /** Called only for areas of the same instance. Overworld uses XZ and colonies use XYZ. */
    boolean overlaps(SpatialInstance.Kind kind, SpatialReference first, SpatialReference second);

    /**
     * Whether two distinct instances have simultaneous and intersecting physical bindings.
     * An instance closed to normal use may still occupy its binding during clearance.
     */
    boolean bindingsConflict(SpatialInstance first, SpatialInstance second);
}
