CREATE TABLE ve_administrative_region (
    id TEXT PRIMARY KEY NOT NULL,
    parent_id TEXT REFERENCES ve_administrative_region(id) ON DELETE RESTRICT,
    instance_id TEXT NOT NULL REFERENCES ve_spatial_instance(id) ON DELETE RESTRICT,
    area_key TEXT NOT NULL CHECK (length(trim(area_key)) > 0 AND instr(area_key, char(0)) = 0),
    CHECK (parent_id <> id)
) STRICT;
