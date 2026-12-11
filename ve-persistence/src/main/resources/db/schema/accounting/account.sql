CREATE TABLE m1_account (
    id TEXT PRIMARY KEY NOT NULL, actor TEXT NOT NULL UNIQUE REFERENCES m1_actor(id),
    total INTEGER NOT NULL CHECK(total>=0), reserved INTEGER NOT NULL CHECK(reserved>=0 AND reserved<=total)
) STRICT;
