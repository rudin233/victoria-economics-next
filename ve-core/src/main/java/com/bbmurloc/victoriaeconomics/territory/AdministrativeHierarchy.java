package com.bbmurloc.victoriaeconomics.territory;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class AdministrativeHierarchy {
    private AdministrativeHierarchy() {}

    static void validate(List<AdministrativeRegion> regions, SpatialFacts facts) {
        var byId = new HashMap<UUID, AdministrativeRegion>();
        for (var region : regions) {
            byId.put(region.id(), region);
        }
        var depths = new HashMap<UUID, Integer>();
        for (var region : regions) {
            depths.put(region.id(), depth(region, byId));
        }
        for (int i = 0; i < regions.size(); i++) {
            var region = regions.get(i);
            if (region.parentId() != null) {
                var parent = byId.get(region.parentId());
                if (!sameInstance(parent, region) || !facts.containsHorizontally(parent.area(), region.area())) {
                    throw new IllegalArgumentException("Administrative region lies outside its parent");
                }
            }
            for (int j = 0; j < i; j++) {
                var peer = regions.get(j);
                if (depths.get(region.id()).equals(depths.get(peer.id())) && sameInstance(region, peer)
                        && facts.overlaps(SpatialInstance.Kind.OVERWORLD, region.area(), peer.area())) {
                    throw new IllegalArgumentException("Administrative regions at the same level overlap");
                }
            }
        }
    }

    private static boolean sameInstance(AdministrativeRegion a, AdministrativeRegion b) {
        return a.area().instanceId().equals(b.area().instanceId());
    }

    private static int depth(AdministrativeRegion region, Map<UUID, AdministrativeRegion> byId) {
        var visited = new HashSet<UUID>();
        visited.add(region.id());
        for (UUID parent = region.parentId(); parent != null; parent = byId.get(parent).parentId()) {
            if (!visited.add(parent)) {
                throw new IllegalArgumentException("Administrative hierarchy contains a cycle");
            }
            if (!byId.containsKey(parent)) {
                throw new IllegalArgumentException("Unknown administrative parent");
            }
        }
        return visited.size() - 1;
    }
}
