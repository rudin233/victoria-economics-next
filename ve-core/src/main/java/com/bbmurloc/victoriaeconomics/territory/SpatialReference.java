package com.bbmurloc.victoriaeconomics.territory;

import java.util.Objects;
import java.util.UUID;

/** An opaque area key scoped to a logical instance, with geometry supplied by SpatialFacts. */
public record SpatialReference(UUID instanceId, String areaKey) {
    public SpatialReference {
        Objects.requireNonNull(instanceId);
        if (areaKey == null || areaKey.isBlank() || areaKey.indexOf(0) >= 0) {
            throw new IllegalArgumentException("Missing or invalid area key");
        }
    }
}
