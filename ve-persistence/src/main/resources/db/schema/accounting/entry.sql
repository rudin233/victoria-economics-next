CREATE TABLE m1_money_entry (
    id INTEGER PRIMARY KEY, account TEXT NOT NULL REFERENCES m1_account(id),
    kind TEXT NOT NULL, basis TEXT NOT NULL, at_tick INTEGER NOT NULL, sequence INTEGER NOT NULL,
    previous_total INTEGER NOT NULL, total INTEGER NOT NULL, previous_reserved INTEGER NOT NULL, reserved INTEGER NOT NULL
) STRICT;
