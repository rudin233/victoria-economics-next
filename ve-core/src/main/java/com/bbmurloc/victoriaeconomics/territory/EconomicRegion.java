package com.bbmurloc.victoriaeconomics.territory;

import java.util.Objects;
import java.util.UUID;

/** A stable economic identity with independent, possibly historical spatial registrations. */
public record EconomicRegion(UUID id, Type type) {
    public enum Type {
        CITY(SpatialInstance.Kind.OVERWORLD),
        RURAL(SpatialInstance.Kind.OVERWORLD),
        COLONY(SpatialInstance.Kind.COLONY);

        private final SpatialInstance.Kind spaceKind;

        Type(SpatialInstance.Kind spaceKind) {
            this.spaceKind = spaceKind;
        }

        public SpatialInstance.Kind spaceKind() {
            return spaceKind;
        }
    }

    public EconomicRegion {
        Objects.requireNonNull(id);
        Objects.requireNonNull(type);
    }

    public EconomicRegion convertTo(Type target) {
        if (type.spaceKind() != Objects.requireNonNull(target).spaceKind()) {
            throw new IllegalArgumentException("Cannot convert between overworld and colony regions");
        }
        return target == type ? this : new EconomicRegion(id, target);
    }

    void requireCompatible(SpatialInstance instance) {
        if (type.spaceKind() != instance.kind()) {
            throw new IllegalArgumentException("Space is incompatible with the economic region type");
        }
    }
}
