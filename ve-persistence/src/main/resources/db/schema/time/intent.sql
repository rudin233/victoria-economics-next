CREATE TABLE ve_time_intent (
    intent_key TEXT PRIMARY KEY NOT NULL,
    payload TEXT NOT NULL,
    executed_at INTEGER NOT NULL CHECK (executed_at >= 0),
    execution_sequence INTEGER NOT NULL CHECK (execution_sequence > 0)
) STRICT;
