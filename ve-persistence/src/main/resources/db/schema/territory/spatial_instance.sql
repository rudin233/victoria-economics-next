CREATE TABLE ve_spatial_instance (
    id TEXT PRIMARY KEY NOT NULL,
    kind TEXT NOT NULL CHECK (kind IN ('OVERWORLD', 'COLONY')),
    generation_id TEXT,
    CHECK ((kind = 'COLONY') = (generation_id IS NOT NULL))
) STRICT;
