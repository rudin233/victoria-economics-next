CREATE TABLE m1_stock_movement (
    id INTEGER PRIMARY KEY, owner TEXT NOT NULL, depot TEXT NOT NULL, good TEXT NOT NULL,
    kind TEXT NOT NULL, operation TEXT NOT NULL, at_tick INTEGER NOT NULL, sequence INTEGER NOT NULL,
    previous_total INTEGER NOT NULL, total INTEGER NOT NULL, previous_reserved INTEGER NOT NULL, reserved INTEGER NOT NULL,
    FOREIGN KEY(owner,depot,good) REFERENCES m1_stock(owner,depot,good)
) STRICT;
