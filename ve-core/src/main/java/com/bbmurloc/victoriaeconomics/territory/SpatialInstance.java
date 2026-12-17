package com.bbmurloc.victoriaeconomics.territory;

import java.util.Objects;
import java.util.UUID;

/** Stable logical identity. The generation ID, when present, refers to a Mining-owned record. */
public record SpatialInstance(UUID id, Kind kind, UUID generationId) {
    public enum Kind { OVERWORLD, COLONY }

    public SpatialInstance {
        Objects.requireNonNull(id);
        Objects.requireNonNull(kind);
        if ((kind == Kind.COLONY) != (generationId != null)) {
            throw new IllegalArgumentException("Only colony instances require a generation reference");
        }
    }
}
