package com.bbmurloc.victoriaeconomics.territory;

import java.util.Objects;
import java.util.UUID;

/** A block position in a specific logical space instance. */
public record SpatialPosition(UUID instanceId, int x, int y, int z) {
    public SpatialPosition {
        Objects.requireNonNull(instanceId);
    }
}
