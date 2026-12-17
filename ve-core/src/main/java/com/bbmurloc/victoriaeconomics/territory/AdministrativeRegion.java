package com.bbmurloc.victoriaeconomics.territory;

import java.util.Objects;
import java.util.UUID;

/** Administrative jurisdiction. A null parent denotes a root. */
public record AdministrativeRegion(UUID id, UUID parentId, SpatialReference area) {
    public AdministrativeRegion {
        Objects.requireNonNull(id);
        Objects.requireNonNull(area);
        if (id.equals(parentId)) {
            throw new IllegalArgumentException("An administrative region cannot be its own parent");
        }
    }
}
