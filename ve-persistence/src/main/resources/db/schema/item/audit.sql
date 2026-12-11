CREATE TABLE m1_item_audit (
    id INTEGER PRIMARY KEY, operation TEXT NOT NULL REFERENCES m1_item_operation(id),
    state TEXT NOT NULL, at_tick INTEGER NOT NULL, sequence INTEGER NOT NULL, version TEXT
) STRICT;
