CREATE TABLE m1_actor_audit (
    id INTEGER PRIMARY KEY,
    actor TEXT NOT NULL REFERENCES m1_actor(id),
    action TEXT NOT NULL,
    principal TEXT NOT NULL,
    basis TEXT NOT NULL,
    at_tick INTEGER NOT NULL,
    sequence INTEGER NOT NULL
) STRICT;
