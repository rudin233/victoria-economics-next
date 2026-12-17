package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.territory.AdministrativeRegion;
import com.bbmurloc.victoriaeconomics.territory.EconomicRegion;
import com.bbmurloc.victoriaeconomics.territory.SpatialFacts;
import com.bbmurloc.victoriaeconomics.territory.SpatialInstance;
import com.bbmurloc.victoriaeconomics.territory.SpatialReference;
import com.bbmurloc.victoriaeconomics.territory.TerritoryService;
import com.bbmurloc.victoriaeconomics.territory.TerritoryService.RegionSpace;
import com.bbmurloc.victoriaeconomics.time.EconomicDuration;
import com.bbmurloc.victoriaeconomics.time.EconomicTime;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.bbmurloc.victoriaeconomics.persistence.sqlite.M1LedgerTest.get;
import static com.bbmurloc.victoriaeconomics.persistence.sqlite.M1LedgerTest.runtime;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TerritoryIntegrationTest {
    @TempDir Path directory;

    @Test
    void rejectsAdministrativeCyclesOverlapAndNonContainment() throws Exception {
        var facts = new TestFacts();
        var world = facts.instance("overworld", null, strip(0, 100));
        var root = administrative(facts, world, null, "root", strip(0, 50));
        var child = administrative(facts, world, root.id(), "child", strip(0, 10));
        var touching = administrative(facts, world, root.id(), "touching", strip(10, 20));
        var overlapping = administrative(facts, world, root.id(), "overlap", strip(9, 11));
        var outside = administrative(facts, world, root.id(), "outside", strip(40, 60));
        var orphan = administrative(facts, world, UUID.randomUUID(), "orphan", strip(20, 30));
        var city = new EconomicRegion(UUID.randomUUID(), EconomicRegion.Type.CITY);
        try (var db = SqliteDatabase.open(directory.resolve("administration.sqlite")); var clock = runtime(db)) {
            var repository = new SqliteTerritory(db);
            var territory = new TerritoryService(repository);
            get(clock.submit(tx -> {
                territory.registerInstance(world, facts);
                territory.registerAdministrativeRegion(root, facts);
                territory.registerAdministrativeRegion(child, facts);
                territory.registerAdministrativeRegion(touching, facts);
                territory.registerEconomicRegion(tx, city, child.area(), facts);
                return null;
            }));

            assertThatThrownBy(() -> get(clock.submit(tx -> {
                territory.reparentAdministrativeRegion(root.id(), child.id(), facts);
                return null;
            }))).hasRootCauseMessage("Administrative hierarchy contains a cycle");
            assertThatThrownBy(() -> get(clock.submit(tx -> {
                territory.registerAdministrativeRegion(overlapping, facts);
                return null;
            }))).hasRootCauseMessage("Administrative regions at the same level overlap");
            assertThatThrownBy(() -> get(clock.submit(tx -> {
                territory.registerAdministrativeRegion(outside, facts);
                return null;
            }))).hasRootCauseMessage("Administrative region lies outside its parent");
            assertThatThrownBy(() -> get(clock.submit(tx -> {
                territory.registerAdministrativeRegion(orphan, facts);
                return null;
            }))).hasRootCauseMessage("Unknown administrative parent");
            assertThat(get(clock.submit(tx -> repository.administrativeRegions())).result())
                    .containsExactlyInAnyOrder(root, child, touching);
        }
    }

    @Test
    void economicRegionsRecheckProjectionAndTypeInsideTheWriteTransaction() throws Exception {
        var facts = new TestFacts();
        var world = facts.instance("overworld", null, strip(0, 100));
        var town = new EconomicRegion(UUID.randomUUID(), EconomicRegion.Type.CITY);
        var area = facts.area(world, "town", strip(0, 10));
        var elevated = facts.area(world, "elevated", new Box(0, 20, 0, 10, 30, 20));
        var nextDoor = facts.area(world, "next-door", strip(10, 20));
        var rural = new EconomicRegion(UUID.randomUUID(), EconomicRegion.Type.RURAL);
        var colony = new EconomicRegion(UUID.randomUUID(), EconomicRegion.Type.COLONY);
        try (var db = SqliteDatabase.open(directory.resolve("regions.sqlite")); var clock = runtime(db)) {
            var repository = new SqliteTerritory(db);
            var territory = new TerritoryService(repository);
            get(clock.submit(tx -> {
                territory.registerInstance(world, facts);
                territory.registerEconomicRegion(tx, town, area, facts);
                return null;
            }));
            assertThatThrownBy(() -> get(clock.submit(tx -> {
                territory.registerEconomicRegion(tx, rural, elevated, facts);
                return null;
            }))).hasRootCauseMessage("Economic region space overlaps an existing registration");
            assertThatThrownBy(() -> get(clock.submit(tx -> {
                territory.registerEconomicRegion(tx, colony, nextDoor, facts);
                return null;
            }))).hasRootCauseMessage("Space is incompatible with the economic region type");

            get(clock.submit(tx -> {
                territory.registerEconomicRegion(tx, rural, nextDoor, facts);
                territory.convertEconomicRegion(town.id(), town.type(), EconomicRegion.Type.RURAL, facts);
                return null;
            }));
            assertThatThrownBy(() -> get(clock.submit(tx -> {
                territory.convertEconomicRegion(town.id(), town.type(), EconomicRegion.Type.RURAL, facts);
                return null;
            }))).hasRootCauseMessage("Economic region type has changed");
            assertThat(get(clock.submit(tx -> repository.economicRegion(town.id()))).result())
                    .contains(new EconomicRegion(town.id(), EconomicRegion.Type.RURAL));
            assertThat(get(clock.submit(tx -> territory.currentSpaces(town.id(), facts))).result())
                    .extracting(RegionSpace::area).containsExactly(area);
        }
    }

    @Test
    void currentSpaceUseRejectsNewConflictsWithoutRewritingRegistrations() throws Exception {
        var facts = new TestFacts();
        var world = facts.instance("overworld", null, strip(0, 100));
        var city = new EconomicRegion(UUID.randomUUID(), EconomicRegion.Type.CITY);
        var rural = new EconomicRegion(UUID.randomUUID(), EconomicRegion.Type.RURAL);
        var cityArea = facts.area(world, "city", strip(0, 10));
        var ruralArea = facts.area(world, "rural", strip(10, 20));
        try (var db = SqliteDatabase.open(directory.resolve("changed-area.sqlite")); var clock = runtime(db)) {
            var repository = new SqliteTerritory(db);
            var territory = new TerritoryService(repository);
            get(clock.submit(tx -> {
                territory.registerInstance(world, facts);
                territory.registerEconomicRegion(tx, city, cityArea, facts);
                territory.registerEconomicRegion(tx, rural, ruralArea, facts);
                return null;
            }));

            facts.area(world, "rural", strip(9, 20));
            assertThatThrownBy(() -> get(clock.submit(tx -> {
                territory.convertEconomicRegion(city.id(), city.type(), EconomicRegion.Type.RURAL, facts);
                return null;
            }))).hasRootCauseMessage("Economic region space overlaps an existing registration");

            facts.areas.remove(ruralArea);
            assertThatThrownBy(() -> get(clock.submit(tx -> territory.currentSpaces(city.id(), facts))))
                    .hasRootCauseMessage("Spatial area is unavailable");
            get(clock.submit(tx -> {
                assertThat(repository.economicRegion(city.id())).contains(city);
                assertThat(repository.regionSpaces(city.id())).extracting(RegionSpace::area).containsExactly(cityArea);
                assertThat(repository.regionSpaces(rural.id())).extracting(RegionSpace::area).containsExactly(ruralArea);
                return null;
            }));
        }
    }

    @Test
    void colonyGenerationKeepsHistoricalReferencesAcrossRestart() throws Exception {
        var facts = new TestFacts();
        UUID before = UUID.randomUUID();
        UUID after = UUID.randomUUID();
        var old = facts.instance("caves", before, strip(0, 100));
        var colony = new EconomicRegion(UUID.randomUUID(), EconomicRegion.Type.COLONY);
        var other = facts.instance("other-caves", UUID.randomUUID(), strip(0, 100));
        var oldArea = facts.area(old, "mining", strip(0, 10));
        var otherArea = facts.area(other, "mining", strip(0, 10));
        Path file = directory.resolve("history.sqlite");

        try (var db = SqliteDatabase.open(file); var clock = runtime(db)) {
            var territory = new TerritoryService(new SqliteTerritory(db));
            get(clock.submit(tx -> {
                territory.registerInstance(old, facts);
                territory.registerEconomicRegion(tx, colony, oldArea, facts);
                territory.registerInstance(other, facts);
                territory.registerEconomicRegion(tx, new EconomicRegion(UUID.randomUUID(), EconomicRegion.Type.COLONY),
                        otherArea, facts);
                return null;
            }));
            get(clock.advance(new EconomicDuration(12)));
        }

        var next = facts.instance("caves", after, strip(0, 100));
        var nextArea = facts.area(next, "mining", strip(0, 10));
        facts.setAvailability(old, false, true);
        try (var db = SqliteDatabase.open(file); var clock = runtime(db)) {
            var repository = new SqliteTerritory(db);
            var territory = new TerritoryService(repository);
            assertThat(get(clock.submit(tx -> territory.currentSpaces(colony.id(), facts))).result()).isEmpty();
            assertThatThrownBy(() -> get(clock.submit(tx -> {
                territory.registerInstance(next, facts);
                return null;
            }))).hasRootCauseMessage("Spatial instances have conflicting physical bindings");

            facts.setAvailability(old, false, false);
            facts.areas.remove(oldArea); // A cleared map need not keep its geometry.
            var receipt = get(clock.submit(tx -> {
                territory.registerInstance(next, facts);
                territory.registerRegionSpace(tx, colony.id(), nextArea, facts);
                return territory.currentSpaces(colony.id(), facts);
            }));
            assertThat(receipt.executedAt()).isEqualTo(new EconomicTime(12));
            assertThat(receipt.result()).containsExactly(new RegionSpace(colony.id(), nextArea, new EconomicTime(12)));
            assertThatThrownBy(() -> get(clock.submit(tx -> {
                territory.registerRegionSpace(tx, colony.id(), oldArea, facts);
                return null;
            }))).hasRootCauseMessage("Spatial instance is not current");
        }

        try (var db = SqliteDatabase.open(file); var clock = runtime(db)) {
            var repository = new SqliteTerritory(db);
            get(clock.submit(tx -> {
                assertThat(repository.instance(old.id())).contains(old);
                assertThat(repository.instance(next.id())).contains(next);
                assertThat(repository.economicRegion(colony.id())).contains(colony);
                assertThat(repository.regionSpaces(colony.id())).containsExactly(
                        new RegionSpace(colony.id(), oldArea, new EconomicTime(0)),
                        new RegionSpace(colony.id(), nextArea, new EconomicTime(12)));
                return null;
            }));
        }
    }

    @Test
    void colonyUsesThreeDimensionsAndRejectsUnverifiedArea() throws Exception {
        var facts = new TestFacts();
        var colony = facts.instance("caves", UUID.randomUUID(), strip(0, 100));
        var ground = facts.area(colony, "ground", strip(0, 10));
        var elevated = facts.area(colony, "above", new Box(0, 10, 0, 10, 20, 20));
        var intrusion = facts.area(colony, "intrusion", new Box(0, 9, 0, 10, 11, 20));
        var missing = new SpatialReference(colony.id(), "missing");
        var region = new EconomicRegion(UUID.randomUUID(), EconomicRegion.Type.COLONY);
        var above = new EconomicRegion(UUID.randomUUID(), EconomicRegion.Type.COLONY);
        try (var db = SqliteDatabase.open(directory.resolve("three-dimensional.sqlite")); var clock = runtime(db)) {
            var territory = new TerritoryService(new SqliteTerritory(db));
            get(clock.submit(tx -> {
                territory.registerInstance(colony, facts);
                territory.registerEconomicRegion(tx, region, ground, facts);
                territory.registerEconomicRegion(tx, above, elevated, facts);
                return null;
            }));
            assertThatThrownBy(() -> get(clock.submit(tx -> {
                territory.registerRegionSpace(tx, above.id(), missing, facts);
                return null;
            }))).hasRootCauseMessage("Spatial area is unavailable");
            assertThatThrownBy(() -> get(clock.submit(tx -> {
                territory.registerRegionSpace(tx, above.id(), intrusion, facts);
                return null;
            }))).hasRootCauseMessage("Economic region space overlaps an existing registration");
            assertThatThrownBy(() -> get(clock.submit(tx -> {
                territory.registerRegionSpace(tx, above.id(), elevated, facts);
                return null;
            }))).hasRootCauseMessage("Economic region space is already registered");
            assertThatThrownBy(() -> get(clock.submit(tx -> {
                territory.registerAdministrativeRegion(new AdministrativeRegion(UUID.randomUUID(), null, ground), facts);
                return null;
            }))).hasRootCauseMessage("Colony administrative jurisdiction has not been established");
        }
    }

    @Test
    void conflictingNewInstancesInTheSamePhysicalSpaceCannotBothRegister() throws Exception {
        var facts = new TestFacts();
        var first = facts.instance("caves", UUID.randomUUID(), strip(0, 50));
        var conflicting = facts.instance("caves", UUID.randomUUID(), strip(40, 60));
        var separate = facts.instance("caves", UUID.randomUUID(), strip(50, 100));
        try (var db = SqliteDatabase.open(directory.resolve("physical-conflict.sqlite")); var clock = runtime(db)) {
            var repository = new SqliteTerritory(db);
            var territory = new TerritoryService(repository);
            var firstRegistration = clock.submit(tx -> {
                territory.registerInstance(first, facts);
                return null;
            });
            var secondRegistration = clock.submit(tx -> {
                territory.registerInstance(conflicting, facts);
                return null;
            });
            get(firstRegistration);
            assertThatThrownBy(() -> get(secondRegistration))
                    .hasRootCauseMessage("Spatial instances have conflicting physical bindings");
            assertThat(get(clock.submit(tx -> {
                territory.registerInstance(separate, facts);
                return repository.instances();
            })).result()).containsExactlyInAnyOrder(first, separate);
        }
    }

    @Test
    void failedSecondWriteRollsBackRegionAndLeavesWriterUsable() throws Exception {
        var facts = new TestFacts();
        var world = facts.instance("overworld", null, strip(0, 100));
        var area = facts.area(world, "town", strip(0, 10));
        var town = new EconomicRegion(UUID.randomUUID(), EconomicRegion.Type.CITY);
        var failure = new AtomicInteger();
        Path path = directory.resolve("partial.sqlite");
        try (var db = SqliteDatabase.open(path, SqliteSchema.current(), file -> M1SettlementTest.faulting(
                SqliteConnections.open(file, false, false), "INSERT INTO ve_region_space", failure));
                var clock = runtime(db)) {
            var repository = new SqliteTerritory(db);
            var territory = new TerritoryService(repository);
            get(clock.submit(tx -> {
                territory.registerInstance(world, facts);
                return null;
            }));
            failure.set(1);
            assertThatThrownBy(() -> get(clock.submit(tx -> {
                territory.registerEconomicRegion(tx, town, area, facts);
                return null;
            }))).hasCauseInstanceOf(SqliteFailure.class);
            get(clock.submit(tx -> {
                assertThat(repository.economicRegion(town.id())).isEmpty();
                assertThat(repository.spacesInInstance(world.id())).isEmpty();
                territory.registerEconomicRegion(tx, town, area, facts);
                return null;
            }));
        }
        try (var db = SqliteDatabase.open(path); var clock = runtime(db)) {
            var repository = new SqliteTerritory(db);
            assertThat(get(clock.submit(tx -> repository.regionSpaces(town.id()))).result())
                    .extracting(RegionSpace::area).containsExactly(area);
        }
    }

    @Test
    void sqliteRejectsInvalidKindAndDanglingReferences() throws Exception {
        try (var db = SqliteDatabase.open(directory.resolve("constraints.sqlite"))) {
            var repository = new SqliteTerritory(db);
            UUID missing = UUID.randomUUID();
            assertThatThrownBy(repository::instances).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> db.submit(() -> db.inTransaction(() -> db.currentWrite().update("""
                    INSERT INTO ve_spatial_instance (id, kind) VALUES (?, 'COLONY')
                    """, missing.toString()))).get(10, TimeUnit.SECONDS)).hasCauseInstanceOf(SqliteFailure.class);
            var space = new RegionSpace(missing, new SpatialReference(missing, "lost"), new EconomicTime(0));
            assertThatThrownBy(() -> db.submit(() -> db.inTransaction(() -> {
                repository.insertRegionSpace(space);
                return null;
            })).get(10, TimeUnit.SECONDS)).hasCauseInstanceOf(SqliteFailure.class);
        }
    }

    @Test
    void incompatiblePreTerritoryLedgerIsPreserved() throws Exception {
        Path path = directory.resolve("legacy.sqlite");
        var legacySchema = SqliteSchema.load("/db/schema/actor/actor.sql");
        try (var db = SqliteDatabase.open(path, legacySchema, file -> SqliteConnections.open(file, false, false))) {
            db.submit(() -> db.inTransaction(() -> db.currentWrite().update("""
                    INSERT INTO m1_actor VALUES ('legacy', 'PERSONAL', 'ACTIVE', 'fixture', 0, 1)
                    """))).get(10, TimeUnit.SECONDS);
        }
        byte[] original = Files.readAllBytes(path);
        assertThatThrownBy(() -> SqliteDatabase.open(path)).isInstanceOfSatisfying(
                SqliteFailure.class, problem -> assertThat(problem.kind()).isEqualTo(SqliteFailure.Kind.SCHEMA_MISMATCH));
        assertThat(Files.readAllBytes(path)).containsExactly(original);
        try (var db = SqliteDatabase.open(path, legacySchema, file -> SqliteConnections.open(file, false, false))) {
            var actors = db.read(scope -> scope.query("SELECT id FROM m1_actor", row -> row.getString(1)));
            assertThat(actors).containsExactly("legacy");
        }
    }

    private static AdministrativeRegion administrative(
            TestFacts facts, SpatialInstance instance, UUID parent, String key, Box box) {
        return new AdministrativeRegion(UUID.randomUUID(), parent, facts.area(instance, key, box));
    }

    private static Box strip(int minX, int maxX) {
        return new Box(minX, 0, 0, maxX, 10, 20);
    }

    /** Half-open boxes are only test inputs. No world coordinate convention is assumed by production code. */
    private record Box(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        boolean overlapsHorizontally(Box other) {
            return minX < other.maxX && maxX > other.minX && minZ < other.maxZ && maxZ > other.minZ;
        }

        boolean overlaps(Box other) {
            return overlapsHorizontally(other) && minY < other.maxY && maxY > other.minY;
        }

        boolean containsHorizontally(Box other) {
            return minX <= other.minX && maxX >= other.maxX && minZ <= other.minZ && maxZ >= other.maxZ;
        }
    }

    private record Binding(String dimension, Box bounds, boolean current, boolean occupied) {}

    private static final class TestFacts implements SpatialFacts {
        private final Map<UUID, Binding> bindings = new HashMap<>();
        private final Map<SpatialReference, Box> areas = new HashMap<>();

        SpatialInstance instance(String dimension, UUID generation, Box bounds) {
            var kind = generation == null ? SpatialInstance.Kind.OVERWORLD : SpatialInstance.Kind.COLONY;
            var instance = new SpatialInstance(UUID.randomUUID(), kind, generation);
            bindings.put(instance.id(), new Binding(dimension, bounds, true, true));
            return instance;
        }

        SpatialReference area(SpatialInstance instance, String key, Box bounds) {
            var reference = new SpatialReference(instance.id(), key);
            areas.put(reference, bounds);
            return reference;
        }

        void setAvailability(SpatialInstance instance, boolean current, boolean occupied) {
            var old = bindings.get(instance.id());
            bindings.put(instance.id(), new Binding(old.dimension(), old.bounds(), current, occupied));
        }

        @Override
        public boolean isCurrent(SpatialInstance instance) {
            return bindings.get(instance.id()).current();
        }

        @Override
        public boolean areaExists(SpatialReference area) {
            return areas.containsKey(area);
        }

        @Override
        public boolean containsHorizontally(SpatialReference outer, SpatialReference inner) {
            assertThat(outer.instanceId()).isEqualTo(inner.instanceId());
            return areas.get(outer).containsHorizontally(areas.get(inner));
        }

        @Override
        public boolean overlaps(SpatialInstance.Kind kind, SpatialReference first, SpatialReference second) {
            assertThat(first.instanceId()).isEqualTo(second.instanceId());
            return kind == SpatialInstance.Kind.OVERWORLD
                    ? areas.get(first).overlapsHorizontally(areas.get(second))
                    : areas.get(first).overlaps(areas.get(second));
        }

        @Override
        public boolean bindingsConflict(SpatialInstance first, SpatialInstance second) {
            var a = bindings.get(first.id());
            var b = bindings.get(second.id());
            return a.occupied() && b.occupied() && a.dimension().equals(b.dimension()) && a.bounds().overlaps(b.bounds());
        }
    }
}
