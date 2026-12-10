CREATE TABLE ve_time_schedule (
    schedule_id TEXT NOT NULL,
    revision INTEGER NOT NULL CHECK (revision > 0),
    handler_type TEXT NOT NULL,
    payload_version INTEGER NOT NULL CHECK (payload_version > 0),
    payload TEXT NOT NULL,
    anchor_tick INTEGER NOT NULL CHECK (anchor_tick >= 0),
    interval_ticks INTEGER CHECK (interval_ticks > 0),
    first_index INTEGER NOT NULL CHECK (first_index >= 0),
    work_size INTEGER NOT NULL CHECK (work_size > 0),
    occurrence_index INTEGER NOT NULL CHECK (occurrence_index >= first_index),
    due_tick INTEGER NOT NULL CHECK (due_tick >= anchor_tick),
    cursor INTEGER NOT NULL CHECK (cursor >= 0 AND cursor < work_size),
    registration_sequence INTEGER NOT NULL UNIQUE CHECK (registration_sequence > 0),
    status TEXT NOT NULL CHECK (status IN ('ACTIVE', 'CANCELLED', 'FINISHED')),
    PRIMARY KEY (schedule_id, revision)
) STRICT;
