CREATE TABLE ve_schema_identity (
    singleton INTEGER PRIMARY KEY CHECK (singleton = 1),
    definition_fingerprint TEXT NOT NULL,
    catalog_fingerprint TEXT NOT NULL
) STRICT;
