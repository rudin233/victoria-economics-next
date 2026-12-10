CREATE TABLE ve_time_completion (
    schedule_id TEXT NOT NULL,
    revision INTEGER NOT NULL,
    occurrence_index INTEGER NOT NULL CHECK (occurrence_index >= 0),
    scheduled_at INTEGER NOT NULL CHECK (scheduled_at > 0),
    executed_at INTEGER NOT NULL CHECK (executed_at = scheduled_at),
    execution_sequence INTEGER NOT NULL UNIQUE CHECK (execution_sequence > 0),
    outcome TEXT NOT NULL CHECK (outcome IN ('SUCCEEDED', 'REJECTED')),
    PRIMARY KEY (schedule_id, revision, occurrence_index),
    FOREIGN KEY (schedule_id, revision) REFERENCES ve_time_schedule(schedule_id, revision)
) STRICT;
