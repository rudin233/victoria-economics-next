CREATE TABLE p18_ore (
    id INTEGER PRIMARY KEY, seller TEXT NOT NULL, owner TEXT NOT NULL REFERENCES m1_actor(id),
    firm INTEGER NOT NULL REFERENCES p01_company(number), manager TEXT NOT NULL, mandate TEXT NOT NULL REFERENCES m1_actor_grant(id),
    good TEXT NOT NULL CHECK(good IN ('ve:raw_iron','ve:coal')), units INTEGER NOT NULL CHECK(units BETWEEN 1 AND 64),
    price INTEGER NOT NULL CHECK(price>0), proposer TEXT NOT NULL, version INTEGER NOT NULL,
    state TEXT NOT NULL, operation TEXT UNIQUE, slot INTEGER, original INTEGER
) STRICT;
