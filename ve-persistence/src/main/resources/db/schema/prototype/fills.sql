CREATE TABLE p06_fills (
    id INTEGER PRIMARY KEY, company TEXT NOT NULL REFERENCES p01_company(actor),
    buyer TEXT NOT NULL REFERENCES m1_actor(id), seller TEXT NOT NULL REFERENCES m1_actor(id) CHECK(seller<>buyer),
    units INTEGER NOT NULL CHECK(units>0), price INTEGER NOT NULL CHECK(price>0),
    bid INTEGER NOT NULL REFERENCES p06_orders(id), ask INTEGER NOT NULL REFERENCES p06_orders(id), tick INTEGER NOT NULL
) STRICT;
