CREATE TABLE m1_actor_grant (
    id TEXT PRIMARY KEY NOT NULL,
    actor TEXT NOT NULL REFERENCES m1_actor(id),
    player TEXT NOT NULL,
    permission TEXT NOT NULL,
    granted_at INTEGER NOT NULL,
    granted_sequence INTEGER NOT NULL,
    revoked_at INTEGER,
    revoked_sequence INTEGER
) STRICT;
