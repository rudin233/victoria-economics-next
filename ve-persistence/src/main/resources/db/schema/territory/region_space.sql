CREATE TABLE ve_region_space (
    region_id TEXT NOT NULL REFERENCES ve_economic_region(id) ON DELETE RESTRICT,
    instance_id TEXT NOT NULL REFERENCES ve_spatial_instance(id) ON DELETE RESTRICT,
    area_key TEXT NOT NULL CHECK (length(trim(area_key)) > 0 AND instr(area_key, char(0)) = 0),
    registered_at INTEGER NOT NULL CHECK (registered_at >= 0),
    PRIMARY KEY (instance_id, area_key)
) STRICT;
