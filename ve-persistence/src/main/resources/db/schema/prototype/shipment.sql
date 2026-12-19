CREATE TABLE p06_shipment (
    id TEXT PRIMARY KEY NOT NULL REFERENCES m1_settlement(id),
    buyer INTEGER NOT NULL REFERENCES p01_company(number), good TEXT NOT NULL REFERENCES m1_good(id),
    quantity INTEGER NOT NULL CHECK(quantity>0), landed INTEGER NOT NULL CHECK(landed>0),
    due INTEGER NOT NULL, arrived INTEGER CHECK(arrived>=due)
) STRICT;
