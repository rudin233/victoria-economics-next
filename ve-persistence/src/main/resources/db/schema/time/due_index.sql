CREATE INDEX ve_time_schedule_due
    ON ve_time_schedule(due_tick, registration_sequence)
    WHERE status = 'ACTIVE';
