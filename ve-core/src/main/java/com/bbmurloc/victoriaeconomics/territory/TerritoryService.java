package com.bbmurloc.victoriaeconomics.territory;

import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import com.bbmurloc.victoriaeconomics.time.EconomicTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Internal registration use cases. All calls participate in the caller's economic transaction. */
public final class TerritoryService {
    public record RegionSpace(UUID regionId, SpatialReference area, EconomicTime registeredAt) {
        public RegionSpace {
            Objects.requireNonNull(regionId);
            Objects.requireNonNull(area);
            Objects.requireNonNull(registeredAt);
        }
    }

    public interface Repository {
        Optional<SpatialInstance> instance(UUID id);
        List<SpatialInstance> instances();
        void insertInstance(SpatialInstance instance);
        Optional<EconomicRegion> economicRegion(UUID id);
        void insertEconomicRegion(EconomicRegion region);
        void updateType(EconomicRegion region);
        List<RegionSpace> regionSpaces(UUID regionId);
        List<RegionSpace> spacesInInstance(UUID instanceId);
        void insertRegionSpace(RegionSpace space);
        List<AdministrativeRegion> administrativeRegions();
        void insertAdministrativeRegion(AdministrativeRegion region);
        void updateParent(AdministrativeRegion region);
    }

    private final Repository repository;

    public TerritoryService(Repository repository) {
        this.repository = Objects.requireNonNull(repository);
    }

    public void registerInstance(SpatialInstance instance, SpatialFacts facts) {
        if (repository.instance(instance.id()).isPresent()) {
            throw new IllegalArgumentException("Spatial instance identity is already registered");
        }
        requireCurrent(instance, facts);
        repository.insertInstance(instance);
    }

    public void registerEconomicRegion(Execution tx, EconomicRegion region, SpatialReference area, SpatialFacts facts) {
        if (repository.economicRegion(region.id()).isPresent()) {
            throw new IllegalArgumentException("Economic region identity is already registered");
        }
        var space = checkedRegistration(tx, region, area, facts);
        repository.insertEconomicRegion(region);
        repository.insertRegionSpace(space);
    }

    public void registerRegionSpace(Execution tx, UUID regionId, SpatialReference area, SpatialFacts facts) {
        repository.insertRegionSpace(checkedRegistration(tx, economicRegion(regionId), area, facts));
    }

    private RegionSpace checkedRegistration(Execution tx, EconomicRegion region, SpatialReference area, SpatialFacts facts) {
        var instance = instance(area.instanceId());
        region.requireCompatible(instance);
        requireCurrent(instance, facts);
        requireArea(area, facts);
        var registrations = repository.spacesInInstance(instance.id());
        if (registrations.stream().anyMatch(registered -> registered.area().equals(area))) {
            throw new IllegalArgumentException("Economic region space is already registered");
        }
        requireNoEconomicOverlap(region.id(), area, instance.kind(), registrations, facts);
        return new RegionSpace(region.id(), area, tx.at());
    }

    private static void requireNoEconomicOverlap(UUID regionId, SpatialReference area, SpatialInstance.Kind kind,
            List<RegionSpace> registrations, SpatialFacts facts) {
        for (var registered : registrations) {
            if (!registered.regionId().equals(regionId)) {
                requireArea(registered.area(), facts);
                if (facts.overlaps(kind, registered.area(), area)) {
                    throw new IllegalArgumentException("Economic region space overlaps an existing registration");
                }
            }
        }
    }

    public void convertEconomicRegion(UUID id, EconomicRegion.Type expected, EconomicRegion.Type target, SpatialFacts facts) {
        var region = economicRegion(id);
        if (region.type() != expected) {
            throw new IllegalArgumentException("Economic region type has changed");
        }
        var converted = region.convertTo(target);
        if (region.type() != converted.type()) {
            if (currentSpaces(id, facts).isEmpty()) {
                throw new IllegalArgumentException("Economic region has no current space");
            }
            repository.updateType(converted);
        }
    }

    /** Returns current registrations, without redirecting historical references to another instance. */
    public List<RegionSpace> currentSpaces(UUID id, SpatialFacts facts) {
        var region = economicRegion(id);
        var current = new ArrayList<RegionSpace>();
        for (var space : repository.regionSpaces(id)) {
            var instance = instance(space.area().instanceId());
            region.requireCompatible(instance);
            if (facts.isCurrent(instance)) {
                requireCompatibleBinding(instance, facts);
                requireArea(space.area(), facts);
                requireNoEconomicOverlap(id, space.area(), instance.kind(), repository.spacesInInstance(instance.id()), facts);
                current.add(space);
            }
        }
        return List.copyOf(current);
    }

    public void registerAdministrativeRegion(AdministrativeRegion region, SpatialFacts facts) {
        var regions = new ArrayList<>(repository.administrativeRegions());
        if (regions.stream().anyMatch(existing -> existing.id().equals(region.id()))) {
            throw new IllegalArgumentException("Administrative region identity is already registered");
        }
        requireAdministrativeSpace(region, facts);
        regions.add(region);
        AdministrativeHierarchy.validate(regions, facts);
        repository.insertAdministrativeRegion(region);
    }

    public void reparentAdministrativeRegion(UUID id, UUID parentId, SpatialFacts facts) {
        var regions = new ArrayList<>(repository.administrativeRegions());
        for (int i = 0; i < regions.size(); i++) {
            var region = regions.get(i);
            if (region.id().equals(id)) {
                var proposed = new AdministrativeRegion(id, parentId, region.area());
                requireAdministrativeSpace(proposed, facts);
                regions.set(i, proposed);
                AdministrativeHierarchy.validate(regions, facts);
                repository.updateParent(proposed);
                return;
            }
        }
        throw new IllegalArgumentException("Unknown administrative region");
    }

    private void requireAdministrativeSpace(AdministrativeRegion region, SpatialFacts facts) {
        var instance = instance(region.area().instanceId());
        if (instance.kind() != SpatialInstance.Kind.OVERWORLD) {
            throw new IllegalArgumentException("Colony administrative jurisdiction has not been established");
        }
        requireCurrent(instance, facts);
        requireArea(region.area(), facts);
    }

    private EconomicRegion economicRegion(UUID id) {
        return repository.economicRegion(id).orElseThrow(() -> new IllegalArgumentException("Unknown economic region"));
    }

    private SpatialInstance instance(UUID id) {
        return repository.instance(id).orElseThrow(() -> new IllegalArgumentException("Unknown spatial instance"));
    }

    private void requireCurrent(SpatialInstance instance, SpatialFacts facts) {
        if (!facts.isCurrent(instance)) {
            throw new IllegalArgumentException("Spatial instance is not current");
        }
        requireCompatibleBinding(instance, facts);
    }

    private void requireCompatibleBinding(SpatialInstance instance, SpatialFacts facts) {
        for (var other : repository.instances()) {
            if (!instance.id().equals(other.id()) && facts.bindingsConflict(instance, other)) {
                throw new IllegalArgumentException("Spatial instances have conflicting physical bindings");
            }
        }
    }

    private static void requireArea(SpatialReference area, SpatialFacts facts) {
        if (!facts.areaExists(area)) {
            throw new IllegalArgumentException("Spatial area is unavailable");
        }
    }
}
