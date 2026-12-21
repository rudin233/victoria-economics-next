CREATE TABLE p22_lot (
    id INTEGER PRIMARY KEY CHECK(id BETWEEN 6 AND 35), owner TEXT, road INTEGER NOT NULL,
    space INTEGER NOT NULL, firm INTEGER NOT NULL, version INTEGER NOT NULL, target TEXT, price INTEGER NOT NULL,
    CHECK((owner IS NULL) = (road = 1)), CHECK((space = 0) = (firm = 0)), CHECK((target IS NULL) = (price = 0))
) STRICT;
