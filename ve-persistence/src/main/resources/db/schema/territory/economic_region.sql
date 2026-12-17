CREATE TABLE ve_economic_region (
    id TEXT PRIMARY KEY NOT NULL,
    type TEXT NOT NULL CHECK (type IN ('CITY', 'RURAL', 'COLONY'))
) STRICT;
