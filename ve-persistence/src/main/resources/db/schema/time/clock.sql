CREATE TABLE ve_time_clock (
    singleton INTEGER PRIMARY KEY CHECK (singleton = 1),
    calendar_version INTEGER NOT NULL CHECK (calendar_version >= 0),
    day_length INTEGER NOT NULL CHECK (day_length >= 0),
    committed_tick INTEGER NOT NULL CHECK (committed_tick >= 0),
    target_tick INTEGER NOT NULL CHECK (target_tick >= committed_tick),
    boundary_tick INTEGER CHECK (boundary_tick > committed_tick AND boundary_tick <= target_tick),
    remainder_ns INTEGER NOT NULL CHECK (remainder_ns >= 0 AND remainder_ns < 1000000000),
    paused INTEGER NOT NULL CHECK (paused IN (0, 1)),
    sequence INTEGER NOT NULL CHECK (sequence >= 0),
    CHECK ((calendar_version > 0 AND day_length > 0) OR
        (calendar_version = 0 AND day_length = 0 AND target_tick = 0
         AND remainder_ns = 0 AND paused = 0 AND sequence = 0))
) STRICT;
