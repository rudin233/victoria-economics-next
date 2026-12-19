CREATE TABLE p12_moves (
    machine INTEGER NOT NULL REFERENCES p06_machine(id), source INTEGER NOT NULL, destination INTEGER NOT NULL,
    dispatched INTEGER NOT NULL, due INTEGER NOT NULL CHECK(due>dispatched), basis TEXT NOT NULL UNIQUE,
    PRIMARY KEY(machine,due)
) STRICT;
