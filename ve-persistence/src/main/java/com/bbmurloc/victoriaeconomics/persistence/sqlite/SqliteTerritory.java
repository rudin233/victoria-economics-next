package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.territory.AdministrativeRegion;
import com.bbmurloc.victoriaeconomics.territory.EconomicRegion;
import com.bbmurloc.victoriaeconomics.territory.SpatialInstance;
import com.bbmurloc.victoriaeconomics.territory.SpatialReference;
import com.bbmurloc.victoriaeconomics.territory.TerritoryService.RegionSpace;
import com.bbmurloc.victoriaeconomics.territory.TerritoryService.Repository;
import com.bbmurloc.victoriaeconomics.time.EconomicTime;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Territory persistence on the existing economic transaction connection. */
public final class SqliteTerritory implements Repository {
    private final SqliteDatabase database;

    public SqliteTerritory(SqliteDatabase database) {
        this.database = Objects.requireNonNull(database);
    }

    @Override
    public Optional<SpatialInstance> instance(UUID id) {
        return database.currentWrite().query(
                "SELECT id, kind, generation_id FROM ve_spatial_instance WHERE id = ?",
                SqliteTerritory::readInstance, id.toString()).stream().findFirst();
    }

    @Override
    public List<SpatialInstance> instances() {
        return database.currentWrite().query("SELECT id, kind, generation_id FROM ve_spatial_instance ORDER BY id",
                SqliteTerritory::readInstance);
    }

    @Override
    public void insertInstance(SpatialInstance instance) {
        database.currentWrite().update("INSERT INTO ve_spatial_instance (id, kind, generation_id) VALUES (?, ?, ?)",
                instance.id().toString(), instance.kind().name(), textOrNull(instance.generationId()));
    }

    @Override
    public Optional<EconomicRegion> economicRegion(UUID id) {
        return database.currentWrite().query("SELECT id, type FROM ve_economic_region WHERE id = ?",
                row -> new EconomicRegion(UUID.fromString(row.getString("id")),
                        EconomicRegion.Type.valueOf(row.getString("type"))), id.toString()).stream().findFirst();
    }

    @Override
    public void insertEconomicRegion(EconomicRegion region) {
        database.currentWrite().update("INSERT INTO ve_economic_region (id, type) VALUES (?, ?)",
                region.id().toString(), region.type().name());
    }

    @Override
    public void updateType(EconomicRegion region) {
        requireUpdated(database.currentWrite().update("UPDATE ve_economic_region SET type = ? WHERE id = ?",
                region.type().name(), region.id().toString()));
    }

    @Override
    public List<RegionSpace> regionSpaces(UUID regionId) {
        return database.currentWrite().query("""
                SELECT region_id, instance_id, area_key, registered_at
                FROM ve_region_space WHERE region_id = ? ORDER BY registered_at, instance_id, area_key
                """, SqliteTerritory::readSpace, regionId.toString());
    }

    @Override
    public List<RegionSpace> spacesInInstance(UUID instanceId) {
        return database.currentWrite().query("""
                SELECT region_id, instance_id, area_key, registered_at
                FROM ve_region_space WHERE instance_id = ? ORDER BY area_key
                """, SqliteTerritory::readSpace, instanceId.toString());
    }

    @Override
    public void insertRegionSpace(RegionSpace space) {
        database.currentWrite().update("""
                INSERT INTO ve_region_space (region_id, instance_id, area_key, registered_at) VALUES (?, ?, ?, ?)
                """, space.regionId().toString(), space.area().instanceId().toString(), space.area().areaKey(),
                space.registeredAt().tick());
    }

    @Override
    public List<AdministrativeRegion> administrativeRegions() {
        return database.currentWrite().query("""
                SELECT id, parent_id, instance_id, area_key FROM ve_administrative_region ORDER BY id
                """, row -> new AdministrativeRegion(UUID.fromString(row.getString("id")),
                uuidOrNull(row.getString("parent_id")), readArea(row)));
    }

    @Override
    public void insertAdministrativeRegion(AdministrativeRegion region) {
        database.currentWrite().update("""
                INSERT INTO ve_administrative_region (id, parent_id, instance_id, area_key) VALUES (?, ?, ?, ?)
                """, region.id().toString(), textOrNull(region.parentId()), region.area().instanceId().toString(),
                region.area().areaKey());
    }

    @Override
    public void updateParent(AdministrativeRegion region) {
        requireUpdated(database.currentWrite().update("UPDATE ve_administrative_region SET parent_id = ? WHERE id = ?",
                textOrNull(region.parentId()), region.id().toString()));
    }

    private static SpatialInstance readInstance(ResultSet row) throws SQLException {
        return new SpatialInstance(UUID.fromString(row.getString("id")),
                SpatialInstance.Kind.valueOf(row.getString("kind")), uuidOrNull(row.getString("generation_id")));
    }

    private static RegionSpace readSpace(ResultSet row) throws SQLException {
        return new RegionSpace(UUID.fromString(row.getString("region_id")), readArea(row),
                new EconomicTime(row.getLong("registered_at")));
    }

    private static SpatialReference readArea(ResultSet row) throws SQLException {
        return new SpatialReference(UUID.fromString(row.getString("instance_id")), row.getString("area_key"));
    }

    private static UUID uuidOrNull(String value) {
        return value == null ? null : UUID.fromString(value);
    }

    private static String textOrNull(UUID value) {
        return value == null ? null : value.toString();
    }

    private static void requireUpdated(int count) {
        if (count != 1) {
            throw new IllegalStateException("Territory update did not match one record");
        }
    }
}
