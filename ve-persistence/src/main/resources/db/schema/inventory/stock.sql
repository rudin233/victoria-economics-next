CREATE TABLE m1_stock (
    owner TEXT NOT NULL REFERENCES m1_actor(id), depot TEXT NOT NULL REFERENCES m1_depot(id),
    good TEXT NOT NULL REFERENCES m1_good(id),
    total INTEGER NOT NULL CHECK(total>=0), reserved INTEGER NOT NULL CHECK(reserved>=0 AND reserved<=total),
    PRIMARY KEY(owner,depot,good)
) STRICT;
