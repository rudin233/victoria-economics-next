CREATE TABLE p06_orders (
    id INTEGER PRIMARY KEY, company TEXT NOT NULL REFERENCES p01_company(actor),
    owner TEXT NOT NULL REFERENCES m1_actor(id), bid INTEGER NOT NULL CHECK(bid IN (0,1)),
    price INTEGER NOT NULL CHECK(price>0), original INTEGER NOT NULL CHECK(original>0),
    remaining INTEGER NOT NULL CHECK(remaining BETWEEN 0 AND original),
    hold TEXT NOT NULL UNIQUE, tick INTEGER NOT NULL
) STRICT;
