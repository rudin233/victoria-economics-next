CREATE TABLE m1_inbound_claim (
    operation TEXT PRIMARY KEY NOT NULL REFERENCES m1_item_operation(id),
    owner TEXT NOT NULL REFERENCES m1_actor(id), depot TEXT NOT NULL REFERENCES m1_depot(id),
    good TEXT NOT NULL REFERENCES m1_good(id), quantity INTEGER NOT NULL CHECK(quantity>0)
) STRICT;
